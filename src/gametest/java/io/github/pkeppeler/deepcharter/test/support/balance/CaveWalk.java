package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.ore.OreTuning;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HardLanding;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * A pilot sent down through one patch of real terrain, looking for ore they can see (#2294). They bore straight down,
 * and where the bore opens on a cave they fly it: to the nearest ore on a wall, take the seam it is in, and on to the
 * next, until none is within {@link #GIVE_UP} blocks of flight. Then they bore on down from where they are.
 *
 * <p>It works on a copy of the patch, one byte a block, so one patch can be walked by many pilots from many columns.
 */
final class CaveWalk {
    /** What a block is to a pilot. A pod flies in air and in water. An ore is its index from {@link #ORE}. */
    static final byte ROCK = 0;

    static final byte OPEN = 1;
    static final byte WATER = 2;
    static final byte GAS = 3;
    static final byte LAVA = 4;
    static final byte ORE = 5;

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
    /** The gas that this pilot has set off and the lava they have opened: neither hurts twice. */
    private final Set<Integer> spent = new HashSet<>();
    /** The lava that a coolant system would have quenched for this pilot. */
    private final Set<Integer> quenched = new HashSet<>();
    /** The number of the pilot who drilled each block away last. A new number clears them all. */
    private final int[] dug;

    private int pilot;
    /** The search of {@link #stands} that looked at each place last. */
    private final int[] looked;

    private int search;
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
        this.dug = new int[cells.length];
        this.looked = new int[cells.length];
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
        /** Rows gone down, and the rows of those that held rock to bore. */
        long rows;

        long rock;
        long flown;
        final List<Cave> caves = new ArrayList<>();
        final long[] ores = new long[OreType.values().length];
        /** Danger met in rows bored down, and in the slabs bored to take ores off walls. */
        final Danger bored = new Danger();

        final Danger taking = new Danger();
        /** Drops from a bore into a cave with a dry floor, long enough to hurt with no rotor, and their blocks. */
        long falls;

        long fallen;
    }

    /** Gas pockets that a drill set off, and slabs that opened lava. */
    static final class Danger {
        long gas;
        long lava;
        /** The lava blocks in those slabs and in the ring round each: what a coolant system has to quench. */
        long lavaBlocks;
        /** Slabs with anything in them to drill. */
        long slabs;
    }

    /** Sends a pilot down from {@code (x, z)} through rows {@code top} to {@code bottom}, and adds what they met. */
    void descend(int x, int z, int top, int bottom, Tally tally) {
        List<Integer> taken = new ArrayList<>();
        spent.clear();
        pilot++;
        quenched.clear();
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
                    tally.rock++;
                    bore(px, px + podWidth - 1, y, y, pz, pz + podWidth - 1, tally.bored);
                }
                y--;
                continue;
            }
            if (inCave) {
                y--;
                continue;
            }
            inCave = true;
            drop(px, y, pz, tally);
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

    /** Counts the fall of a pod whose bore opens on a cave at {@code (x, y, z)}, if it would hurt. */
    private void drop(int x, int y, int z, Tally tally) {
        int floor = y;
        while (floor > 0 && fits(x, floor - 1, z)) {
            floor--;
        }
        int blocks = y - floor;
        // Vanilla forgets a fall that ends in water.
        if (cells[index(x, floor, z)] != WATER
                && HardLanding.isHard(PodStats.base(), HardLanding.freeFallSpeed(blocks))) {
            tally.falls++;
            tally.fallen += blocks;
        }
    }

    /**
     * Adds the danger in a slab that the drill bores. A pocket's blast takes the pockets in its reach with it, as
     * {@code GasHazard} does. Lava runs in from the slab's own blocks, from beside them and from above, never up.
     */
    private void bore(int x0, int x1, int y0, int y1, int z0, int z1, Danger danger) {
        boolean lava = false;
        boolean solid = false;
        for (int y = y0; y <= y1; y++) {
            for (int z = z0; z <= z1; z++) {
                for (int x = x0; x <= x1; x++) {
                    if (outside(x, y, z) || open(x, y, z) || dug[index(x, y, z)] == pilot) {
                        continue;
                    }
                    solid = true;
                    dug[index(x, y, z)] = pilot;
                    if (cells[index(x, y, z)] == GAS && !spent.contains(index(x, y, z))) {
                        danger.gas++;
                        blast(x, y, z);
                    }
                    lava |= opensLava(x, y, z);
                    lava |= opensLava(x - 1, y, z);
                    lava |= opensLava(x + 1, y, z);
                    lava |= opensLava(x, y, z - 1);
                    lava |= opensLava(x, y, z + 1);
                    lava |= opensLava(x, y + 1, z);
                }
            }
        }
        if (lava) {
            danger.lava++;
        }
        if (solid) {
            danger.slabs++;
            danger.lavaBlocks += lavaRound(x0, x1, y0, y1, z0, z1);
        }
    }

    /** The lava in a slab and the ring round it across the bore, as {@code PodCoolant.ahead} looks at it. */
    private int lavaRound(int x0, int x1, int y0, int y1, int z0, int z1) {
        int xs = x0 == x1 ? 0 : 1;
        int ys = y0 == y1 ? 0 : 1;
        int zs = z0 == z1 ? 0 : 1;
        int lava = 0;
        for (int y = y0 - ys; y <= y1 + ys; y++) {
            for (int z = z0 - zs; z <= z1 + zs; z++) {
                for (int x = x0 - xs; x <= x1 + xs; x++) {
                    if (!outside(x, y, z) && cells[index(x, y, z)] == LAVA && quenched.add(index(x, y, z))) {
                        lava++;
                    }
                }
            }
        }
        return lava;
    }

    private void blast(int x, int y, int z) {
        int radius = OreTuning.DEFAULT.blastRadius();
        for (int by = y - radius; by <= y + radius; by++) {
            for (int bz = z - radius; bz <= z + radius; bz++) {
                for (int bx = x - radius; bx <= x + radius; bx++) {
                    if (!outside(bx, by, bz) && cells[index(bx, by, bz)] == GAS) {
                        spent.add(index(bx, by, bz));
                    }
                }
            }
        }
    }

    private boolean opensLava(int x, int y, int z) {
        return !outside(x, y, z) && cells[index(x, y, z)] == LAVA && spent.add(index(x, y, z));
    }

    /** Places that a pod at {@code cell} flies to in a few blocks, the nearest first: where it can take an ore from. */
    private List<Integer> stands(int cell) {
        List<Integer> stands = new ArrayList<>(List.of(cell));
        looked[cell] = ++search;
        int ring = 1;
        int from = 0;
        while (ring <= REACH + podWidth && from < stands.size()) {
            int to = stands.size();
            for (; from < to; from++) {
                int at = stands.get(from);
                int y = at / (side * side);
                int z = at / side % side;
                int x = at % side;
                stand(x - 1, y, z, stands);
                stand(x + 1, y, z, stands);
                stand(x, y - 1, z, stands);
                stand(x, y + 1, z, stands);
                stand(x, y, z - 1, stands);
                stand(x, y, z + 1, stands);
            }
            ring++;
        }
        return stands;
    }

    private void stand(int x, int y, int z, List<Integer> stands) {
        if (!outside(x, y, z) && looked[index(x, y, z)] != search && fits(x, y, z)) {
            looked[index(x, y, z)] = search;
            stands.add(index(x, y, z));
        }
    }

    /**
     * Bores to {@code ore} from the place among {@code stands} that leaves the fewest slabs to drill on the way. An
     * ore that none faces, such as one in a roof, takes a slab of its own.
     */
    private void boreTo(int ore, List<Integer> stands, Danger danger) {
        @Nullable Lane best = null;
        int fewest = Integer.MAX_VALUE;
        for (int stand : stands) {
            Lane lane = lane(ore, stand);
            if (lane == null || lane.slabs() > REACH) {
                continue;
            }
            int solid = 0;
            for (int slab = 0; slab < lane.slabs() && solid < fewest; slab++) {
                solid += isSolid(lane, slab) ? 1 : 0;
            }
            if (solid < fewest) {
                fewest = solid;
                best = lane;
            }
            if (fewest <= 1) {
                break;
            }
        }
        if (best == null) {
            int y = ore / (side * side);
            int z = ore / side % side;
            int x = ore % side;
            bore(x, x, y, y + POD_HEIGHT - 1, z, z + podWidth - 1, danger);
            return;
        }
        for (int slab = 0; slab < best.slabs(); slab++) {
            int x = best.x + slab * best.dx;
            int y = best.y + slab * best.dy;
            int z = best.z + slab * best.dz;
            bore(x, x + best.wide(), y, y + best.tall(), z, z + best.deep(), danger);
        }
    }

    /** The slabs a pod bores along one axis: the low corner of the first, the step to the next, and how many. */
    private record Lane(int x, int y, int z, int dx, int dy, int dz, int slabs, int podWidth) {
        private int wide() {
            return dx == 0 ? podWidth - 1 : 0;
        }

        private int deep() {
            return dz == 0 ? podWidth - 1 : 0;
        }

        private int tall() {
            return dy == 0 ? POD_HEIGHT - 1 : 0;
        }
    }

    /** The way straight from the pod at {@code stand} to {@code ore}; null when the pod does not face it. */
    private @Nullable Lane lane(int ore, int stand) {
        int y = ore / (side * side);
        int z = ore / side % side;
        int x = ore % side;
        int py = stand / (side * side);
        int pz = stand / side % side;
        int px = stand % side;
        boolean inX = x >= px && x < px + podWidth;
        boolean inY = y >= py && y < py + POD_HEIGHT;
        boolean inZ = z >= pz && z < pz + podWidth;
        // A pod never bores up.
        if (inX && inZ && y < py) {
            return new Lane(px, py - 1, pz, 0, -1, 0, py - y, podWidth);
        }
        if (inY && inZ) {
            return x < px
                    ? new Lane(px - 1, py, pz, -1, 0, 0, px - x, podWidth)
                    : new Lane(px + podWidth, py, pz, 1, 0, 0, x - (px + podWidth - 1), podWidth);
        }
        if (inY && inX) {
            return z < pz
                    ? new Lane(px, py, pz - 1, 0, 0, -1, pz - z, podWidth)
                    : new Lane(px, py, pz + podWidth, 0, 0, 1, z - (pz + podWidth - 1), podWidth);
        }
        return null;
    }

    private boolean isSolid(Lane lane, int slab) {
        int x0 = lane.x + slab * lane.dx;
        int y0 = lane.y + slab * lane.dy;
        int z0 = lane.z + slab * lane.dz;
        for (int y = y0; y <= y0 + lane.tall(); y++) {
            for (int z = z0; z <= z0 + lane.deep(); z++) {
                for (int x = x0; x <= x0 + lane.wide(); x++) {
                    if (!outside(x, y, z) && !open(x, y, z) && dug[index(x, y, z)] != pilot) {
                        return true;
                    }
                }
            }
        }
        return false;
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
        List<Integer> stands = stands(cell);
        for (int ore : reach(cell, true)) {
            if (loot[ore]) {
                loot[ore] = false;
                count(ore, -1);
                taken.add(ore);
                int type = cells[ore] - ORE;
                tally.ores[type]++;
                boreTo(ore, stands, tally.taking);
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
        return !outside(x, y, z) && (cells[index(x, y, z)] == OPEN || cells[index(x, y, z)] == WATER);
    }

    private boolean outside(int x, int y, int z) {
        return x < 0 || y < 0 || z < 0 || x >= side || y >= height || z >= side;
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
