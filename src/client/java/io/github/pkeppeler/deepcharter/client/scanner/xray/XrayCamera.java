package io.github.pkeppeler.deepcharter.client.scanner.xray;

import net.minecraft.core.BlockPos;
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

    /** How many pixels a block {@code away} blocks from the eye fills in a view {@code height} pixels high. */
    double pixelsABlock(int height, double away) {
        return height / (2 * Math.tan(Math.toRadians(FIELD / 2)) * Math.max(away, 1));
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
    Vec3 eye() {
        return middle.subtract(Vec3.directionFromRotation(pitch, yaw + 180).scale(distance));
    }
}
