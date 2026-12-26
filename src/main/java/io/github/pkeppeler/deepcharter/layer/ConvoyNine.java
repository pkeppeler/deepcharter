package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.gen.CrateCaveFeature;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.synth.Noise;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

/**
 * Where Convoy Nine lies (#2550, LORE section 4): the drowned procession on layer 4's Drowned Road, HAULER-0009 at its
 * head, one line in each world. The road is where the noise {@code drowned_road} is near 0, so the line is traced along
 * that contour from a place the seed picks, and bends as the road does. The pods behind the head are blocks that
 * {@code ConvoyNineFeature} lays; the Hauler is set by {@code wreck/ConvoyWreck}. The Lymphium node lies in the Basin
 * straight under the head ({@code LymphiumNodeFeature}), so a crew that has found the one can find the other.
 *
 * <p>Every place is worked out from the seed and the noise alone, never from a chunk, so a worldgen thread, the wreck
 * locator and the server agree on it. A pod's cells keep {@link CrateCaveFeature#EDGE} blocks clear of its chunk's
 * sides (ADR 0088).
 */
public final class ConvoyNine {
    /** The layer the convoy and the Lymphium are in. */
    public static final int LAYER = 4;

    /** The zone of {@link #LAYER} the convoy is in: the Drowned Road. */
    public static final int ROAD_ZONE = 1;

    /** The zone of {@link #LAYER} the Lymphium is in: the Basin. */
    public static final int BASIN_ZONE = 3;

    /** Pods in the convoy, the Hauler among them (Note N16: "Twelve pods, forty souls"). */
    public static final int PODS = 12;

    /** The nearest the head lies to the world's origin, in blocks. The colony stands near the origin. */
    static final int MIN_RADIUS = 96;

    /** The furthest. */
    static final int MAX_RADIUS = 192;

    /** The block east and south of the head's middle corner in its chunk: the Hauler's bore is four wide. */
    public static final int MIDDLE = 8;

    /** The least blocks between the middles of two pods. */
    public static final int SPACING = 7;

    /** The least blocks from a pod's middle to its chunk's side: its hull is one cell more each way. */
    private static final int MARGIN = CrateCaveFeature.EDGE + 1;

    /** How far from the middle of the road the line may stray; the road's walls stand at 0.2. */
    private static final double ON_ROAD = 0.12;

    private static final int TRIES = 64;
    private static final int MOST_STEPS = 400;

    /** Sets the convoy's draw apart from every other feature seeded from the world. */
    private static final long SALT = 2550_000L;

    // test-seam: a test makes the road noise of many seeds
    public static final ResourceKey<NormalNoise> ROAD =
            ResourceKey.create(Registries.NOISE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "drowned_road"));

    /** One line for each generator's noise, which is one a level. Weak, so a closed world's goes with it. */
    private static final Map<RandomState, Line> LINES = Collections.synchronizedMap(new WeakHashMap<>());

    private ConvoyNine() {}

    /**
     * One pod of the line.
     *
     * @param x      the column of its middle block; for the head, the block east of its middle corner
     * @param z      likewise, south
     * @param facing the way its nose points: toward the pod before it
     */
    public record Stop(int x, int z, Direction facing) {
        public ChunkPos chunk() {
            return ChunkPos.containing(new BlockPos(x, 0, z));
        }
    }

    /** The whole line, the head first. */
    public record Line(List<Stop> stops) {
        public Line {
            stops = List.copyOf(stops);
        }

        public Stop head() {
            return stops.getFirst();
        }

        /** The pods behind the head whose middle is in {@code chunk}, by their place in the line. */
        public List<Integer> followersIn(ChunkPos chunk) {
            List<Integer> here = new ArrayList<>();
            for (int place = 1; place < stops.size(); place++) {
                if (stops.get(place).chunk().equals(chunk)) {
                    here.add(place);
                }
            }
            return here;
        }
    }

    /** The line of {@code level}'s world. Any thread. */
    public static Line line(ServerLevel level) {
        RandomState random = level.getChunkSource().randomState();
        Line known = LINES.get(random);
        if (known == null) {
            // Two threads may both trace it, to the same line.
            known = trace(level.getSeed(), random.getOrCreateNoise(ROAD));
            LINES.put(random, known);
        }
        return known;
    }

    /** The band of {@link #LAYER} in {@code level}, if it has one. */
    public static Optional<Band> band(ServerLevel level) {
        return LayerStructures.layerBands(level).stream()
                .filter(band -> band.layer() == LAYER)
                .findFirst();
    }

    /** The corner the head stands on, at height {@code y}: the middle of its four columns. */
    public static BlockPos head(ServerLevel level, int y) {
        Stop head = line(level).head();
        return new BlockPos(head.x(), y, head.z());
    }

    /**
     * Traces the line: from a place the seed draws, down the noise to the middle of the road, then along it. A place
     * whose road bends out of reach or back on itself is drawn again; a seed with none gets a straight line west,
     * a pod to a chunk, and the features clear the ground for it.
     */
    // test-seam: a test traces the lines of many seeds, and a world has one
    public static Line trace(long seed, Noise road) {
        WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(seed ^ SALT));
        // Where the straight line goes if no try finds a road: the first place drawn.
        double[] first = {MIN_RADIUS, 0};
        for (int attempt = 0; attempt < TRIES; attempt++) {
            double angle = random.nextDouble() * 2 * Math.PI;
            double radius = MIN_RADIUS + random.nextDouble() * (MAX_RADIUS - MIN_RADIUS);
            boolean turned = random.nextBoolean();
            double[] at = {radius * Math.cos(angle), radius * Math.sin(angle)};
            if (attempt == 0) {
                first = at.clone();
            }
            for (int step = 0; step < 24; step++) {
                toRoad(road, at, 8);
            }
            Optional<Line> line = follow(road, at, turned);
            if (line.isPresent()) {
                return line.get();
            }
        }
        List<Stop> straight = new ArrayList<>();
        int x = middle((int) Math.floor(first[0]));
        int z = middle((int) Math.floor(first[1]));
        straight.add(new Stop(x, z, Direction.EAST));
        for (int place = 1; place < PODS; place++) {
            // One to a chunk, the head's own left to it.
            straight.add(new Stop(x - 16 * place, z, Direction.EAST));
        }
        return new Line(straight);
    }

    /** One step of at most {@code most} blocks toward where the noise is 0. */
    private static void toRoad(Noise road, double[] at, double most) {
        double value = road.get(at[0], 0, at[1]);
        double[] slope = slope(road, at);
        double steep = slope[0] * slope[0] + slope[1] * slope[1];
        if (steep < 1e-9) {
            return;
        }
        double by = Math.clamp(-value / Math.sqrt(steep), -most, most) / Math.sqrt(steep);
        at[0] += slope[0] * by;
        at[1] += slope[1] * by;
    }

    private static double[] slope(Noise road, double[] at) {
        return new double[] {
            (road.get(at[0] + 1, 0, at[1]) - road.get(at[0] - 1, 0, at[1])) / 2,
            (road.get(at[0], 0, at[1] + 1) - road.get(at[0], 0, at[1] - 1)) / 2
        };
    }

    /** The line whose head is at {@code from}, along the road one way or the other; empty when it leaves the road. */
    private static Optional<Line> follow(Noise road, double[] from, boolean turned) {
        double[] at = from.clone();
        double away = Math.hypot(at[0], at[1]);
        if (away < MIN_RADIUS || away > MAX_RADIUS || Math.abs(road.get(at[0], 0, at[1])) > ON_ROAD) {
            return Optional.empty();
        }
        List<int[]> spots = new ArrayList<>();
        spots.add(new int[] {middle((int) Math.floor(at[0])), middle((int) Math.floor(at[1]))});
        for (int step = 0; step < MOST_STEPS && spots.size() < PODS; step++) {
            double[] slope = slope(road, at);
            double steep = Math.hypot(slope[0], slope[1]);
            if (steep < 1e-5) {
                return Optional.empty();
            }
            double way = turned ? 1 : -1;
            at[0] += way * slope[1] / steep;
            at[1] -= way * slope[0] / steep;
            toRoad(road, at, 1);
            if (Math.abs(road.get(at[0], 0, at[1])) > ON_ROAD || Math.hypot(at[0], at[1]) < MIN_RADIUS / 2.0) {
                return Optional.empty();
            }
            int[] spot = {inside((int) Math.floor(at[0])), inside((int) Math.floor(at[1]))};
            double last = distance(spot, spots.getLast());
            if (last >= SPACING) {
                if (spots.stream().anyMatch(other -> distance(spot, other) < SPACING)) {
                    return Optional.empty();
                }
                spots.add(spot);
            }
        }
        if (spots.size() < PODS) {
            return Optional.empty();
        }
        List<Stop> stops = new ArrayList<>();
        for (int place = 0; place < PODS; place++) {
            // Each noses toward the one before it, and the head the way the line was going.
            int[] behind = spots.get(Math.max(place, 1));
            int[] ahead = spots.get(Math.max(place, 1) - 1);
            stops.add(new Stop(
                    spots.get(place)[0], spots.get(place)[1], towards(ahead[0] - behind[0], ahead[1] - behind[1])));
        }
        return Optional.of(new Line(stops));
    }

    private static double distance(int[] one, int[] other) {
        return Math.hypot(one[0] - other[0], one[1] - other[1]);
    }

    private static Direction towards(int dx, int dz) {
        if (Math.abs(dx) >= Math.abs(dz)) {
            return dx >= 0 ? Direction.EAST : Direction.WEST;
        }
        return dz >= 0 ? Direction.SOUTH : Direction.NORTH;
    }

    /** The middle column of the chunk that holds {@code column}, where the head stands. */
    private static int middle(int column) {
        return Math.floorDiv(column, 16) * 16 + MIDDLE;
    }

    /** {@code column} moved in from its chunk's sides so that a pod fits. */
    private static int inside(int column) {
        int low = Math.floorDiv(column, 16) * 16;
        return Math.clamp(column, low + MARGIN, low + 15 - MARGIN);
    }
}
