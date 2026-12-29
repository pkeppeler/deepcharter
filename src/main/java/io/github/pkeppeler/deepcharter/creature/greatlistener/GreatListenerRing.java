package io.github.pkeppeler.deepcharter.creature.greatlistener;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * How far a strike of the Great Listener (#929) reaches, and the ring on the ground that says so: the same for what is
 * hit and for what is drawn, whatever the creature looks like.
 */
public final class GreatListenerRing {
    /** Pieces that a ring is laid in, each flat on the ground under it. */
    private static final int PIECES = 96;
    /** Blocks above and below the place within which the ring follows the ground: farther up or down nobody is hit. */
    private static final double FOLLOWS = 3;
    /** Blocks between a place and the ground under it past which what rang flies, and is struck in the air. */
    private static final double FLIES = 1;
    /** Blocks over the ground at which it is laid, so that it does not flicker into it. */
    private static final double OVER = 0.04;

    private GreatListenerRing() {}

    /** Blocks from the place that rang to the edge of what a strike hits. */
    public static double radius() {
        return GreatListenerTuning.DEFAULT.strike().radius();
    }

    /** Whether a strike at {@code at} hits {@code body}. */
    public static boolean isUnder(Vec3 at, AABB body) {
        double radius = radius();
        return at.distanceToSqr(body.getCenter()) <= radius * radius
                || body.distanceToSqr(at) <= (radius - 1) * (radius - 1);
    }

    /** One piece, by its four corners in the world. */
    public record Piece(Vec3 a, Vec3 b, Vec3 c, Vec3 d) {}

    /**
     * The pieces of a ring round {@code at} from {@code inner} to {@code outer} blocks off: on the ground, up and down
     * its steps, or flat in the air where what rang flies.
     */
    public static List<Piece> laid(BlockGetter level, Vec3 at, double inner, double outer) {
        boolean flies = Double.isNaN(ground(level, at, at.x, at.z, FLIES));
        List<Piece> pieces = new ArrayList<>();
        double middle = (inner + outer) / 2;
        double[] high = new double[PIECES];
        for (int i = 0; i < PIECES; i++) {
            double turn = Mth.TWO_PI * (i + 0.5) / PIECES;
            double ground = flies
                    ? Double.NaN
                    : ground(level, at, at.x + middle * Math.sin(turn), at.z + middle * Math.cos(turn), FOLLOWS);
            high[i] = OVER + (Double.isNaN(ground) ? at.y : ground);
        }
        for (int i = 0; i < PIECES; i++) {
            double from = Mth.TWO_PI * i / PIECES;
            double to = Mth.TWO_PI * (i + 1) / PIECES;
            pieces.add(new Piece(
                    on(at, inner, from, high[i]),
                    on(at, outer, from, high[i]),
                    on(at, outer, to, high[i]),
                    on(at, inner, to, high[i])));
            double next = high[(i + 1) % PIECES];
            if (Math.abs(next - high[i]) > 0.01) {
                // Up or down the side of a step.
                pieces.add(new Piece(
                        on(at, inner, to, high[i]),
                        on(at, outer, to, high[i]),
                        on(at, outer, to, next),
                        on(at, inner, to, next)));
            }
        }
        return pieces;
    }

    private static Vec3 on(Vec3 at, double off, double turn, double y) {
        return new Vec3(at.x + off * Math.sin(turn), y, at.z + off * Math.cos(turn));
    }

    /**
     * The height of the ground at ({@code x}, {@code z}) nearest to that of {@code at}, NaN with none {@code within}.
     */
    private static double ground(BlockGetter level, Vec3 at, double x, double z, double within) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        double found = Double.NaN;
        double off = within + 0.01;
        for (int y = Mth.floor(at.y - within) - 1; y <= Mth.floor(at.y + within); y++) {
            double top = top(level, pos.set(Mth.floor(x), y, Mth.floor(z)));
            if (top > 0 && top(level, pos.move(Direction.UP)) == 0 && Math.abs(y + top - at.y) <= off) {
                found = y + top;
                off = Math.abs(found - at.y);
            }
        }
        return found;
    }

    private static double top(BlockGetter level, BlockPos pos) {
        VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos);
        return shape.isEmpty() ? 0 : shape.max(Direction.Axis.Y);
    }
}
