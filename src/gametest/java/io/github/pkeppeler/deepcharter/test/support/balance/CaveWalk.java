package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.ore.OreType;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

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
    /**
     * (A) A pilot leaves a cave after this many ores: twenty dives' worth for one who takes every second ore. Much
     * less and the zone runs dry on the page and not in the ground: at 60, most caves of the top zone ended here.
     */
    static final int ENOUGH = 400;
    /** Goldium blocks on a face, each touching the next, that make a seam, as {@code CaveOreFeature}'s smallest. */
    static final int SEAM = 3;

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
    /** Where an ore waits on a face of the zone, and how many of those the pod takes from each place. */
    private final boolean[] loot;

    private final short[] near;
    /** The Goldium of the zone that lies in a seam. */
    private final Set<Integer> goldSeams = new HashSet<>();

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
        this.loot = new boolean[cells.length];
        this.near = new short[cells.length];
    }

    /** One cave as one pilot flew it. */
    static final class Cave {
        /** Its ores by their {@link OreType} ordinal, in the order the pilot came to them. */
        final List<Byte> ores = new ArrayList<>();
        /** How many ores the pilot had seen in it when they came to its first Goldium, -1 for none. */
        int goldAt = -1;
        /** The same for the first Goldium of a seam. */
        int goldSeamAt = -1;
    }

    /** What pilots met in one zone, summed: integers only, so every machine adds them up alike. */
    static final class Tally {
        /** Rows gone down, and the rows of those that were rock to bore. */
        long rows;

        long bored;
        long flown;
        final List<Cave> caves = new ArrayList<>();
        final long[] ores = new long[OreType.values().length];
    }

    /** Sends a pilot down from {@code (x, z)} through rows {@code top} to {@code bottom}, and adds what they met. */
    void descend(int x, int z, int top, int bottom, Tally tally) {
        List<Integer> taken = new ArrayList<>();
        tally.rows += top - bottom + 1;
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
                }
                y--;
                continue;
            }
            if (inCave) {
                y--;
                continue;
            }
            inCave = true;
            int at = fly(index(px, y, pz), top, bottom, taken, tally);
            y = at / (side * side);
            pz = at / side % side;
            px = at % side;
        }
        // The next pilot finds the zone as this one did.
        for (int ore : taken) {
            loot[ore] = true;
            count(ore, 1);
        }
    }

    /** Flies the cave from {@code start} and returns where the pilot ends up. */
    private int fly(int start, int top, int bottom, List<Integer> taken, Tally tally) {
        Cave cave = new Cave();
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
                if (near[cell] > 0) {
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
                tally.caves.add(cave);
                counted = true;
            }
            if (found < 0) {
                return at;
            }
            tally.flown += seen[found] - searchBase;
            got += take(found, taken, tally, cave);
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

    /** Takes the ores on a face within reach of the pod at {@code cell}, those not taken yet, and returns how many. */
    private int take(int cell, List<Integer> taken, Tally tally, Cave cave) {
        int before = taken.size();
        for (int ore : reach(cell, true)) {
            if (loot[ore]) {
                loot[ore] = false;
                count(ore, -1);
                taken.add(ore);
                int type = cells[ore] - ORE;
                tally.ores[type]++;
                cave.ores.add((byte) type);
                if (type == OreType.GOLDIUM.ordinal() && cave.goldAt < 0) {
                    cave.goldAt = cave.ores.size() - 1;
                }
                if (goldSeams.contains(ore) && cave.goldSeamAt < 0) {
                    cave.goldSeamAt = cave.ores.size() - 1;
                }
            }
        }
        return taken.size() - before;
    }

    /** Adds {@code by} to every place the pod can take {@code ore} from. */
    private void count(int ore, int by) {
        for (int place : reach(ore, false)) {
            near[place] += (short) by;
        }
    }

    /** The blocks a pod at {@code cell} reaches, or the places a pod reaches the block at {@code cell} from. */
    private int[] reach(int cell, boolean fromPod) {
        int cy = cell / (side * side);
        int cz = cell / side % side;
        int cx = cell % side;
        int tall = POD_HEIGHT - 1 + REACH;
        int wide = podWidth - 1 + REACH;
        int y0 = Math.max(0, cy - (fromPod ? REACH : tall));
        int y1 = Math.min(height - 1, cy + (fromPod ? tall : REACH));
        int z0 = Math.max(0, cz - (fromPod ? REACH : wide));
        int z1 = Math.min(side - 1, cz + (fromPod ? wide : REACH));
        int x0 = Math.max(0, cx - (fromPod ? REACH : wide));
        int x1 = Math.min(side - 1, cx + (fromPod ? wide : REACH));
        int[] found = new int[(y1 - y0 + 1) * (z1 - z0 + 1) * (x1 - x0 + 1)];
        int next = 0;
        for (int y = y0; y <= y1; y++) {
            for (int z = z0; z <= z1; z++) {
                for (int x = x0; x <= x1; x++) {
                    found[next++] = index(x, y, z);
                }
            }
        }
        return found;
    }

    /** Marks the ores on faces of rows {@code bottom} to {@code top}, the zone that the next pilots work. */
    void enter(int top, int bottom) {
        Arrays.fill(loot, false);
        Arrays.fill(near, (short) 0);
        goldSeams.clear();
        for (int y = bottom; y <= top; y++) {
            for (int z = 0; z < side; z++) {
                for (int x = 0; x < side; x++) {
                    int ore = index(x, y, z);
                    if (cells[ore] >= ORE && onFace(x, y, z)) {
                        loot[ore] = true;
                        count(ore, 1);
                    }
                }
            }
        }
        findGoldSeams();
    }

    /** Finds the seams: Goldium on faces, {@link #SEAM} blocks or more that touch. */
    private void findGoldSeams() {
        Set<Integer> looked = new HashSet<>();
        for (int start = 0; start < cells.length; start++) {
            if (!loot[start] || !gold(start) || !looked.add(start)) {
                continue;
            }
            List<Integer> seam = new ArrayList<>(List.of(start));
            for (int next = 0; next < seam.size(); next++) {
                int at = seam.get(next);
                int x = at % side;
                int z = at / side % side;
                int y = at / (side * side);
                int[] beside = {
                    x > 0 ? at - 1 : at,
                    x < side - 1 ? at + 1 : at,
                    z > 0 ? at - side : at,
                    z < side - 1 ? at + side : at,
                    y > 0 ? at - side * side : at,
                    y < height - 1 ? at + side * side : at
                };
                for (int block : beside) {
                    if (loot[block] && gold(block) && looked.add(block)) {
                        seam.add(block);
                    }
                }
            }
            if (seam.size() >= SEAM) {
                goldSeams.addAll(seam);
            }
        }
    }

    private boolean gold(int cell) {
        return cells[cell] == ORE + OreType.GOLDIUM.ordinal();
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
