package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.scanner.ScanArea;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

/**
 * The ground one player has explored (#2264, ADR 0219): a {@link Reading} for each block their scanner has shown or
 * they have dug or stood in, by its place in the world, so a slice along any axis at any depth can be read from it. A
 * block that is not in it is unknown, and {@link #at} says so. Server thread only.
 */
public final class ExploredMap {
    /** The most packed bytes a map keeps; past it the cubes seen longest ago go. */
    public static final int MAX_BYTES = 32 * 1024 * 1024;

    /** What a cube costs in memory beside its packed bytes: its objects and its places in the map and the file's copy. */
    static final int SECTION_OVERHEAD = 128;

    /** How long a cube stays unpacked after the player last saw it. */
    private static final int PACK_AFTER_TICKS = 200;

    /** The most cubes packed in one tick, so that leaving a wide scan behind costs no tick much. */
    private static final int PACKED_A_TICK = 4;

    private final ReadingTable table;
    private final Map<ResourceKey<Level>, Long2ObjectOpenHashMap<ExploredSection>> levels = new HashMap<>();
    private final int maxBytes;

    /** The packed cubes' bytes and overhead; an unpacked one counts from when it is packed. */
    private long packedBytes;

    private final Set<At> unpacked = new LinkedHashSet<>();

    /** The cubes that differ from what was last taken for the file. */
    private final Set<At> changed = new HashSet<>();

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

    /** What the player remembers of the block at {@code pos}, or empty when they never saw it. */
    // test-seam: the part of #2264 that sends the map to the screen reads it, and drops this marker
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
     * out, and so is one outside the world and one in {@code echoes}, where a Tally reads as an ore that is not there.
     */
    void remember(LoadedChunks blocks, ScanSlice slice, Set<BlockPos> echoes, boolean findPerk, long gameTime) {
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
        ExploredSection section = section(level, pos, gameTime);
        int index = ExploredSection.index(pos.getX(), pos.getY(), pos.getZ());
        int before = section.get(index);
        // Open space beside lava is open space: the scanner's warning stays.
        if (reading.equals(Reading.OPEN)
                && before != ReadingTable.UNKNOWN
                && table.reading(before).kind() == Reading.Kind.LAVA_NEAR
                && table.reading(before).state().isAir()) {
            return;
        }
        put(section, index, reading);
    }

    /** Writes to the cube that {@link #section} answered last. */
    private void put(ExploredSection section, int index, Reading reading) {
        int number = table.number(reading);
        if (section.get(index) != number) {
            section.set(index, number);
            changed.add(Objects.requireNonNull(lastAt, "section() sets it"));
        }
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

    /** Drops the packed cubes seen longest ago until a sixteenth of the room is free, so it runs seldom. */
    private void dropOldest() {
        record Old(At at, ExploredSection section) {}
        List<Old> oldest = new ArrayList<>();
        levels.forEach((level, sections) -> sections.long2ObjectEntrySet().forEach(entry -> {
            if (!entry.getValue().isOpen()) {
                oldest.add(new Old(new At(level, entry.getLongKey()), entry.getValue()));
            }
        }));
        oldest.sort(Comparator.comparingLong(old -> old.section().seenAt()));
        for (Old old : oldest) {
            if (packedBytes <= maxBytes - maxBytes / 16) {
                break;
            }
            packedBytes -= SECTION_OVERHEAD + old.section().packedSize();
            sectionsOf(old.at().level()).remove(old.at().section());
            changed.add(old.at());
        }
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
