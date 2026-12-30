package io.github.pkeppeler.deepcharter.client.creature;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

/**
 * How one Scab (#931) holds on to the rock, for drawing it: its feet to the floor, a wall or the roof, and its front
 * the way it goes. The server walks it from cell to cell and says nothing of this; the client reads it off the blocks
 * round it, once a tick.
 */
final class ScabStance {
    /** Degrees a tick it turns from one hold to the next: a quarter turn in the time it takes to walk half a block. */
    private static final float TURN = 18f;
    /** Blocks a tick: a shorter step has no way of its own. */
    private static final double STILL = 0.02;
    /** Its place is the bottom of its cell; the cell it is in is read from this far up it. */
    private static final double INTO_THE_CELL = 0.25;

    private Direction hold = Direction.DOWN;
    private Vec3 front;
    private final Quaternionf before = new Quaternionf();
    private final Quaternionf now = new Quaternionf();
    private int tick = -2;

    /** One that has just come into view, headed {@code yaw}. */
    ScabStance(float yaw) {
        front = Vec3.directionFromRotation(0, yaw);
    }

    /**
     * Looks round it at {@code at}, where it has come by {@code step}, unless it has looked in tick {@code age}. One
     * that was out of view in the tick before stands as it holds at once.
     */
    void look(BlockGetter blocks, Vec3 at, Vec3 step, int age) {
        if (age == tick) {
            return;
        }
        boolean fresh = age != tick + 1;
        tick = age;
        Direction did = hold;
        hold = hold(blocks, BlockPos.containing(at.x, at.y + INTO_THE_CELL, at.z), did, step, front);
        Vec3 off = hold.getUnitVec3();
        Vec3 along = step.subtract(off.scale(step.dot(off)));
        front = along.length() > STILL ? along.normalize() : swung(front, did, off);
        Quaternionf there = facing(front, hold);
        before.set(fresh ? there : now);
        float angle = 2 * Mth.RAD_TO_DEG * (float) Math.acos(Math.min(1f, Math.abs(before.dot(there))));
        now.set(before);
        if (angle > 0) {
            now.slerp(there, Math.min(1f, TURN / angle));
        }
    }

    /** How its model is turned, a {@code partial} of a tick after the last look. */
    Quaternionfc turn(float partial) {
        return new Quaternionf(before).slerp(now, partial);
    }

    /**
     * What one in {@code cell} holds on to: the floor, then a wall, then the roof. One that climbs is on a wall though
     * there is a floor, and one at a wall stays at that wall while it goes by another. Over a lip it is still on the
     * floor, and where there is none of these it holds as it {@code did}.
     */
    private static Direction hold(BlockGetter blocks, BlockPos cell, Direction did, Vec3 step, Vec3 front) {
        boolean climbs = Math.abs(step.y) > STILL && Math.abs(step.y) > step.horizontalDistance();
        if (!climbs && holds(blocks, cell, Direction.DOWN)) {
            return Direction.DOWN;
        }
        if (did.getAxis().isHorizontal() && holds(blocks, cell, did)) {
            return did;
        }
        Direction wall = did;
        double most = -1;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            // It comes to a wall it goes up head on, and backs down over the lip of one it goes down.
            double onWay = Math.abs(front.dot(side.getUnitVec3()));
            if (onWay > most && holds(blocks, cell, side)) {
                wall = side;
                most = onWay;
            }
        }
        if (most >= 0) {
            return wall;
        }
        if (holds(blocks, cell, Direction.DOWN) || isOverALip(blocks, cell)) {
            return Direction.DOWN;
        }
        return holds(blocks, cell, Direction.UP) ? Direction.UP : did;
    }

    private static boolean holds(BlockGetter blocks, BlockPos cell, Direction side) {
        BlockPos rock = cell.relative(side);
        return blocks.getBlockState(rock).isCollisionShapeFullBlock(blocks, rock);
    }

    private static boolean isOverALip(BlockGetter blocks, BlockPos cell) {
        return Direction.Plane.HORIZONTAL.stream().anyMatch(side -> holds(blocks, cell.below(), side));
    }

    /** Its {@code front} once it has swung over from the hold it had to {@code off}: up a wall from the floor, say. */
    private static Vec3 swung(Vec3 front, Direction did, Vec3 off) {
        double onto = front.dot(off);
        return front.subtract(off.scale(onto)).subtract(did.getUnitVec3().scale(onto));
    }

    /** The turn that points the model's front, -z, along {@code front} and its feet, -y, at {@code hold}. */
    private static Quaternionf facing(Vec3 front, Direction hold) {
        Vector3f ahead = front.toVector3f();
        Vector3f up = hold.getOpposite().getUnitVec3().toVector3f();
        Vector3f right = new Vector3f(ahead).cross(up);
        return new Quaternionf().setFromNormalized(new Matrix3f(right, up, ahead.negate(new Vector3f())));
    }
}
