package io.github.pkeppeler.deepcharter.colony;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.surface.SurfaceTuning;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntBinaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Where the crashed supply lander and the derrick mast lie (#471): in the yard, off to one side of the Haul Road, on
 * the flattest ground there is for them. Only a world whose colony was built with them has one.
 *
 * @param level    the level it lies in
 * @param foot     the ground block under the lander's foot
 * @param mirrored whether it lies north of the road, mirrored, so the side that shows what it is faces the road
 * @param areas    the ground it stands on, as boxes of columns at the ground's height
 */
public record CrashSite(ResourceKey<Level> level, BlockPos foot, boolean mirrored, List<BoundingBox> areas) {
    static final Codec<CrashSite> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Level.RESOURCE_KEY_CODEC.fieldOf("level").forGetter(CrashSite::level),
                    BlockPos.CODEC.fieldOf("foot").forGetter(CrashSite::foot),
                    Codec.BOOL.fieldOf("mirrored").forGetter(CrashSite::mirrored),
                    BoundingBox.CODEC.listOf().fieldOf("areas").forGetter(CrashSite::areas))
            .apply(instance, CrashSite::new));

    /**
     * Places for the lander's foot are looked at this many blocks apart: close enough to find the few that see the road
     * past a pad whose graded land is wide.
     */
    private static final int FOOT_STEP = 3;

    /** The natural ground is read this many blocks apart. */
    private static final int STEP = 6;

    /**
     * A corner of the outline is checked against the yard's ring, and points this far apart between two corners.
     */
    private static final double EDGE_STEP = 4;

    /**
     * How much rise under the wreck a block nearer the road is worth: a flat place far off beats a rough one close by.
     */
    private static final double NEARNESS = 0.15;

    /** How much rise under the wreck it is worth for {@link #STRETCH} blocks of the road to see it, over none. */
    private static final double IN_SIGHT = 24;

    /** In sight for this many blocks of the road is as good as for more: half a minute's walk. */
    private static final double STRETCH = 90;

    /** The road it is looked for from: from this many blocks west of the pad's middle to this many. */
    private static final int LOOK_FROM = 60;

    private static final int LOOK_TO = 240;

    /** A walker looks for it from this far at most: past it the night's haze has it. */
    private static final double LOOK_REACH = 110;

    /** What a walker sees of it first: the lander's windows, this far east of its foot and above it. */
    private static final int WINDOWS_EAST = 7;

    private static final int WINDOWS_UP = 15;

    /** A walker's eyes over the road's ground block. */
    private static final double EYES = 2.6;

    /** The road's levelled ground either side of its middle, from which its banks rise a block a column. */
    private static final int ROAD_HALF = 5;

    /** The furrow is dug no deeper than this under the foot. */
    private static final int DEPTH = 5;

    /** The heaps of a fallen hull's salvage: this far east of its foot, and this far toward the road. */
    private static final List<Integer> HEAPS_EAST = List.of(-3, 0, 3);

    private static final int HEAPS_OUT = 15;

    public CrashSite {
        areas = List.copyOf(areas);
    }

    /** The world's crash site, or empty where there is none to answer for. Call on the server thread. */
    public static Optional<CrashSite> of(MinecraftServer server) {
        return CrashSiteData.readable(server).flatMap(CrashSiteData::site);
    }

    /** Whether the column of {@code pos} is ground the wreck stands on. */
    public boolean covers(BlockPos pos) {
        return areas.stream().anyMatch(area -> area.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()));
    }

    /** The crash site if it lies in {@code level}: its columns run through every other level too. */
    public static Optional<CrashSite> in(ServerLevel level) {
        return of(level.getServer()).filter(site -> site.level().equals(level.dimension()));
    }

    /**
     * Whether {@code pos}, in its level, is in the wreck's own space: over its ground, and not in a cave under it.
     */
    public boolean holds(BlockPos pos) {
        return covers(pos) && pos.getY() >= foot.getY() - DEPTH;
    }

    /**
     * Where the salvage of a falling hull lands: open ground this side of the lander's foot from the road, clear of the
     * furrow and of everything that lies round it.
     */
    public List<BlockPos> heaps() {
        return HEAPS_EAST.stream().map(east -> beside(east, HEAPS_OUT)).toList();
    }

    /** Where one of its lamps lands: behind them, seen from the road, so it lights them and hides none. */
    public BlockPos light() {
        return beside(HEAPS_EAST.get(1), HEAPS_OUT - 1);
    }

    /** Whether {@code pos} is over the ground the lander stands on, and not the mast's. */
    public boolean atTheLander(BlockPos pos) {
        BoundingBox area = areas.getFirst();
        return area.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ());
    }

    private BlockPos beside(int east, int out) {
        return foot.offset(east, 1, mirrored ? out : -out);
    }

    Mirror mirror() {
        return mirrored ? Mirror.LEFT_RIGHT : Mirror.NONE;
    }

    /**
     * The place for {@code plan} by the pad centred at {@code centre}: the whole of it in the yard's ring, west of
     * the town, on ground whose levelling changes no column of the pad's graded margin, and more than half the pad's
     * width from the pad's middle row, so it never stands between a walker on the road and the town. Of all such
     * places it takes a trade of the flattest ground, the most of the road that has it in sight, and the nearest to
     * the road. Empty when there is none, which a pad far from the world's origin, where the ring is, can bring
     * about.
     *
     * @param level  the level the pad is in
     * @param graded the pad and the land graded round it
     * @param road   the Z of the road's middle
     * @param ground the height of the ground at a column: as graded in {@code graded}, natural past it
     */
    public static Optional<CrashSite> choose(
            CrashSitePlan plan,
            ResourceKey<Level> level,
            BlockPos centre,
            BoundingBox graded,
            int road,
            IntBinaryOperator ground) {
        Map<Long, Integer> heights = new HashMap<>();
        IntBinaryOperator read =
                (x, z) -> heights.computeIfAbsent(BlockPos.asLong(x, 0, z), key -> ground.applyAsInt(x, z));
        double best = Double.MAX_VALUE;
        Optional<CrashSite> chosen = Optional.empty();
        int reach = SurfaceTuning.DEFAULT.yardOuter();
        for (int side : new int[] {1, -1}) {
            List<double[]> edge = edge(plan.outline(), side);
            for (int dx = -reach / FOOT_STEP * FOOT_STEP; dx <= 0; dx += FOOT_STEP) {
                for (int dz = 0; dz <= reach; dz += FOOT_STEP) {
                    BlockPos foot = centre.offset(dx, 0, dz * side);
                    List<BoundingBox> areas = at(plan, level, foot, side).areas();
                    if (!fits(edge, foot, centre) || areas.stream().anyMatch(area -> onto(graded, area))) {
                        continue;
                    }
                    int[] under = under(areas, read);
                    BlockPos standing = foot.atY(under[under.length / 2]);
                    double cost = under[under.length - 1] - under[0] + NEARNESS * dz;
                    // What it is in sight of only adds to the cost, and takes the longest to read.
                    if (cost >= best) {
                        continue;
                    }
                    cost += IN_SIGHT * (1 - inSight(standing, centre, road, read));
                    if (cost < best && leaves(graded, areas, standing.getY(), read)) {
                        best = cost;
                        chosen = Optional.of(at(plan, level, standing, side));
                    }
                }
            }
        }
        return chosen;
    }

    /**
     * How much of the road by {@code foot} the lander is in sight of, nothing of the land hiding it: 1 for
     * {@link #STRETCH} blocks of it or more.
     *
     * @param centre the pad's middle, at the road's height
     */
    private static double inSight(BlockPos foot, BlockPos centre, int road, IntBinaryOperator ground) {
        double toX = foot.getX() + WINDOWS_EAST;
        double toY = foot.getY() + WINDOWS_UP;
        double toZ = foot.getZ();
        int seen = 0;
        for (int west = LOOK_FROM; west <= LOOK_TO; west += STEP) {
            double x = centre.getX() - west;
            double far = Math.hypot(toX - x, toZ - road);
            if (far > LOOK_REACH) {
                continue;
            }
            boolean clear = true;
            for (double at = STEP; at < far - STEP && clear; at += STEP) {
                double t = at / far;
                double z = road + t * (toZ - road);
                double bank = centre.getY() + Math.max(0, Math.abs(z - road) - ROAD_HALF);
                double land = ground.applyAsInt(snap(x + t * (toX - x)), snap(z));
                if (Math.abs(z - road) <= ROAD_HALF + ColonyTuning.DEFAULT.haulRoadBank()) {
                    land = Math.min(land, bank);
                }
                double eye = centre.getY() + EYES;
                clear = land + 1 < eye + t * (toY - eye);
            }
            if (clear) {
                seen++;
            }
        }
        return Math.min(1, seen * STEP / STRETCH);
    }

    private static int snap(double at) {
        return (int) Math.round(at / STEP) * STEP;
    }

    /** The site with its foot at {@code foot}, on the side of the road {@code side} says: 1 south, -1 north. */
    // test-seam: CrashedLanderTest lays one out where it builds it
    public static CrashSite at(CrashSitePlan plan, ResourceKey<Level> level, BlockPos foot, int side) {
        return new CrashSite(
                level,
                foot,
                side < 0,
                plan.areas().stream()
                        .map(box -> turned(box, side).moved(foot.getX(), foot.getY(), foot.getZ()))
                        .toList());
    }

    private static boolean fits(List<double[]> edge, BlockPos foot, BlockPos centre) {
        int half = ColonyTuning.DEFAULT.padSize() / 2;
        SurfaceTuning yard = SurfaceTuning.DEFAULT;
        for (double[] point : edge) {
            double x = foot.getX() + point[0];
            double z = foot.getZ() + point[1];
            double fromOrigin = Math.hypot(x, z);
            if (fromOrigin < yard.yardInner()
                    || fromOrigin >= yard.yardOuter()
                    || Math.abs(z - centre.getZ()) <= half) {
                return false;
            }
        }
        return true;
    }

    /** Whether {@code area} takes a column of {@code graded}, whatever the height of either. */
    private static boolean onto(BoundingBox graded, BoundingBox area) {
        return graded.intersects(area.minX(), area.minZ(), area.maxX(), area.maxZ());
    }

    /**
     * Whether levelling {@code areas} to {@code y} leaves every column of {@code graded} as it is: a bank reaches some
     * of them where the site is near, and changes those that stand higher or lower than it slopes.
     */
    private static boolean leaves(BoundingBox graded, List<BoundingBox> areas, int y, IntBinaryOperator ground) {
        int bank = ColonyTuning.DEFAULT.haulRoadBank();
        for (BoundingBox area : areas) {
            for (int x = Math.max(area.minX() - bank, graded.minX());
                    x <= Math.min(area.maxX() + bank, graded.maxX());
                    x++) {
                for (int z = Math.max(area.minZ() - bank, graded.minZ());
                        z <= Math.min(area.maxZ() + bank, graded.maxZ());
                        z++) {
                    if (Math.abs(ground.applyAsInt(x, z) - y) > ColonyBuilder.apart(areas, x, z)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /** The outline's corners and points along its sides, as X and Z from the foot, on the given side of the road. */
    private static List<double[]> edge(List<BlockPos> outline, int side) {
        List<double[]> points = new ArrayList<>();
        for (int i = 0; i < outline.size(); i++) {
            BlockPos from = outline.get(i);
            BlockPos to = outline.get((i + 1) % outline.size());
            int parts = (int) Math.ceil(Math.hypot(to.getX() - from.getX(), to.getZ() - from.getZ()) / EDGE_STEP);
            for (int part = 0; part < parts; part++) {
                double t = part / (double) parts;
                points.add(new double[] {
                    from.getX() + t * (to.getX() - from.getX()), side * (from.getZ() + t * (to.getZ() - from.getZ()))
                });
            }
        }
        return points;
    }

    private static BoundingBox turned(HaulRoadPlan.Box box, int side) {
        BlockPos from = box.from();
        BlockPos to = box.to();
        return BoundingBox.fromCorners(
                new BlockPos(from.getX(), 0, from.getZ() * side), new BlockPos(to.getX(), 0, to.getZ() * side));
    }

    /** The heights of the ground under {@code areas}, lowest first, read on a grid the places looked at share. */
    private static int[] under(List<BoundingBox> areas, IntBinaryOperator ground) {
        return areas.stream()
                .flatMapToInt(area -> Arrays.stream(grid(area.minX(), area.maxX()))
                        .flatMap(x ->
                                Arrays.stream(grid(area.minZ(), area.maxZ())).map(z -> ground.applyAsInt(x, z))))
                .sorted()
                .toArray();
    }

    private static int[] grid(int from, int to) {
        int first = Math.ceilDiv(from, STEP);
        int last = Math.floorDiv(to, STEP);
        int[] cells = new int[last - first + 1];
        Arrays.setAll(cells, i -> (first + i) * STEP);
        return cells;
    }
}
