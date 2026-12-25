package io.github.pkeppeler.deepcharter.client.scanner.xray;

import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * Where the 3D view looks from (#2292): round a place in the mine, at a distance.
 *
 * @param middle the place in the middle of the view, in world blocks
 * @param yaw degrees turned round the upright axis: 0 looks north, 90 east
 * @param pitch degrees it looks down: 0 is level, 90 from straight above
 * @param distance blocks from the eye to the middle
 */
public record XrayCamera(Vec3 middle, float yaw, float pitch, float distance) {
    /** Degrees from the top of the view to its bottom. */
    static final float FIELD = 50;

    /** The pixels a block fills one block from the eye, for each pixel of the view's height. */
    private static final double SCALE = 1 / (2 * Math.tan(Math.toRadians(FIELD / 2)));

    /** Blocks before the eye at which a place is still seen. */
    private static final double CLOSEST = 1;

    /** The distance at which a block in the middle of a view {@code height} pixels high fills {@code pixels}. */
    public static float distance(double height, double pixels) {
        return (float) (height * SCALE / pixels);
    }

    /** How many pixels a block {@code away} blocks from the eye fills in a view {@code height} pixels high. */
    public static double pixelsABlock(double height, double away) {
        return height * SCALE / Math.max(away, 1);
    }

    /** As {@link #pixelsABlock(double, double)}, of a block at {@code place}. */
    public double pixelsABlock(Vec3 place, double height) {
        return pixelsABlock(height, sight().away(place));
    }

    /** The way to the right of the view, one block long. */
    public Vec3 right() {
        return Vec3.directionFromRotation(0, yaw - 90);
    }

    /** The way up the view, one block long. */
    public Vec3 up() {
        return Vec3.directionFromRotation(pitch - 90, yaw + 180);
    }

    private Vec3 ahead() {
        return Vec3.directionFromRotation(pitch, yaw + 180);
    }

    /**
     * Where {@code place} is seen in a view {@code height} pixels high: pixels to the right of its middle and down, or
     * empty for a place behind the eye.
     */
    public Optional<Vec2> seen(Vec3 place, double height) {
        return sight().seen(place, height);
    }

    /** The two ends of what is seen of the line from {@code one} to {@code other}, as {@link #seen} has them. */
    public Optional<List<Vec2>> line(Vec3 one, Vec3 other, double height) {
        return ahead(one, other).map(ends -> {
            Sight sight = sight();
            return List.of(sight.at(ends.getFirst(), height), sight.at(ends.getLast(), height));
        });
    }

    /** The line from {@code one} to {@code other} without what of it lies behind the eye, or empty if all does. */
    public Optional<List<Vec3>> ahead(Vec3 one, Vec3 other) {
        Sight sight = sight();
        double from = sight.away(one);
        double to = sight.away(other);
        if (Math.max(from, to) <= CLOSEST) {
            return Optional.empty();
        }
        // A little before the cut, so that rounding leaves no end behind it.
        double cut = CLOSEST + 1.0e-6;
        return Optional.of(List.of(
                from >= CLOSEST ? one : one.lerp(other, (cut - from) / (to - from)),
                to >= CLOSEST ? other : other.lerp(one, (cut - to) / (from - to))));
    }

    /** The eye and the ways it looks by, for many places at once. */
    public Sight sight() {
        return new Sight(eye(), ahead(), right(), up());
    }

    /** What {@link #sight} answers. */
    public record Sight(Vec3 eye, Vec3 ahead, Vec3 right, Vec3 up) {
        /** How many blocks before the eye {@code place} lies. */
        public double away(Vec3 place) {
            return place.subtract(eye).dot(ahead);
        }

        /** As {@link XrayCamera#seen}. */
        public Optional<Vec2> seen(Vec3 place, double height) {
            return away(place) < CLOSEST ? Optional.empty() : Optional.of(at(place, height));
        }

        private Vec2 at(Vec3 place, double height) {
            Vec3 from = place.subtract(eye);
            double pixels = pixelsABlock(height, away(place));
            return new Vec2((float) (from.dot(right) * pixels), (float) (-from.dot(up) * pixels));
        }
    }

    /** The way from the eye through the pixel {@code x} to the right of the view's middle and {@code y} down. */
    public Vec3 through(double x, double y, double height) {
        double pixels = height * SCALE;
        return ahead().scale(pixels).add(right().scale(x)).add(up().scale(-y)).normalize();
    }

    /** Turns places given from {@code anchor} into places before the eye. */
    Matrix4f view(BlockPos anchor) {
        return new Matrix4f()
                .translation(0, 0, -distance)
                .rotateX((float) Math.toRadians(pitch))
                .rotateY((float) Math.toRadians(yaw))
                .translate((float) (anchor.getX() - middle.x), (float) (anchor.getY() - middle.y), (float)
                        (anchor.getZ() - middle.z));
    }

    /** The place of the eye, in world blocks. */
    public Vec3 eye() {
        return middle.subtract(ahead().scale(distance));
    }
}
