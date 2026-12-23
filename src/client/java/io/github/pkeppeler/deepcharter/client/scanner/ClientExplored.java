package io.github.pkeppeler.deepcharter.client.scanner;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice.Cell;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredCubesPayload;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredSection;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading.Kind;
import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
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
 */
final class ClientExplored {
    /** Cubes held unpacked: enough for the cut of one wide view, at 8 KB each. */
    private static final int MAX_OPEN = 2048;

    static final int NO_TOP = Integer.MIN_VALUE;

    /** Every reading by its number; number 0 is a block never seen. */
    private static final List<Optional<Reading>> READINGS = new ArrayList<>(List.of(Optional.empty()));

    /** The place of each reading in the order a cut draws them ({@link Kind#drawOrder}), by its number. */
    private static final ByteArrayList ORDERS = new ByteArrayList(new byte[] {0});

    private static final Long2ObjectOpenHashMap<byte[]> CUBES = new Long2ObjectOpenHashMap<>();
    private static final Long2ObjectLinkedOpenHashMap<short[]> OPEN = new Long2ObjectLinkedOpenHashMap<>();
    private static final Long2ObjectOpenHashMap<Column> COLUMNS = new Long2ObjectOpenHashMap<>();

    /** For each view, the cubes behind each 16 by 16 piece of it ({@link ChunkPos#pack}), as their depths in 16s. */
    private static final Map<MapPlane, Long2ObjectOpenHashMap<IntArrayList>> PIECES = new EnumMap<>(MapPlane.class);

    /** The pictures on screen, which are told what arrives. */
    private static final Set<ExploredPicture> SHOWN = new HashSet<>();

    private static @Nullable ResourceKey<Level> level;

    /** The cubes' reach: the corner of the lowest coordinates and that of the highest, in blocks. */
    private static Optional<BoundingBox> reach = Optional.empty();

    /** The highest and the lowest open block. */
    private static int highestSpace = Integer.MIN_VALUE;

    private static int lowestSpace = Integer.MAX_VALUE;

    /** Whether the server has sent all it had of this level when the map was opened. */
    private static boolean filled;

    static {
        for (MapPlane plane : MapPlane.values()) {
            PIECES.put(plane, new Long2ObjectOpenHashMap<>());
        }
    }

    private ClientExplored() {}

    /**
     * For the 256 block columns of a chunk: how many blocks of each are known, open, and visited by the player, how
     * high the highest open one lies ({@link #NO_TOP} for none), and the highest and lowest visited. A height that is
     * filled in again stays until the next session.
     */
    @SuppressWarnings("ArrayRecordComponent") // never compared, and counted in place
    record Column(int[] known, int[] open, int[] visited, int[] tops, int[] visitedTops, int[] visitedLows) {
        static Column empty() {
            int[] tops = new int[256];
            Arrays.fill(tops, NO_TOP);
            int[] lows = new int[256];
            Arrays.fill(lows, Integer.MAX_VALUE);
            return new Column(new int[256], new int[256], new int[256], tops, tops.clone(), lows);
        }
    }

    static void init() {
        ClientPlayNetworking.registerGlobalReceiver(ExploredCubesPayload.TYPE, (payload, context) -> receive(payload));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            READINGS.subList(1, READINGS.size()).clear();
            ORDERS.size(1);
            forget();
            level = null;
        });
    }

    /** Tells {@code picture} what arrives from now on. */
    static void watch(ExploredPicture picture) {
        SHOWN.add(picture);
    }

    static void unwatch(ExploredPicture picture) {
        SHOWN.remove(picture);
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
        OPEN.clear();
        COLUMNS.clear();
        PIECES.values().forEach(Long2ObjectOpenHashMap::clear);
        reach = Optional.empty();
        highestSpace = Integer.MIN_VALUE;
        lowestSpace = Integer.MAX_VALUE;
        filled = false;
        SHOWN.forEach(ExploredPicture::forget);
    }

    static void receive(ExploredCubesPayload payload) {
        show(payload.level());
        filled |= !payload.more();
        for (Reading reading : payload.readings()) {
            READINGS.add(Optional.of(reading));
            ORDERS.add((byte) reading.kind().drawOrder());
        }
        for (ExploredCubesPayload.Cube cube : payload.cubes()) {
            unpack(cube.packed()).ifPresent(cells -> add(cube.section(), cube.packed(), cells));
        }
    }

    /** The cells of {@code packed}, or empty for a damaged cube, which is left out of the map. */
    private static Optional<short[]> unpack(byte[] packed) {
        try {
            short[] cells = ExploredSection.unpack(packed);
            for (short cell : cells) {
                if (cell < 0 || cell >= READINGS.size()) {
                    throw new IllegalArgumentException("a cube names the reading " + cell + " of " + READINGS.size());
                }
            }
            return Optional.of(cells);
        } catch (IllegalArgumentException e) {
            DeepCharter.LOGGER.warn("A damaged piece of the explored map is not shown: {}", e.toString());
            return Optional.empty();
        }
    }

    private static void add(long section, byte[] packed, short[] cells) {
        BlockPos corner = SectionPos.of(section).origin();
        byte[] before = CUBES.put(section, packed);
        if (before == null) {
            for (MapPlane plane : MapPlane.values()) {
                pieces(plane)
                        .computeIfAbsent(
                                ChunkPos.pack(plane.across(corner) >> 4, plane.down(corner) >> 4),
                                any -> new IntArrayList())
                        .add(plane.depth(corner) >> 4);
            }
            BoundingBox cube = BoundingBox.fromCorners(corner, corner.offset(15, 15, 15));
            reach = Optional.of(
                    reach.map(box -> BoundingBox.encapsulating(box, cube)).orElse(cube));
        } else {
            count(section, ExploredSection.unpack(before), -1);
        }
        count(section, cells, 1);
        open(section, cells);
        SHOWN.forEach(picture -> picture.arrived(corner));
    }

    private static void count(long section, short[] cells, int by) {
        Column column = COLUMNS.computeIfAbsent(
                ChunkPos.pack(SectionPos.x(section), SectionPos.z(section)), any -> Column.empty());
        int bottom = SectionPos.y(section) << 4;
        for (int i = 0; i < cells.length; i++) {
            if (cells[i] == 0) {
                continue;
            }
            int at = i & 255;
            int y = bottom + (i >> 8);
            Kind kind = reading(cells[i]).kind();
            column.known()[at] += by;
            if (kind.isSpace()) {
                column.open()[at] += by;
                column.tops()[at] = Math.max(column.tops()[at], y);
                highestSpace = Math.max(highestSpace, y);
                lowestSpace = Math.min(lowestSpace, y);
            }
            if (kind == Kind.VISITED) {
                column.visited()[at] += by;
                column.visitedTops()[at] = Math.max(column.visitedTops()[at], y);
                column.visitedLows()[at] = Math.min(column.visitedLows()[at], y);
            }
        }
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

    /** How many numbers have a reading, the 0 of the unknown among them. */
    // test-seam: the test of a large map numbers its readings after the player's own
    static int readings() {
        return READINGS.size();
    }

    static int cubes() {
        return CUBES.size();
    }

    /** The lowest row of the lowest cube that anything is known of. */
    static int lowest() {
        return reach.map(BoundingBox::minY).orElse(Integer.MAX_VALUE);
    }

    static int highestSpace() {
        return highestSpace;
    }

    /** The highest open block in the column of {@code pos}, or empty when none is known there. */
    static Optional<BlockPos> highestSpace(BlockPos pos) {
        Column column = COLUMNS.get(ChunkPos.pack(pos));
        int top = column == null ? NO_TOP : column.tops()[(pos.getZ() & 15) << 4 | (pos.getX() & 15)];
        return top == NO_TOP ? Optional.empty() : Optional.of(pos.atY(top));
    }

    static int lowestSpace() {
        return lowestSpace;
    }

    /** The place nearest {@code pos} that is among what is explored or at {@code pod}: a view never loses both. */
    static Vec3 inSight(Vec3 pos, BlockPos pod) {
        BoundingBox here = new BoundingBox(pod);
        BoundingBox box =
                reach.map(known -> BoundingBox.encapsulating(known, here)).orElse(here);
        return new Vec3(
                Math.clamp(pos.x, box.minX(), box.maxX() + 1.0),
                Math.clamp(pos.y, box.minY(), box.maxY() + 1.0),
                Math.clamp(pos.z, box.minZ(), box.maxZ() + 1.0));
    }

    static long bytes() {
        return CUBES.values().stream().mapToLong(cube -> cube.length).sum();
    }

    static Long2ObjectOpenHashMap<IntArrayList> pieces(MapPlane plane) {
        return Objects.requireNonNull(PIECES.get(plane), "filled for each plane");
    }

    static Long2ObjectOpenHashMap<Column> columns() {
        return COLUMNS;
    }

    /** The cells of the cube {@code section}, by {@link ExploredSection#index}, or null when none of it is known. */
    static short @Nullable [] cells(long section) {
        short[] cells = OPEN.getAndMoveToLast(section);
        if (cells == null) {
            byte[] packed = CUBES.get(section);
            if (packed == null) {
                return null;
            }
            cells = ExploredSection.unpack(packed);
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
