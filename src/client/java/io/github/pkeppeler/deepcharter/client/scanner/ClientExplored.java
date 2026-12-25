package io.github.pkeppeler.deepcharter.client.scanner;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredGround.Column;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice.Cell;
import io.github.pkeppeler.deepcharter.scanner.explored.CrewCubesPayload;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredCubesPayload;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredSection;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading.Kind;
import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * What the server has sent of the player's explored map (#2264), kept until the player disconnects. It holds the level
 * the last cubes were in; the campaign world is one level. Client thread only.
 *
 * <p>What the rest of the charter explored lies under it as a layer of its own (#2290): a block is the crew's where
 * the player's map says nothing of it, or less ({@link Reading#addsTo}). It has readings of its own numbers, so a
 * number alone says whose a block is.
 */
final class ClientExplored {
    /** Cubes held unpacked: enough for the cut of one wide view, at 8 KB each. */
    private static final int MAX_OPEN = 2048;

    /** Every reading by its number; number 0 is a block never seen. */
    private static final List<Optional<Reading>> READINGS = new ArrayList<>(List.of(Optional.empty()));

    /** The place of each reading in the order a cut draws them ({@link Kind#drawOrder}), by its number. */
    private static final ByteArrayList ORDERS = new ByteArrayList(new byte[] {0});

    /** The numbers that are the crew's. */
    private static final BitSet CREWS = new BitSet();

    /** The number here of each of the server's numbers, for the player's own map and for the crew's; 0 is 0. */
    private static final IntArrayList OWN_NUMBERS = new IntArrayList(new int[] {0});

    private static final IntArrayList CREW_NUMBERS = new IntArrayList(new int[] {0});

    /** The player's own cubes and the crew's, packed, with the numbers here. */
    private static final Long2ObjectOpenHashMap<byte[]> CUBES = new Long2ObjectOpenHashMap<>();

    private static final Long2ObjectOpenHashMap<byte[]> CREW_CUBES = new Long2ObjectOpenHashMap<>();

    /** The player's own ground, and with the crew's; the second is null while there is none of the crew's. */
    private static ExploredGround own = new ExploredGround();

    private static @Nullable ExploredGround all;

    /** Whether the crew's ground is drawn: a pod without the crew map shows none, though it stays here. */
    private static boolean crewShown;

    /** The cells as they are drawn. */
    private static final Long2ObjectLinkedOpenHashMap<short[]> OPEN = new Long2ObjectLinkedOpenHashMap<>();

    /** For each view, the cubes behind each 16 by 16 piece of it ({@link ChunkPos#pack}), as their depths in 16s. */
    private static final Map<MapPlane, Long2ObjectOpenHashMap<IntArrayList>> PIECES = new EnumMap<>(MapPlane.class);

    /** The views on screen, which are told what arrives. */
    private static final Set<Watcher> SHOWN = new HashSet<>();

    /** A view of the map. */
    interface Watcher {
        /** The cube at {@code corner} has arrived or changed. */
        void arrived(BlockPos corner);

        /** The map is another one now: another level's, or with the crew's ground or without. */
        void forget();
    }

    private static @Nullable ResourceKey<Level> level;

    /** Whether the server has sent all it had of this level when the map was opened. */
    private static boolean filled;

    /** As {@link #filled}, of what the crew explored. */
    private static boolean crewFilled;

    static {
        for (MapPlane plane : MapPlane.values()) {
            PIECES.put(plane, new Long2ObjectOpenHashMap<>());
        }
    }

    private ClientExplored() {}

    static void init() {
        ClientPlayNetworking.registerGlobalReceiver(ExploredCubesPayload.TYPE, (payload, context) -> receive(payload));
        ClientPlayNetworking.registerGlobalReceiver(CrewCubesPayload.TYPE, (payload, context) -> receive(payload));
        // The event can fire on a network thread, and what is forgotten here has buffers on the graphics card.
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            if (client.isSameThread()) {
                forgetAll();
            } else {
                client.execute(ClientExplored::forgetAll);
            }
        });
        // The game drops the tasks that wait when it leaves a world, that one among them.
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> forgetAll());
    }

    /** Forgets what one server sent, its numbers for the readings too. */
    private static void forgetAll() {
        READINGS.subList(1, READINGS.size()).clear();
        ORDERS.size(1);
        CREWS.clear();
        OWN_NUMBERS.size(1);
        CREW_NUMBERS.size(1);
        forget();
        level = null;
    }

    /** Tells {@code view} what arrives from now on. */
    static void watch(Watcher view) {
        SHOWN.add(view);
    }

    static void unwatch(Watcher view) {
        SHOWN.remove(view);
    }

    /** Forgets the map when it is of another level than {@code now}, which the server sends whole. */
    static void show(ResourceKey<Level> now) {
        if (level != now) {
            forget();
            level = now;
        }
    }

    private static void forget() {
        CUBES.clear();
        CREW_CUBES.clear();
        own = new ExploredGround();
        all = null;
        OPEN.clear();
        PIECES.values().forEach(Long2ObjectOpenHashMap::clear);
        filled = false;
        crewFilled = false;
        SHOWN.forEach(Watcher::forget);
    }

    static void receive(ExploredCubesPayload payload) {
        show(payload.level());
        filled |= !payload.more();
        payload.readings().forEach(reading -> OWN_NUMBERS.add(number(reading, false)));
        for (ExploredCubesPayload.Cube cube : payload.cubes()) {
            numbered(cube, OWN_NUMBERS).ifPresent(packed -> add(CUBES, cube.section(), packed));
        }
    }

    static void receive(CrewCubesPayload payload) {
        if (payload.afresh()) {
            show(payload.level());
            forgetCrew();
        } else if (level != payload.level()) {
            // It is for a level that this has forgotten since, and is sent whole when it is shown again.
            return;
        }
        crewFilled |= !payload.more();
        payload.readings().forEach(reading -> CREW_NUMBERS.add(number(reading, true)));
        for (ExploredCubesPayload.Cube cube : payload.cubes()) {
            numbered(cube, CREW_NUMBERS).ifPresent(packed -> add(CREW_CUBES, cube.section(), packed));
        }
        takeAway(payload.gone());
    }

    /** Draws the crew's ground from now on, or the player's own alone. */
    static void showCrew(boolean show) {
        if (crewShown != show) {
            crewShown = show;
            OPEN.clear();
            SHOWN.forEach(Watcher::forget);
        }
    }

    private static int number(Reading reading, boolean crews) {
        int number = READINGS.size();
        READINGS.add(Optional.of(reading));
        ORDERS.add((byte) reading.kind().drawOrder());
        CREWS.set(number, crews);
        return number;
    }

    /** Leaves the player's own map as it was before any of the crew's came. */
    private static void forgetCrew() {
        CREW_NUMBERS.size(1);
        crewFilled = false;
        CREW_CUBES
                .keySet()
                .longStream()
                .filter(section -> !CUBES.containsKey(section))
                .forEach(ClientExplored::unlist);
        CREW_CUBES.clear();
        all = null;
        OPEN.clear();
        SHOWN.forEach(Watcher::forget);
    }

    /** Forgets the crew's cubes {@code gone}, which nobody of the crew knows any more or the player knows as well. */
    private static void takeAway(List<Long> gone) {
        ExploredGround ground = all;
        if (ground == null) {
            return;
        }
        LongOpenHashSet chunks = new LongOpenHashSet();
        for (long section : gone) {
            if (CREW_CUBES.remove(section) == null) {
                continue;
            }
            if (!CUBES.containsKey(section)) {
                unlist(section);
                ground.remove(section);
            }
            chunks.add(ChunkPos.pack(SectionPos.x(section), SectionPos.z(section)));
            changed(section);
        }
        // Once for each chunk, as those who leave take many cubes of one.
        chunks.forEach((long chunk) -> {
            Long2ObjectOpenHashMap<short[]> held = new Long2ObjectOpenHashMap<>();
            pieces(MapPlane.ABOVE).getOrDefault(chunk, new IntArrayList()).forEach((int row) -> {
                long section = SectionPos.asLong(ChunkPos.getX(chunk), row, ChunkPos.getZ(chunk));
                laid(section, true).ifPresent(cells -> held.put(section, cells));
            });
            ground.recount(chunk, held);
        });
    }

    /** The packed bytes of {@code cube} with the numbers here, or empty for a damaged cube, which is left out. */
    private static Optional<byte[]> numbered(ExploredCubesPayload.Cube cube, IntArrayList numbers) {
        try {
            ExploredSection.unpack(cube.packed());
            return Optional.of(ExploredSection.renumber(cube.packed(), numbers.toIntArray()));
        } catch (RuntimeException e) {
            DeepCharter.LOGGER.warn("A damaged piece of the explored map is not shown: {}", e.toString());
            return Optional.empty();
        }
    }

    private static void add(Long2ObjectOpenHashMap<byte[]> layer, long section, byte[] packed) {
        if (!CUBES.containsKey(section) && !CREW_CUBES.containsKey(section)) {
            BlockPos corner = SectionPos.of(section).origin();
            for (MapPlane plane : MapPlane.values()) {
                pieces(plane)
                        .computeIfAbsent(piece(plane, corner), any -> new IntArrayList())
                        .add(plane.depth(corner) >> 4);
            }
        }
        if (layer == CREW_CUBES && all == null) {
            all = own.copy();
        }
        ExploredGround ground = all;
        Optional<short[]> before = layer == CUBES ? laid(section, false) : Optional.empty();
        Optional<short[]> allBefore = ground == null ? Optional.empty() : laid(section, true);
        layer.put(section, packed);
        if (layer == CUBES) {
            own.put(section, before, laid(section, false).orElseThrow());
        }
        if (ground != null) {
            ground.put(section, allBefore, laid(section, true).orElseThrow());
        }
        changed(section);
    }

    /** The piece of the view {@code plane} that the cube at {@code corner} lies behind. */
    private static long piece(MapPlane plane, BlockPos corner) {
        return ChunkPos.pack(plane.across(corner) >> 4, plane.down(corner) >> 4);
    }

    /** Takes a cube that nothing is known of any more off the views' lists. */
    private static void unlist(long section) {
        BlockPos corner = SectionPos.of(section).origin();
        for (MapPlane plane : MapPlane.values()) {
            IntArrayList cubes = pieces(plane).get(piece(plane, corner));
            if (cubes != null) {
                cubes.rem(plane.depth(corner) >> 4);
            }
        }
    }

    private static void changed(long section) {
        OPEN.remove(section);
        BlockPos corner = SectionPos.of(section).origin();
        SHOWN.forEach(view -> view.arrived(corner));
    }

    /**
     * The player's own cells of a cube, {@code withCrew} with the crew's laid under them, or empty when nothing is
     * known of it.
     */
    private static Optional<short[]> laid(long section, boolean withCrew) {
        Optional<short[]> cells = Optional.ofNullable(CUBES.get(section)).map(ExploredSection::unpack);
        Optional<short[]> crew =
                Optional.ofNullable(withCrew ? CREW_CUBES.get(section) : null).map(ExploredSection::unpack);
        if (cells.isEmpty() || crew.isEmpty()) {
            return cells.or(() -> crew);
        }
        short[] over = cells.get();
        lay(over, crew.get(), READINGS);
        return cells;
    }

    /** Lays the crew's cells {@code under} the player's own {@code over}. */
    private static void lay(short[] over, short[] under, List<Optional<Reading>> readings) {
        for (int i = 0; i < over.length; i++) {
            if (under[i] != 0
                    && (over[i] == 0
                            || readings.get(under[i])
                                    .orElseThrow()
                                    .addsTo(readings.get(over[i]).orElseThrow()))) {
                over[i] = under[i];
            }
        }
    }

    /** The cubes that anything drawn is known of. */
    static LongOpenHashSet sections() {
        LongOpenHashSet sections = new LongOpenHashSet(CUBES.keySet());
        if (crewShown) {
            sections.addAll(CREW_CUBES.keySet());
        }
        return sections;
    }

    /**
     * How to get the cells of the cube {@code section} as they are drawn, on any thread, or empty when none of it is
     * known. {@code readings} is what {@link #readingsNow} answered, no earlier than the cube came.
     */
    static Optional<Supplier<short[]>> cellsLater(long section, List<Optional<Reading>> readings) {
        byte[] mine = CUBES.get(section);
        byte[] crews = crewShown ? CREW_CUBES.get(section) : null;
        if (mine == null || crews == null) {
            return Optional.ofNullable(mine == null ? crews : mine).map(only -> () -> ExploredSection.unpack(only));
        }
        return Optional.of(() -> {
            short[] cells = ExploredSection.unpack(mine);
            lay(cells, ExploredSection.unpack(crews), readings);
            return cells;
        });
    }

    /** How many numbers readings have, the 0 of the unknown among them: it grows and is cut only by a disconnect. */
    static int numbers() {
        return READINGS.size();
    }

    /** Every reading by its number, as of now: another thread may read it. */
    static List<Optional<Reading>> readingsNow() {
        return List.copyOf(READINGS);
    }

    private static void open(long section, short[] cells) {
        OPEN.putAndMoveToLast(section, cells);
        if (OPEN.size() > MAX_OPEN) {
            OPEN.removeFirst();
        }
    }

    static boolean filled() {
        return filled;
    }

    static boolean crewFilled() {
        return crewFilled;
    }

    /** Whether the number {@code number} is of ground that only the crew explored. */
    static boolean isCrews(int number) {
        return CREWS.get(number);
    }

    /** How many numbers the player's own map has, the 0 of the unknown among them. */
    // test-seam: the test of a large map numbers its readings after the player's own
    static int readings() {
        return OWN_NUMBERS.size();
    }

    /** What is drawn now, summed up. */
    private static ExploredGround drawn() {
        ExploredGround ground = all;
        return crewShown && ground != null ? ground : own;
    }

    static int cubes() {
        return drawn().cubes();
    }

    /** The box round all that is drawn, or empty while there is nothing. */
    static Optional<BoundingBox> reach() {
        return drawn().reach();
    }

    /** The lowest row of the lowest cube that anything is known of. */
    static int lowest() {
        return reach().map(BoundingBox::minY).orElse(Integer.MAX_VALUE);
    }

    static int highestSpace() {
        return drawn().highestSpace();
    }

    /** The highest open block in the column of {@code pos}, or empty when none is known there. */
    static Optional<BlockPos> highestSpace(BlockPos pos) {
        Column column = columns().get(ChunkPos.pack(pos));
        int top = column == null ? ExploredGround.NO_TOP : column.tops()[(pos.getZ() & 15) << 4 | (pos.getX() & 15)];
        return top == ExploredGround.NO_TOP ? Optional.empty() : Optional.of(pos.atY(top));
    }

    static int lowestSpace() {
        return drawn().lowestSpace();
    }

    /** The place nearest {@code pos} that is among what is explored or at {@code pod}: a view never loses both. */
    static Vec3 inSight(Vec3 pos, BlockPos pod) {
        BoundingBox here = new BoundingBox(pod);
        BoundingBox box = drawn().reach()
                .map(known -> BoundingBox.encapsulating(known, here))
                .orElse(here);
        return new Vec3(
                Math.clamp(pos.x, box.minX(), box.maxX() + 1.0),
                Math.clamp(pos.y, box.minY(), box.maxY() + 1.0),
                Math.clamp(pos.z, box.minZ(), box.maxZ() + 1.0));
    }

    static long bytes() {
        return Stream.concat(CUBES.values().stream(), CREW_CUBES.values().stream())
                .mapToLong(cube -> cube.length)
                .sum();
    }

    static Long2ObjectOpenHashMap<IntArrayList> pieces(MapPlane plane) {
        return Objects.requireNonNull(PIECES.get(plane), "filled for each plane");
    }

    static Long2ObjectOpenHashMap<Column> columns() {
        return drawn().columns();
    }

    /** Whether what a view from above draws of the column {@code at} in {@code chunk} is the crew's alone. */
    static boolean isCrews(long chunk, Column drawn, int at) {
        Column mine = own.columns().get(chunk);
        return mine == null || (drawn.visited()[at] > 0 ? mine.visited()[at] == 0 : mine.known()[at] == 0);
    }

    /** The cells of the cube {@code section}, by {@link ExploredSection#index}, or null when none of it is known. */
    static short @Nullable [] cells(long section) {
        short[] cells = OPEN.getAndMoveToLast(section);
        if (cells == null) {
            cells = laid(section, crewShown).orElse(null);
            if (cells == null) {
                return null;
            }
            open(section, cells);
        }
        return cells;
    }

    /** The reading of a number that is not 0. */
    static Reading reading(int number) {
        return READINGS.get(number).orElseThrow();
    }

    /** The place of the reading {@code number} in the order a cut draws them, or 0 for a block never seen. */
    static int order(int number) {
        return ORDERS.getByte(number);
    }

    /** The scanner's own cell for {@code reading}, which says how it is drawn. */
    static Cell cell(Reading reading) {
        return switch (reading.kind()) {
            case OPEN, VISITED -> Cell.AIR;
            case ROCK -> Cell.ROCK;
            case ORE -> new Cell.Ore(reading.state().getBlock());
            case LAVA -> Cell.LAVA;
            case LAVA_NEAR -> Cell.LAVA_NEAR;
            case GAS -> Cell.GAS;
            case FIND_GLINT -> Cell.FIND_GLINT;
            case CAVE_GLINT -> Cell.CAVE_GLINT;
            case FIND -> new Cell.Find(reading.state().getBlock());
        };
    }
}
