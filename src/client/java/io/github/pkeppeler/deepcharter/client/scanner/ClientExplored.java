package io.github.pkeppeler.deepcharter.client.scanner;

import io.github.pkeppeler.deepcharter.scanner.ScanSlice.Cell;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredCubesPayload;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredSection;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading.Kind;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

/**
 * What the server has sent of the player's explored map (#2264), kept until the player disconnects. It holds the level
 * the last cubes were in; the campaign world is one level. Client thread only.
 */
final class ClientExplored {
    /** Cubes held unpacked: enough for the cut of one wide view. */
    private static final int MAX_OPEN = 1024;

    static final int NO_TOP = Integer.MIN_VALUE;

    /** Every reading by its number; number 0 is a block never seen. */
    private static final List<Optional<Reading>> READINGS = new ArrayList<>(List.of(Optional.empty()));

    private static final Long2ObjectOpenHashMap<byte[]> CUBES = new Long2ObjectOpenHashMap<>();
    private static final Long2ObjectLinkedOpenHashMap<short[]> OPEN = new Long2ObjectLinkedOpenHashMap<>();
    private static final Long2ObjectOpenHashMap<Column> COLUMNS = new Long2ObjectOpenHashMap<>();
    private static @Nullable ResourceKey<Level> level;

    private static int lowest = Integer.MAX_VALUE;

    /** Whether the server has sent all it had when the map was opened, once in this session. */
    private static boolean filled;

    /** Counts what arrives, so a picture knows when it is out of date. */
    private static int revision;

    private ClientExplored() {}

    /**
     * For the 256 block columns of a chunk, how many blocks of each are open, how many of those the player has been
     * in, how many are known, and how high the
     * highest open one lies ({@link #NO_TOP} for none). A top that is filled in again stays until the next session.
     */
    @SuppressWarnings("ArrayRecordComponent") // never compared, and counted in place
    record Column(int[] open, int[] visited, int[] known, int[] tops) {}

    static void init() {
        ClientPlayNetworking.registerGlobalReceiver(ExploredCubesPayload.TYPE, (payload, context) -> receive(payload));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
    }

    private static void clear() {
        READINGS.subList(1, READINGS.size()).clear();
        CUBES.clear();
        OPEN.clear();
        COLUMNS.clear();
        lowest = Integer.MAX_VALUE;
        level = null;
        filled = false;
        revision++;
    }

    private static void receive(ExploredCubesPayload payload) {
        if (level != payload.level()) {
            CUBES.clear();
            OPEN.clear();
            COLUMNS.clear();
            lowest = Integer.MAX_VALUE;
            level = payload.level();
        }
        filled |= !payload.more();
        payload.readings().forEach(reading -> READINGS.add(Optional.of(reading)));
        for (ExploredCubesPayload.Cube cube : payload.cubes()) {
            lowest = Math.min(lowest, SectionPos.y(cube.section()) << 4);
            byte[] before = CUBES.get(cube.section());
            if (before != null) {
                count(cube.section(), ExploredSection.unpack(before), -1);
            }
            CUBES.put(cube.section(), cube.packed());
            short[] cells = ExploredSection.unpack(cube.packed());
            count(cube.section(), cells, 1);
            open(cube.section(), cells);
        }
        revision++;
    }

    private static void count(long section, short[] cells, int by) {
        Column column = COLUMNS.computeIfAbsent(ChunkPos.pack(SectionPos.x(section), SectionPos.z(section)), any -> {
            int[] tops = new int[256];
            Arrays.fill(tops, NO_TOP);
            return new Column(new int[256], new int[256], new int[256], tops);
        });
        int bottom = SectionPos.y(section) << 4;
        for (int i = 0; i < cells.length; i++) {
            if (cells[i] != 0) {
                column.known()[i & 255] += by;
                if (reading(cells[i]).kind() == Kind.VISITED) {
                    column.visited()[i & 255] += by;
                }
                if (reading(cells[i]).kind().isSpace()) {
                    column.open()[i & 255] += by;
                    column.tops()[i & 255] = Math.max(column.tops()[i & 255], bottom + (i >> 8));
                }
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

    static int revision() {
        return revision;
    }

    static int cubes() {
        return CUBES.size();
    }

    /** The lowest row of the lowest cube that anything is known of. */
    static int lowest() {
        return lowest;
    }

    static long bytes() {
        return CUBES.values().stream().mapToLong(cube -> cube.length).sum();
    }

    static LongSet sections() {
        return CUBES.keySet();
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
