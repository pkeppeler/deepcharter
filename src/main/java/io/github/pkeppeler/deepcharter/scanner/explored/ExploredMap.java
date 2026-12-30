package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.scanner.ScanArea;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jspecify.annotations.Nullable;

/**
 * The ground one player has explored (#2264, ADR 0219): a {@link Reading} for each block their scanner has shown or
 * they have dug or stood in, by its place in the world, so a slice along any axis at any depth can be read from it. A
 * block that is not in it is unknown, and {@link #at} says so. Server thread only.
 */
public final class ExploredMap {
    /** The most packed bytes a map keeps; past it solid ground goes first, the longest unseen of it first. */
    public static final int MAX_BYTES = 32 * 1024 * 1024;

    /** What a cube costs in memory beside its packed bytes: its objects, and its places in the map and the file. */
    static final int SECTION_OVERHEAD = 128;

    /** How long a cube stays unpacked after the player last saw it. */
    private static final int PACK_AFTER_TICKS = 200;

    /** The most cubes packed in one tick, so that leaving a wide scan behind costs no tick much. */
    private static final int PACKED_A_TICK = 4;

    /** The most packed bytes in one payload to the client. */
    private static final int SENT_BYTES = 32 * 1024;

    /** The most unpacked cubes in one: those round the player, and packing one is the work of sending it. */
    private static final int SENT_PACKED = 8;

    private final ReadingTable table;
    private final Map<ResourceKey<Level>, Long2ObjectOpenHashMap<ExploredSection>> levels = new HashMap<>();
    private final int maxBytes;

    private boolean fullLogged;

    /** The packed cubes' bytes and overhead; an unpacked one counts from when it is packed. */
    private long packedBytes;

    private final Set<At> unpacked = new LinkedHashSet<>();

    /** The cubes that differ from what was last taken for the file. */
    private final Set<At> changed = new HashSet<>();

    /** The cubes of {@link #sending} that the player's client lacks or holds an older form of. */
    private final Set<At> unsent = new LinkedHashSet<>();

    /** The level the player's client is sent; null until it first asks for the map. */
    private @Nullable ResourceKey<Level> sending;

    /**
     * How many of {@link #unsent} the map held when {@link #startSending} was called. They are the first ones in it,
     * and what changes later comes after them, so the client's map is whole once these are sent, however much goes
     * on changing.
     */
    private int owed;

    /** Who hears of each cube that changes or goes: the crew maps that show this one. */
    private final Set<Consumer<At>> watchers = new HashSet<>();

    /** The cube last written, as a scan writes a run of blocks to each. */
    private @Nullable At lastAt;

    private @Nullable ExploredSection last;

    /** The place of a cube. */
    record At(ResourceKey<Level> level, long section) {}

    // const-param: the test of a full map gives a small limit, as 32 MB of cubes takes minutes to fill
    ExploredMap(ReadingTable table, int maxBytes) {
        this.table = table;
        this.maxBytes = maxBytes;
    }

    public ExploredMap() {
        this(new ReadingTable(), MAX_BYTES);
    }

    /** Whether the player has seen anything of the cube {@code section} of {@code level}. */
    boolean knows(ResourceKey<Level> level, long section) {
        Long2ObjectOpenHashMap<ExploredSection> known = levels.get(level);
        return known != null && known.containsKey(section);
    }

    /** Whether the player or their pod has been in the cube {@code section} of {@code level}, or dug there. */
    boolean hasBeenIn(ResourceKey<Level> level, long section) {
        Long2ObjectOpenHashMap<ExploredSection> known = levels.get(level);
        ExploredSection cube = known == null ? null : known.get(section);
        return cube != null && cube.holds(table.number(Reading.VISITED));
    }

    /**
     * The blocks of {@code level} from the row {@code low} to the row {@code high} that the player or their pod has
     * been in, or dug, packed as {@link BlockPos#asLong}. Only of the cubes {@code among}, unless that is null. No cube
     * is unpacked for it, or a look at a whole hall would hold it all in memory.
     */
    LongSet visited(ResourceKey<Level> level, int low, int high, @Nullable Set<Long> among) {
        LongSet visited = new LongOpenHashSet();
        Long2ObjectOpenHashMap<ExploredSection> known = levels.get(level);
        if (known == null) {
            return visited;
        }
        int number = table.number(Reading.VISITED);
        for (long at : among == null ? known.keySet() : among) {
            ExploredSection cube = known.get(at);
            BlockPos corner = SectionPos.of(at).origin();
            int from = Math.max(low, corner.getY());
            int to = Math.min(high, corner.getY() + 15);
            if (cube == null || from > to || !cube.holds(number)) {
                continue;
            }
            short[] cells = cube.cells();
            for (BlockPos pos : BlockPos.betweenClosed(
                    corner.atY(from), corner.offset(15, 0, 15).atY(to))) {
                if (cells[ExploredSection.index(pos.getX(), pos.getY(), pos.getZ())] == number) {
                    visited.add(pos.asLong());
                }
            }
        }
        return visited;
    }

    /** Whether the player or their pod has been anywhere in {@code box} of {@code level}, or dug there. */
    boolean hasBeenWithin(ResourceKey<Level> level, BoundingBox box) {
        Long2ObjectOpenHashMap<ExploredSection> known = levels.get(level);
        if (known == null) {
            return false;
        }
        int number = table.number(Reading.VISITED);
        for (int x = box.minX() >> 4; x <= box.maxX() >> 4; x++) {
            for (int y = box.minY() >> 4; y <= box.maxY() >> 4; y++) {
                for (int z = box.minZ() >> 4; z <= box.maxZ() >> 4; z++) {
                    ExploredSection cube = known.get(SectionPos.asLong(x, y, z));
                    if (cube != null && cube.holds(number) && holdsWithin(cube.cells(), number, x, y, z, box)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Whether a cell of the cube {@code x}, {@code y}, {@code z} that lies in {@code box} is {@code number}. */
    private static boolean holdsWithin(short[] cells, int number, int x, int y, int z, BoundingBox box) {
        for (int atX = Math.max(x << 4, box.minX()); atX <= Math.min((x << 4) + 15, box.maxX()); atX++) {
            for (int atY = Math.max(y << 4, box.minY()); atY <= Math.min((y << 4) + 15, box.maxY()); atY++) {
                for (int atZ = Math.max(z << 4, box.minZ()); atZ <= Math.min((z << 4) + 15, box.maxZ()); atZ++) {
                    if (cells[ExploredSection.index(atX, atY, atZ)] == number) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** What the player remembers of the block at {@code pos}, or empty when they never saw it. */
    public Optional<Reading> at(ResourceKey<Level> level, BlockPos pos) {
        Long2ObjectOpenHashMap<ExploredSection> sections = levels.get(level);
        ExploredSection section = sections == null ? null : sections.get(SectionPos.asLong(pos));
        if (section == null) {
            return Optional.empty();
        }
        open(new At(level, SectionPos.asLong(pos)), section);
        int number = section.get(ExploredSection.index(pos.getX(), pos.getY(), pos.getZ()));
        return number == ReadingTable.UNKNOWN ? Optional.empty() : Optional.of(table.reading(number));
    }

    /**
     * Remembers what {@code slice} shows. A block of a chunk that is not loaded reads as air on a scan, so it is left
     * out, and so is one outside the world, one of the open air over the ground ({@code sky}), and one in {@code
     * echoes}, where a Tally reads as an ore that is not there.
     */
    void remember(
            LoadedChunks blocks,
            ScanSlice slice,
            Set<BlockPos> echoes,
            boolean findPerk,
            Predicate<BlockPos> sky,
            long gameTime) {
        ResourceKey<Level> level = blocks.level().dimension();
        ScanArea area = slice.area();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int ahead = -area.halfWidth(); ahead <= area.halfWidth(); ahead++) {
            for (int up = area.up(); up >= -area.down(); up--) {
                pos.set(slice.origin()).move(slice.facing(), ahead).move(Direction.UP, up);
                if (!blocks.knows(pos) || echoes.contains(pos)) {
                    continue;
                }
                Reading seen = Reading.of(slice, ahead, up);
                ExploredSection section = section(level, pos, gameTime);
                int index = ExploredSection.index(pos.getX(), pos.getY(), pos.getZ());
                int before = section.get(index);
                if (before == ReadingTable.UNKNOWN && seen.equals(Reading.OPEN) && sky.test(pos)) {
                    continue;
                }
                put(
                        section,
                        index,
                        before == ReadingTable.UNKNOWN
                                ? seen
                                : table.reading(before).after(seen, slice.tier(), findPerk));
            }
        }
    }

    /** Remembers {@code reading} at {@code pos}, where the player dug or stood. */
    void remember(ResourceKey<Level> level, BlockPos pos, Reading reading, long gameTime) {
        // Space beside lava is open space: the scanner's warning stays.
        merge(
                level,
                pos,
                reading,
                gameTime,
                before -> reading.equals(Reading.VISITED)
                                && before.kind() == Reading.Kind.LAVA_NEAR
                                && before.state().isAir()
                        ? before
                        : reading);
    }

    /** In {@link #rememberCube}: the open air over the ground, which says only that a remembered block is gone. */
    static final short SKY = -1;

    /** The number of {@code reading} in this map, for {@link #rememberCube}. */
    short number(Reading reading) {
        return (short) table.number(reading);
    }

    /**
     * Remembers a whole cube as a scanner of {@code tier} shows it: for each block its reading's number, {@link #SKY},
     * or 0 where the scan does not reach. Answers whether there was anything to write: a cube that shows what it
     * showed the last time costs no more than the comparison. It is left packed, unless the player is in it: a wide
     * scan passes hundreds of cubes, at 8 KB each unpacked.
     */
    boolean rememberCube(ResourceKey<Level> level, SectionPos place, short[] seen, int tier, long gameTime) {
        At at = new At(level, place.asLong());
        long mark = ExploredSection.mark(seen);
        ExploredSection section = sectionsOf(level).get(at.section());
        if (section != null && section.scanMark() == mark) {
            section.touch(gameTime);
            return false;
        }
        short[] cells = section == null ? new short[ExploredSection.BLOCKS] : section.cells();
        boolean writes = false;
        for (int i = 0; i < cells.length; i++) {
            int now = seen[i];
            int before = cells[i];
            if (now == ReadingTable.UNKNOWN || now == before || (now == SKY && before == ReadingTable.UNKNOWN)) {
                continue;
            }
            Reading shown = now == SKY ? Reading.OPEN : table.reading(now);
            int after = before == ReadingTable.UNKNOWN
                    ? now
                    : table.number(table.reading(before).after(shown, tier, true));
            writes |= after != before;
            cells[i] = (short) after;
        }
        if (section == null) {
            if (!writes) {
                return false;
            }
            section = new ExploredSection(ExploredSection.pack(cells), gameTime);
            sectionsOf(level).put(at.section(), section);
            packedBytes += SECTION_OVERHEAD + section.packedSize();
        } else if (writes && !section.isOpen()) {
            packedBytes += section.repack(cells);
        }
        section.touch(gameTime);
        section.scanMark(mark);
        if (writes) {
            wrote(at);
        }
        return true;
    }

    /** Writes to the cube that {@link #section} answered last. */
    private void put(ExploredSection section, int index, Reading reading) {
        int number = table.number(reading);
        if (section.get(index) != number) {
            section.set(index, number);
            wrote(Objects.requireNonNull(lastAt, "section() sets it"));
        }
    }

    private void wrote(At at) {
        changed.add(at);
        if (at.level() == sending) {
            unsent.add(at);
        }
        watchers.forEach(watcher -> watcher.accept(at));
    }

    /**
     * Remembers {@code seen} at {@code pos}, where the player's own eyes rest: they tell no more apart than a tier 1
     * scanner does, so what a better one told apart stays.
     */
    void see(ResourceKey<Level> level, BlockPos pos, Reading seen, long gameTime) {
        merge(level, pos, seen, gameTime, before -> before.after(seen, 1, false));
    }

    /** Remembers {@code felt} at {@code pos}, which the player is near in the dark: whether there is rock, no more. */
    void feel(ResourceKey<Level> level, BlockPos pos, Reading felt, long gameTime) {
        merge(level, pos, felt, gameTime, before -> before.afterDark(felt));
    }

    /** Remembers {@code now} at {@code pos}, or what {@code over} makes of it and the memory already there. */
    private void merge(
            ResourceKey<Level> level, BlockPos pos, Reading now, long gameTime, UnaryOperator<Reading> over) {
        ExploredSection section = section(level, pos, gameTime);
        int index = ExploredSection.index(pos.getX(), pos.getY(), pos.getZ());
        int before = section.get(index);
        put(section, index, before == ReadingTable.UNKNOWN ? now : over.apply(table.reading(before)));
    }

    /** The cube at {@code pos}, unpacked, made when there is none. */
    private ExploredSection section(ResourceKey<Level> level, BlockPos pos, long gameTime) {
        long key = SectionPos.asLong(pos);
        if (last != null && lastAt != null && lastAt.section() == key && lastAt.level() == level && last.isOpen()) {
            last.touch(gameTime);
            return last;
        }
        At at = new At(level, key);
        Long2ObjectOpenHashMap<ExploredSection> sections = sectionsOf(level);
        ExploredSection section = sections.get(key);
        if (section == null) {
            section = new ExploredSection(gameTime);
            sections.put(key, section);
            unpacked.add(at);
        } else {
            open(at, section);
        }
        section.touch(gameTime);
        last = section;
        lastAt = at;
        return section;
    }

    private void open(At at, ExploredSection section) {
        if (!section.isOpen()) {
            packedBytes -= SECTION_OVERHEAD + section.unpack();
            unpacked.add(at);
        }
    }

    /** Packs a few of the cubes the player has left, and drops the oldest when the map is full. */
    void tick(long gameTime) {
        List<At> left = new ArrayList<>();
        for (At at : unpacked) {
            if (left.size() == PACKED_A_TICK) {
                break;
            }
            // A clock set back (a restored world) packs rather than holds for ever.
            if (Math.abs(gameTime - sectionAt(at).seenAt()) > PACK_AFTER_TICKS) {
                left.add(at);
            }
        }
        for (At at : left) {
            packedBytes += SECTION_OVERHEAD + sectionAt(at).pack();
            unpacked.remove(at);
        }
        if (packedBytes > maxBytes) {
            dropOldest();
        }
    }

    private Long2ObjectOpenHashMap<ExploredSection> sectionsOf(ResourceKey<Level> level) {
        return levels.computeIfAbsent(level, any -> new Long2ObjectOpenHashMap<>());
    }

    private ExploredSection sectionAt(At at) {
        ExploredSection section = sectionsOf(at.level()).get(at.section());
        if (section == null) {
            throw new IllegalStateException("the explored map lost its section at " + at);
        }
        return section;
    }

    /**
     * Drops packed cubes until a sixteenth of the room is free, so it runs seldom: first those with no open space in
     * them, then those with caves the player only saw, then any, the longest unseen first of each. What the player dug
     * and walked is the last to go.
     */
    private void dropOldest() {
        record Old(At at, ExploredSection section, int worth) {}
        int open = table.number(Reading.OPEN);
        int visited = table.number(Reading.VISITED);
        List<Old> oldest = new ArrayList<>();
        levels.forEach((level, sections) -> sections.long2ObjectEntrySet().forEach(entry -> {
            ExploredSection section = entry.getValue();
            if (!section.isOpen()) {
                int worth = section.packedHolds(visited) ? 2 : section.packedHolds(open) ? 1 : 0;
                oldest.add(new Old(new At(level, entry.getLongKey()), section, worth));
            }
        }));
        oldest.sort(Comparator.comparingInt(Old::worth)
                .thenComparingLong(old -> old.section().seenAt()));
        if (!fullLogged) {
            fullLogged = true;
            DeepCharter.LOGGER.warn("An explored map is full at {} bytes: it drops ground, solid rock first", maxBytes);
        }
        for (Old old : oldest) {
            if (packedBytes <= maxBytes - maxBytes / 16) {
                break;
            }
            packedBytes -= SECTION_OVERHEAD + old.section().packedSize();
            sectionsOf(old.at().level()).remove(old.at().section());
            changed.add(old.at());
            watchers.forEach(watcher -> watcher.accept(old.at()));
        }
    }

    void watch(Consumer<At> watcher) {
        watchers.add(watcher);
    }

    void unwatch(Consumer<At> watcher) {
        watchers.remove(watcher);
    }

    /** The places of the cubes that the map holds of {@code level}. */
    long[] cubes(ResourceKey<Level> level) {
        return sectionsOf(level).keySet().toLongArray();
    }

    /** The cube {@code section} of {@code level} as it is now, for another thread, or empty when there is none. */
    Optional<ExploredSection.Snapshot> snapshot(ResourceKey<Level> level, long section) {
        return Optional.ofNullable(sectionsOf(level).get(section)).map(ExploredSection::snapshot);
    }

    /** Whether the cube is unpacked, so that its snapshot is a copy that is still to be packed. */
    boolean isOpen(ResourceKey<Level> level, long section) {
        ExploredSection held = sectionsOf(level).get(section);
        return held != null && held.isOpen();
    }

    /**
     * Starts to keep count of what the player's client lacks of {@code level}: all of it, the nearest to {@code from}
     * first. The client holds one level at a time, so this is called again when the player changes level.
     */
    void startSending(ResourceKey<Level> level, BlockPos from) {
        long[] keys = nearestFirst(cubes(level), from);
        unsent.clear();
        for (long key : keys) {
            unsent.add(new At(level, key));
        }
        sending = level;
        owed = keys.length;
    }

    /** {@code cubes} in the order of how near {@code from} they lie. */
    static long[] nearestFirst(long[] cubes, BlockPos from) {
        // The distance in cubes over the place in the list, so one plain sort orders the places by distance.
        long[] order = new long[cubes.length];
        SectionPos middle = SectionPos.of(from);
        for (int i = 0; i < cubes.length; i++) {
            long distance = (long) Math.abs(SectionPos.x(cubes[i]) - middle.x())
                    + Math.abs(SectionPos.y(cubes[i]) - middle.y())
                    + Math.abs(SectionPos.z(cubes[i]) - middle.z());
            order[i] = distance << Integer.SIZE | i;
        }
        return Arrays.stream(order).sorted().map(next -> cubes[(int) next]).toArray();
    }

    /** What one payload carries, and whether the client still lacks some of what was there when it first asked. */
    record Batch(List<ExploredCubesPayload.Cube> cubes, boolean more) {}

    /** The next cubes that the client lacks, as many as one payload takes. */
    Batch takeUnsent() {
        List<ExploredCubesPayload.Cube> cubes = new ArrayList<>();
        int bytes = 0;
        int packed = 0;
        Iterator<At> next = unsent.iterator();
        while (next.hasNext() && bytes < SENT_BYTES && packed < SENT_PACKED) {
            At at = next.next();
            next.remove();
            owed = Math.max(0, owed - 1);
            ExploredSection section = sectionsOf(at.level()).get(at.section());
            if (section != null) {
                packed += section.isOpen() ? 1 : 0;
                byte[] now = section.packedNow();
                bytes += now.length;
                cubes.add(new ExploredCubesPayload.Cube(at.section(), now));
            }
        }
        return new Batch(cubes, owed > 0);
    }

    /** The readings from number {@code from} on, which a client needs before the cubes that use them. */
    List<Reading> readingsFrom(int from) {
        return table.inOrder().subList(from - 1, table.size());
    }

    /** How many cubes the map holds. */
    // test-seam: the tests of what is left out and dropped count the cubes
    public int sections() {
        return levels.values().stream().mapToInt(Map::size).sum();
    }

    /** The bytes of the map's packed cubes, their overhead included. */
    // test-seam: the test of a full map holds it to its limit
    public long packedBytes() {
        return packedBytes;
    }

    /** Whether anything has changed since the last {@link #takeChanges}. */
    boolean changed() {
        return !changed.isEmpty();
    }

    /**
     * What has changed since the last call, for the thread that writes the file: the cubes as they are now, and the
     * places of those dropped. It copies the changed cubes alone, so its cost follows the play since the last save and
     * not the size of the map.
     */
    Changes takeChanges() {
        Map<At, ExploredSection.Snapshot> written = new HashMap<>();
        Set<At> dropped = new HashSet<>();
        for (At at : changed) {
            ExploredSection section = sectionsOf(at.level()).get(at.section());
            if (section == null) {
                dropped.add(at);
            } else {
                written.put(at, section.snapshot());
            }
        }
        changed.clear();
        return new Changes(table.inOrder(), written, dropped);
    }

    /** What {@link #takeChanges} took. */
    record Changes(List<Reading> readings, Map<At, ExploredSection.Snapshot> written, Set<At> dropped) {}

    /** Puts a saved cube in a map that is being loaded. */
    void load(ResourceKey<Level> level, long key, byte[] packed, long seenAt) {
        sectionsOf(level).put(key, new ExploredSection(packed, seenAt));
        packedBytes += SECTION_OVERHEAD + packed.length;
    }
}
