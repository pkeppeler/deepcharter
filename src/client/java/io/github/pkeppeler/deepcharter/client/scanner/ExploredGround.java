package io.github.pkeppeler.deepcharter.client.scanner;

import io.github.pkeppeler.deepcharter.scanner.explored.Reading.Kind;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * What the views draw from besides the cells themselves, summed up as the cubes come and go: the columns seen from
 * above, and how far the ground reaches. {@link ClientExplored} has one for the player's own ground, and once there is
 * any one for that with the crew's, so a pod without the crew map shows the first at once.
 */
final class ExploredGround {
    static final int NO_TOP = Integer.MIN_VALUE;
    static final int NO_LOW = Integer.MAX_VALUE;

    /** The cubes with something in them. */
    private final LongOpenHashSet cubes = new LongOpenHashSet();

    private final Long2ObjectOpenHashMap<Column> columns = new Long2ObjectOpenHashMap<>();

    /** The cubes' reach: the corner of the lowest coordinates and that of the highest, in blocks. */
    private Optional<BoundingBox> reach = Optional.empty();

    /** The highest and the lowest open block. */
    private int highestSpace = NO_TOP;

    private int lowestSpace = NO_LOW;

    /** Whether something has been taken away since the reach and the two heights were worked out. */
    private boolean shrunk;

    /**
     * For the 256 block columns of a chunk: how many blocks of each are known, open and visited, and the highest and
     * lowest open and visited ones ({@link #NO_TOP} and {@link #NO_LOW} for none). A height that is filled in again
     * stays until the column is worked out anew.
     */
    @SuppressWarnings("ArrayRecordComponent") // never compared, and counted in place
    record Column(
            int[] known, int[] open, int[] visited, int[] tops, int[] lows, int[] visitedTops, int[] visitedLows) {
        static Column empty() {
            int[] tops = new int[256];
            Arrays.fill(tops, NO_TOP);
            int[] lows = new int[256];
            Arrays.fill(lows, NO_LOW);
            return new Column(new int[256], new int[256], new int[256], tops, lows, tops.clone(), lows.clone());
        }

        private Column copy() {
            return new Column(
                    known.clone(),
                    open.clone(),
                    visited.clone(),
                    tops.clone(),
                    lows.clone(),
                    visitedTops.clone(),
                    visitedLows.clone());
        }
    }

    /** Another that begins with the same in it. */
    ExploredGround copy() {
        ExploredGround copy = new ExploredGround();
        copy.cubes.addAll(cubes);
        columns.long2ObjectEntrySet()
                .forEach(column ->
                        copy.columns.put(column.getLongKey(), column.getValue().copy()));
        copy.shrunk = true;
        return copy;
    }

    /** Counts the {@code cells} of a cube, {@code before} which it held those, if it was there. */
    void put(long section, Optional<short[]> before, short[] cells) {
        before.ifPresent(old -> count(section, old, -1));
        count(section, cells, 1);
        if (cubes.add(section)) {
            reach = Optional.of(reachWith(reach, section));
        }
    }

    /** Works out the chunk {@code chunk} anew from {@code held}: the cells of all that is left in it, by cube. */
    void recount(long chunk, Long2ObjectOpenHashMap<short[]> held) {
        columns.remove(chunk);
        held.long2ObjectEntrySet().forEach(cube -> count(cube.getLongKey(), cube.getValue(), 1));
        shrunk = true;
    }

    /** Forgets that there is anything in the cube {@code section}, whose chunk is then recounted. */
    void remove(long section) {
        cubes.remove(section);
        shrunk = true;
    }

    private static BoundingBox reachWith(Optional<BoundingBox> reach, long section) {
        BlockPos corner = SectionPos.of(section).origin();
        BoundingBox cube = BoundingBox.fromCorners(corner, corner.offset(15, 15, 15));
        return reach.map(box -> BoundingBox.encapsulating(box, cube)).orElse(cube);
    }

    private void count(long section, short[] cells, int by) {
        Column column = columns.computeIfAbsent(
                ChunkPos.pack(SectionPos.x(section), SectionPos.z(section)), any -> Column.empty());
        int bottom = SectionPos.y(section) << 4;
        for (int i = 0; i < cells.length; i++) {
            if (cells[i] == 0) {
                continue;
            }
            int at = i & 255;
            int y = bottom + (i >> 8);
            Kind kind = ClientExplored.reading(cells[i]).kind();
            column.known()[at] += by;
            if (kind.isSpace()) {
                column.open()[at] += by;
                column.tops()[at] = Math.max(column.tops()[at], y);
                column.lows()[at] = Math.min(column.lows()[at], y);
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

    /** Works out the reach and the heights again when something has been taken away: once, however much it was. */
    private void settle() {
        if (!shrunk) {
            return;
        }
        shrunk = false;
        reach = Optional.empty();
        cubes.forEach((long section) -> reach = Optional.of(reachWith(reach, section)));
        highestSpace = NO_TOP;
        lowestSpace = NO_LOW;
        for (Column column : columns.values()) {
            for (int i = 0; i < 256; i++) {
                highestSpace = Math.max(highestSpace, column.tops()[i]);
                lowestSpace = Math.min(lowestSpace, column.lows()[i]);
            }
        }
    }

    int cubes() {
        return cubes.size();
    }

    Long2ObjectOpenHashMap<Column> columns() {
        return columns;
    }

    Optional<BoundingBox> reach() {
        settle();
        return reach;
    }

    int highestSpace() {
        settle();
        return highestSpace;
    }

    int lowestSpace() {
        settle();
        return lowestSpace;
    }
}
