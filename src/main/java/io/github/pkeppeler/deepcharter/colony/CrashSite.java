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
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Where the crashed supply lander and the derrick mast lie (#471): in the yard, off to one side of the Haul Road, on
 * the flattest ground there is for them. Only a world whose colony was built with them has one.
 *
 * @param foot     the ground block under the lander's foot
 * @param mirrored whether it lies north of the road, mirrored, so the side that shows what it is faces the road
 * @param areas    the ground it stands on, as boxes of columns at the ground's height
 */
public record CrashSite(BlockPos foot, boolean mirrored, List<BoundingBox> areas) {
    static final Codec<CrashSite> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    BlockPos.CODEC.fieldOf("foot").forGetter(CrashSite::foot),
                    Codec.BOOL.fieldOf("mirrored").forGetter(CrashSite::mirrored),
                    BoundingBox.CODEC.listOf().fieldOf("areas").forGetter(CrashSite::areas))
            .apply(instance, CrashSite::new));

    /** Feet are looked for this many blocks apart, and the ground under each read this many blocks apart. */
    private static final int STEP = 6;

    /** A corner of the outline is checked against the yard's ring, and points this far apart between two corners. */
    private static final double EDGE_STEP = 4;

    /** How much rise under the wreck a block nearer the road is worth: a flat place far off beats a rough one close by. */
    private static final double NEARNESS = 0.05;

    public CrashSite {
        areas = List.copyOf(areas);
    }

    /** The world's crash site, or empty where there is none to answer for. Call on the server thread. */
    public static Optional<CrashSite> of(MinecraftServer server) {
        return CrashSiteData.readable(server).flatMap(CrashSiteData::site);
    }

    /** Whether the column of {@code pos} is ground the wreck stands on. */
    public boolean covers(BlockPos pos) {
        return areas.stream()
                .anyMatch(area -> pos.getX() >= area.minX()
                        && pos.getX() <= area.maxX()
                        && pos.getZ() >= area.minZ()
                        && pos.getZ() <= area.maxZ());
    }

    Mirror mirror() {
        return mirrored ? Mirror.LEFT_RIGHT : Mirror.NONE;
    }

    /**
     * The place for {@code plan} by the pad centred at {@code centre}: the whole of it in the yard's ring, west of the
     * town, past the pad's graded margin, and no nearer the road's line than the pad's own half width, so it never
     * stands between a walker on the road and the town. Of all such places, the one whose ground rises and falls least,
     * and the nearer to the road of two alike. Empty when there is none, which a pad far from the world's origin, where
     * the ring is, can bring about.
     *
     * @param graded the pad and the land graded round it
     * @param ground the height of the natural ground at a column
     */
    public static Optional<CrashSite> choose(
            CrashSitePlan plan, BlockPos centre, BoundingBox graded, IntBinaryOperator ground) {
        Map<Long, Integer> heights = new HashMap<>();
        IntBinaryOperator read =
                (x, z) -> heights.computeIfAbsent(BlockPos.asLong(x, 0, z), key -> ground.applyAsInt(x, z));
        double best = Double.MAX_VALUE;
        Optional<CrashSite> chosen = Optional.empty();
        int reach = SurfaceTuning.DEFAULT.yardOuter();
        for (int side : new int[] {1, -1}) {
            List<double[]> edge = edge(plan.outline(), side);
            for (int dx = -reach / STEP * STEP; dx <= 0; dx += STEP) {
                for (int dz = 0; dz <= reach; dz += STEP) {
                    BlockPos foot = centre.offset(dx, 0, dz * side);
                    if (!fits(edge, foot, centre, graded)) {
                        continue;
                    }
                    List<BoundingBox> areas = plan.areas().stream()
                            .map(box -> turned(box, side).moved(foot.getX(), 0, foot.getZ()))
                            .toList();
                    int[] under = under(areas, read);
                    double cost = under[under.length - 1] - under[0] + NEARNESS * dz;
                    if (cost < best) {
                        best = cost;
                        int y = under[under.length / 2];
                        chosen = Optional.of(new CrashSite(
                                foot.atY(y),
                                side < 0,
                                areas.stream()
                                        .map(area -> new BoundingBox(
                                                area.minX(), y, area.minZ(), area.maxX(), y, area.maxZ()))
                                        .toList()));
                    }
                }
            }
        }
        return chosen;
    }

    private static boolean fits(List<double[]> edge, BlockPos foot, BlockPos centre, BoundingBox graded) {
        int half = ColonyTuning.DEFAULT.padSize() / 2;
        SurfaceTuning yard = SurfaceTuning.DEFAULT;
        for (double[] point : edge) {
            double x = foot.getX() + point[0];
            double z = foot.getZ() + point[1];
            double fromOrigin = Math.hypot(x, z);

            if (fromOrigin < yard.yardInner()
                    || fromOrigin >= yard.yardOuter()
                    || Math.abs(z - centre.getZ()) <= half
                    || (x >= graded.minX() && z >= graded.minZ() && z <= graded.maxZ())) {
                return false;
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
