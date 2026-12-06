package io.github.pkeppeler.deepcharter.pod;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.vehicle.DismountHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Where a rider stands when it leaves its seat (#1683). Vanilla puts a rider on top of its vehicle's box, which for a
 * pod is the roof. A rider steps out instead on its own seat's side of the pod (the pilot's on the left, the
 * Prospector's navigator's on the right), then the other side, then behind, then ahead, onto safe ground within a
 * block up or down. A pod part way round in a tunnel has each of those slanting into a wall, so last it tries straight
 * out from each face of the pod's box, which does not turn with the pod. Only when none has room, as in a bore, does it
 * climb out on the roof, which in a three-tall tunnel puts its head in the rock and costs in-wall damage (#1973).
 */
final class PodDismount {
    /** How far clear of the pod's box a rider stands, in blocks. */
    private static final double GAP = 0.05;
    /** How far under the feet the floor's block is read: below a full block's top, inside a slab a rider stands on. */
    private static final double FLOOR_PROBE = 0.01;

    /** Straight out from the faces of the pod's box: north, east, south and west. */
    private static final List<Vec3> FACES =
            List.of(new Vec3(0, 0, -1), new Vec3(1, 0, 0), new Vec3(0, 0, 1), new Vec3(-1, 0, 0));

    private PodDismount() {}

    /** The place beside {@code pod} for {@code rider}, who still sits in its seat, or null when no side has room. */
    static @Nullable Vec3 beside(PodEntity pod, LivingEntity rider) {
        Vec3 left = new Vec3(1, 0, 0).yRot(-pod.getYRot() * Mth.DEG_TO_RAD);
        Vec3 back = new Vec3(0, 0, -1).yRot(-pod.getYRot() * Mth.DEG_TO_RAD);
        // A rider on the middle line, as the Mole's pilot, has its door on the left.
        Vec3 own = rider.position().subtract(pod.position()).dot(left) >= 0 ? left : left.reverse();
        double clear = pod.getBbWidth() / 2 + rider.getBbWidth() / 2 + GAP;
        List<Vec3> ways = new ArrayList<>(List.of(own, own.reverse(), back, back.reverse()));
        ways.addAll(FACES);
        for (Vec3 way : ways) {
            // The boxes are square and unturned, so a slanting way goes further before the rider's box clears the
            // pod's.
            Vec3 spot = pod.position().add(way.scale(clear / Math.max(Math.abs(way.x), Math.abs(way.z))));
            for (int up : new int[] {0, 1, -1}) {
                BlockPos pos = BlockPos.containing(spot.x, pod.getY() + up, spot.z);
                double floor = pod.level().getBlockFloorHeight(pos);
                if (!DismountHelper.isBlockFloorValid(floor)) {
                    continue;
                }
                Vec3 feet = new Vec3(spot.x, pos.getY() + floor, spot.z);
                if (hazardous(pod.level(), rider, feet)) {
                    continue;
                }
                for (Pose pose : rider.getDismountPoses()) {
                    if (DismountHelper.canDismountTo(pod.level(), feet, rider, pose)) {
                        rider.setPose(pose);
                        return feet;
                    }
                }
            }
        }
        return null;
    }

    /**
     * Whether standing at {@code feet} would hurt {@code rider}: the block at its feet or the floor under them is one
     * its type takes harm from (lava, fire, magma, cactus and the like, as vanilla's own safe dismount asks), or the
     * feet stand in a fluid. {@link DismountHelper#canDismountTo} checks only for room.
     */
    private static boolean hazardous(Level level, LivingEntity rider, Vec3 feet) {
        BlockPos at = BlockPos.containing(feet);
        BlockPos under = BlockPos.containing(feet.x, feet.y - FLOOR_PROBE, feet.z);
        return !level.getFluidState(at).isEmpty()
                || rider.getType().isBlockDangerous(level.getBlockState(at))
                || rider.getType().isBlockDangerous(level.getBlockState(under));
    }
}
