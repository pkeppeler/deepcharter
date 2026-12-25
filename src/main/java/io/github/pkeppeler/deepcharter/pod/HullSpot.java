package io.github.pkeppeler.deepcharter.pod;

import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Where on a hull a limpet seals on (#921): the places the cutter, on the pod's nose, cannot reach. One limpet to a
 * spot, so there are never more on a hull than there are spots. The names are saved: never rename one.
 */
public enum HullSpot {
    BACK(0, -1),
    LEFT(1, 0),
    RIGHT(-1, 0);

    private static final double PIXEL = 1 / 16.0;

    /** Blocks to the pod's left, and ahead of its middle, that the spot faces. */
    private final int left;

    private final int ahead;

    HullSpot(int left, int ahead) {
        this.left = left;
        this.ahead = ahead;
    }

    /** The way out of the hull at this spot, of a pod that faces {@code yaw}. */
    public Vec3 outward(float yaw) {
        return turned(left, 0, ahead, yaw);
    }

    /** {@code left}, {@code up} and {@code ahead} of a pod that faces {@code yaw}, as a step in the world. */
    private static Vec3 turned(double left, double up, double ahead, float yaw) {
        double sin = Mth.sin(yaw * Mth.DEG_TO_RAD);
        double cos = Mth.cos(yaw * Mth.DEG_TO_RAD);
        return new Vec3(left * cos - ahead * sin, up, left * sin + ahead * cos);
    }

    /**
     * Where the plate it sits on is, from the pod's feet, for a pod that faces {@code yaw}: read off the models
     * ({@code tools/pod_concepts.py}), whose sides stand inside the pod's square box.
     */
    public Vec3 plate(Chassis chassis, float yaw) {
        double side;
        double sideUp;
        double sideAhead;
        double back;
        double backUp;
        if (chassis.equals(Chassis.BADGER)) {
            side = 27.5;
            sideUp = 25;
            sideAhead = -18;
            back = 32;
            backUp = 18;
        } else if (chassis.equals(Chassis.PROSPECTOR)) {
            side = 18.5;
            sideUp = 25;
            sideAhead = -14;
            back = 22;
            backUp = 31;
        } else if (chassis.equals(Chassis.MOLE)) {
            side = 10.5;
            sideUp = 25;
            sideAhead = -9;
            back = 16;
            backUp = 14;
        } else {
            side = chassis.width() * 8;
            sideUp = chassis.height() * 8;
            sideAhead = 0;
            back = chassis.width() * 8;
            backUp = chassis.height() * 8;
        }
        return this == BACK
                ? turned(0, backUp * PIXEL, -back * PIXEL, yaw)
                : turned(left * side * PIXEL, sideUp * PIXEL, sideAhead * PIXEL, yaw);
    }

    /**
     * Where the limpet at this spot is, for all but the drawing: at the plate's height, just outside {@code pod}'s box,
     * so that a person on foot can reach it past the hull.
     */
    public Vec3 hold(PodEntity pod) {
        Vec3 plate = plate(pod.chassis(), pod.getYRot());
        Vec3 out = outward(pod.getYRot());
        // The box does not turn with the pod: out to its face along the way the spot looks.
        double face = pod.getBbWidth() / 2 / Math.max(Math.abs(out.x), Math.abs(out.z));
        double along = plate.x * out.x + plate.z * out.z;
        return pod.position().add(plate).add(out.scale(Math.max(0, face - along)));
    }

    /** "THE LEFT SIDE", for a panel. */
    public Component place() {
        return Component.translatable("hud.deepcharter.pod.limpet_spot." + name().toLowerCase(Locale.ROOT));
    }
}
