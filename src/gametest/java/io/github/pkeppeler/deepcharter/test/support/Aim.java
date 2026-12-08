package io.github.pkeppeler.deepcharter.test.support;

import net.minecraft.world.phys.Vec3;

/**
 * The yaw and pitch, in degrees, of a look, as {@code teleportTo}, {@code setYRot} and {@code setXRot} take them:
 * yaw 0 faces south (+Z), and a positive pitch looks down.
 */
public record Aim(float yaw, float pitch) {
    /** The look of an eye at {@code eye} at {@code target}. */
    public static Aim from(Vec3 eye, Vec3 target) {
        Vec3 d = target.subtract(eye);
        return new Aim((float) Math.toDegrees(Math.atan2(-d.x, d.z)), (float)
                Math.toDegrees(Math.atan2(-d.y, Math.hypot(d.x, d.z))));
    }
}
