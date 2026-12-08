package io.github.pkeppeler.deepcharter.test.support;

import net.minecraft.world.phys.Vec3;

/**
 * The yaw and pitch, in degrees, of a look along a direction, as {@code teleportTo}, {@code setYRot} and {@code setXRot}
 * take them: yaw 0 faces south (+Z), and a positive pitch looks down.
 */
public record Aim(float yaw, float pitch) {
    /** The look along {@code direction}. */
    public static Aim along(Vec3 direction) {
        return new Aim(
                (float) Math.toDegrees(Math.atan2(-direction.x, direction.z)),
                (float) Math.toDegrees(Math.atan2(-direction.y, Math.hypot(direction.x, direction.z))));
    }

    /** The look of an eye at {@code eye} at {@code target}. */
    public static Aim from(Vec3 eye, Vec3 target) {
        return along(target.subtract(eye));
    }
}
