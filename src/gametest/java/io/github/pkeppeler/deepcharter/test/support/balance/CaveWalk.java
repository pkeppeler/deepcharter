package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.ore.OreType;
import java.util.ArrayDeque;
import org.jspecify.annotations.Nullable;

/**
 * A pilot sent down through one patch of real terrain, looking for ore they can see (#2294). They bore straight down,
 * and where the bore opens on a cave they fly it: to the nearest ore on a wall, take the seam it is in, and on to the
 * next, until none is within {@link #GIVE_UP} blocks of flight. Then they bore on down from where they are.
 *
 * <p>It works on a copy of the patch, one byte a block, so one patch can be walked by many pilots from many columns.
 */
final class CaveWalk {
    /**
     * The byte of rock, and of open space (air or water: a pod flies in both). An ore is its index from {@link
     * #ORE}.
     */
    static final byte ROCK = 0;

    static final byte OPEN = 1;
    static final byte ORE = 2;

    /** (A) A pilot leaves a cave once no more ore is in sight within this many blocks of flight. */
    static final int GIVE_UP = 24;
    /** (A) Ore this many blocks from the pod, or nearer, is taken from where the pod is. */
    static final int REACH = 4;
    /** (A) An opening of fewer places for the pod than this is a crack and not a cave: the pilot bores on. */
    static final int CAVE_PLACES = 60;
    /** (A) A pilot leaves a cave after this many ores: more than any built pod's bay holds from one cave. */
    static final int ENOUGH = 60;

    private static final int POD_HEIGHT = 3;

    private final byte[] cells;
    private final int side;
    private final int height;
    private final int podWidth;
    /**
     * How far each place is from where the search began, plus {@link #searchBase}: a value under the base is an older
     * search's, so a new search clears nothing.
     */
    private final int[] seen;

    private int searchBase;

    /**
     * @param cells the patch by y, then z, then x: {@code side} blocks on x and z, {@code height} on y, row 0
     * lowest
     */
    CaveWalk(byte[] cells, int side, int height, int podWidth) {
        this.cells = cells;
        this.side = side;
        this.height = height;
        this.podWidth = podWidth;
        this.seen = new int[cells.length];
    }

    /** What pilots met in one zone, summed: integers only, so every machine adds them up alike. */
    static final class Tally {
        /** Rows of rock bored, and rows of open cave dropped through. */
        long bored;

        long open;
        long caves;
        long flown;
        final long[] ores = new long[OreType.values().length];
    }

    /** Sends a pilot down from {@code (x, z)} through rows {@code top} to {@code bottom}, and adds what they met. */
    void descend(int x, int z, int top, int bottom, Tally tally) {
        boolean[] taken = new boolean[cells.length];
        int px = x;
        int pz = z;
        int y = top;
        boolean inCave = false;
        while (y >= bottom) {
            boolean fits = y + POD_HEIGHT - 1 <= top && fits(px, y, pz);
            if (!fits) {
                inCave = false;
                if (rock(px, y, pz)) {
                    tally.bored++;
                } else {
                    tally.open++;
                }
                y--;
                continue;
            }
            if (inCave) {
                tally.open++;
                y--;
                continue;
            }
            inCave = true;
            int at = fly(index(px, y, pz), top, bottom, taken, tally);
            y = at / (side * side);
            pz = at / side % side;
            px = at % side;
        }
    }

    /** Flies the cave from {@code start} and returns where the pilot ends up. */
    private int fly(int start, int top, int bottom, boolean[] taken, Tally tally) {
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        int at = start;
        int got = 0;
        boolean counted = false;
        while (got < ENOUGH) {
            searchBase += GIVE_UP + 2;
            queue.clear();
            seen[at] = searchBase;
            queue.add(at);
            int found = -1;
            int places = 0;
            while (!queue.isEmpty()) {
                int cell = queue.remove();
                places++;
                if (oreNear(cell, top, bottom, taken)) {
                    found = cell;
                    break;
                }
                if (seen[cell] == searchBase + GIVE_UP) {
                    continue;
                }
                int cy = cell / (side * side);
                int cz = cell / side % side;
                int cx = cell % side;
                step(cx, cy - 1, cz, top, bottom, seen[cell], queue);
                step(cx - 1, cy, cz, top, bottom, seen[cell], queue);
                step(cx + 1, cy, cz, top, bottom, seen[cell], queue);
                step(cx, cy, cz - 1, top, bottom, seen[cell], queue);
                step(cx, cy, cz + 1, top, bottom, seen[cell], queue);
                step(cx, cy + 1, cz, top, bottom, seen[cell], queue);
            }
            if (!counted) {
                if (found < 0 && places < CAVE_PLACES) {
                    return at;
                }
                tally.caves++;
                counted = true;
            }
            if (found < 0) {
                return at;
            }
            tally.flown += seen[found] - searchBase;
            got += take(found, top, bottom, taken, tally);
            at = found;
        }
        return at;
    }

    private void step(int x, int y, int z, int top, int bottom, int from, ArrayDeque<Integer> queue) {
        if (y < bottom || y + POD_HEIGHT - 1 > top || x < 0 || z < 0 || x + podWidth > side || z + podWidth > side) {
            return;
        }
        int next = index(x, y, z);
        if (seen[next] < searchBase && fits(x, y, z)) {
            seen[next] = from + 1;
            queue.add(next);
        }
    }

    private boolean oreNear(int cell, int top, int bottom, boolean[] taken) {
        return ores(cell, top, bottom, taken, null) > 0;
    }

    private int take(int cell, int top, int bottom, boolean[] taken, Tally tally) {
        return ores(cell, top, bottom, taken, tally);
    }

    /** The ores on a face within reach of the pod at {@code cell}: one is enough to look, all of them to take. */
    private int ores(int cell, int top, int bottom, boolean[] taken, @Nullable Tally into) {
        int cy = cell / (side * side);
        int cz = cell / side % side;
        int cx = cell % side;
        int count = 0;
        for (int y = Math.max(bottom, cy - REACH); y <= Math.min(top, cy + POD_HEIGHT - 1 + REACH); y++) {
            for (int z = Math.max(0, cz - REACH); z <= Math.min(side - 1, cz + podWidth - 1 + REACH); z++) {
                for (int x = Math.max(0, cx - REACH); x <= Math.min(side - 1, cx + podWidth - 1 + REACH); x++) {
                    int ore = index(x, y, z);
                    if (cells[ore] < ORE || taken[ore] || !onFace(x, y, z)) {
                        continue;
                    }
                    count++;
                    if (into == null) {
                        return count;
                    }
                    taken[ore] = true;
                    into.ores[cells[ore] - ORE]++;
                }
            }
        }
        return count;
    }

    private boolean onFace(int x, int y, int z) {
        return open(x - 1, y, z)
                || open(x + 1, y, z)
                || open(x, y - 1, z)
                || open(x, y + 1, z)
                || open(x, y, z - 1)
                || open(x, y, z + 1);
    }

    private boolean open(int x, int y, int z) {
        return x >= 0 && y >= 0 && z >= 0 && x < side && y < height && z < side && cells[index(x, y, z)] == OPEN;
    }

    private boolean fits(int x, int y, int z) {
        for (int dy = 0; dy < POD_HEIGHT; dy++) {
            for (int dz = 0; dz < podWidth; dz++) {
                for (int dx = 0; dx < podWidth; dx++) {
                    if (!open(x + dx, y + dy, z + dz)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /** True when the drill has anything to bore in the row the pod stands over. */
    private boolean rock(int x, int y, int z) {
        for (int dz = 0; dz < podWidth; dz++) {
            for (int dx = 0; dx < podWidth; dx++) {
                if (!open(x + dx, y, z + dz)) {
                    return true;
                }
            }
        }
        return false;
    }

    private int index(int x, int y, int z) {
        return (y * side + z) * side + x;
    }
}
