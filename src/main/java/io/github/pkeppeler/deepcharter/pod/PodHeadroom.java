package io.github.pkeppeler.deepcharter.pod;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;

/**
 * Where a rider sits so that its eyes are never in rock (#1956). A seat is its chassis model's seat bone, and it turns
 * with the pod while the pod's box, square like every entity's, does not, so a seat off the middle can put its rider's
 * eyes past the box. Vanilla suffocates a rider whose eyes are in a block, testing a box 0.8 of the rider's width round
 * them; the tug's pilot sits 0.375 behind the middle of a box 0.95 wide, so that box reached 0.615 out, 0.14 past the
 * tug's. Backed or turned against a shaft wall, the tug stood clear of it and its pilot suffocated, the view all rock.
 *
 * <p>When the seat would put its rider's eyes in a block, the rider sits as near the seat as the pod's own box allows,
 * which the pod's movement keeps clear of blocks. Anywhere else, the open air of every seat check, the rider sits on
 * the seat bone itself. A pod's box is taller than its riders' eyes, so only the two level axes give way.
 */
final class PodHeadroom {
    /** The share of a rider's width that vanilla's suffocation test spans round its eyes ({@code Entity.isInWall}). */
    private static final float EYE_SHARE = 0.8f;

    /** How far inside the pod's box a rider's eyes are kept, so a box flush with a wall leaves them clear of it. */
    private static final double CLEARANCE = 1e-3;

    private PodHeadroom() {}

    /** Where {@code pod} seats {@code rider}, from the riding position its seat gives, {@code seat}. */
    static Vec3 ridingPosition(PodEntity pod, Entity rider, Vec3 seat) {
        double half = rider.getBbWidth() * EYE_SHARE / 2;
        Vec3 eyes = seat.subtract(rider.getVehicleAttachmentPoint(pod)).add(0, rider.getEyeHeight(), 0);
        if (!inRock(pod.level(), eyes, half)) {
            return seat;
        }
        double room = Math.max(0, pod.getBbWidth() / 2 - half - CLEARANCE);
        return new Vec3(
                pod.getX() + Mth.clamp(seat.x - pod.getX(), -room, room),
                seat.y,
                pod.getZ() + Mth.clamp(seat.z - pod.getZ(), -room, room));
    }

    /** Vanilla's suffocation test for eyes at {@code eyes}: a suffocating block whose shape meets the box round it. */
    private static boolean inRock(Level level, Vec3 eyes, double half) {
        AABB box = AABB.ofSize(eyes, half * 2, 1.0E-6, half * 2);
        return BlockPos.betweenClosedStream(box).anyMatch(pos -> {
            BlockState state = level.getBlockState(pos);
            return !state.isAir()
                    && state.isSuffocating(level, pos)
                    && Shapes.joinIsNotEmpty(
                            state.getCollisionShape(level, pos).move(pos), Shapes.create(box), BooleanOp.AND);
        });
    }
}
