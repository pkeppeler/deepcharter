package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Where a rider sits so that its eyes are never in rock (#1956). A seat is its chassis model's seat bone, and it turns
 * with the pod while the pod's box, square like every entity's, does not, so a seat off the middle can put its rider's
 * eyes past the box. Vanilla suffocates a rider whose eyes are in a block, testing a box 0.8 of the rider's width round
 * them; the tug's pilot sits 0.375 behind the middle of a box 0.95 wide, so that box reached 0.615 out, 0.14 past the
 * tug's. Backed or turned against a shaft wall, the tug stood clear of it and its pilot suffocated, the view all rock.
 *
 * <p>So a rider's eyes slide from over the pod's middle, which the pod's own box keeps clear, toward its seat, and stop
 * at the first block that would suffocate them. In the open they reach the seat, and the rider sits on the seat bone
 * itself. Against a wall they rest at its face, so as a pod backs in its rider's view stops at the wall while the tub
 * slides on under it, and as the pod pulls away the rider glides back to its seat: no step either way. A pod's box is
 * taller than its riders' eyes, so only the two level axes give way.
 */
final class PodHeadroom {
    /** The share of a rider's width that vanilla's suffocation test spans round its eyes ({@code Entity.isInWall}). */
    private static final float EYE_SHARE = 0.8f;

    /** How far short of a wall a rider's eyes stop, so they never end touching its face. */
    private static final double CLEARANCE = 1e-3;

    private PodHeadroom() {}

    /** Where {@code pod} seats {@code rider}, from the riding position its seat gives, {@code seat}. */
    static Vec3 ridingPosition(PodEntity pod, Entity rider, Vec3 seat) {
        // A rider's vehicle attachment point lies straight under its eyes (no x or z), so they stand over its seat.
        double eyeY = seat.y - rider.getVehicleAttachmentPoint(pod).y + rider.getEyeHeight();
        double span = rider.getBbWidth() * EYE_SHARE + 2 * CLEARANCE;
        AABB eyes = AABB.ofSize(new Vec3(pod.getX(), eyeY, pod.getZ()), span, 1.0E-6, span);
        double dx = seat.x - pod.getX();
        double dz = seat.z - pod.getZ();
        List<VoxelShape> rock = rock(pod.level(), eyes.expandTowards(dx, 0, dz));
        if (rock.isEmpty()) {
            return seat;
        }
        dx = Shapes.collide(Direction.Axis.X, eyes, rock, dx);
        dz = Shapes.collide(Direction.Axis.Z, eyes.move(dx, 0, 0), rock, dz);
        return new Vec3(pod.getX() + dx, seat.y, pod.getZ() + dz);
    }

    /**
     * The shapes in {@code box} that vanilla's suffocation test counts: a suffocating block's collision shape. A block
     * in a chunk that is not loaded counts as air, so seating a rider never loads one.
     */
    private static List<VoxelShape> rock(Level level, AABB box) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        return BlockPos.betweenClosedStream(box)
                .<VoxelShape>mapMulti((pos, out) -> {
                    BlockState state = blocks.getBlockState(pos);
                    if (!state.isAir() && state.isSuffocating(blocks, pos)) {
                        VoxelShape shape = state.getCollisionShape(blocks, pos);
                        if (!shape.isEmpty()) {
                            out.accept(shape.move(pos));
                        }
                    }
                })
                .toList();
    }
}
