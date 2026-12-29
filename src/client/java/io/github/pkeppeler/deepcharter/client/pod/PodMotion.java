package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLights;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;

/**
 * One pod's animation, advanced every frame from what the pod does: phases keep running across frames, so a part never jumps when
 * its speed changes. Client thread only. Rates are per tick; 20 ticks are a second.
 */
public final class PodMotion {
    private static final float DRILL_SPIN_DEGREES = 40f;
    private static final float MOUNT_DEGREES = 8f;
    private static final float ROTOR_FLYING_DEGREES = 60f;
    /**
     * The rotor's mean speed while it strains under a load it cannot climb with (#1963), degrees per tick: half its
     * flying speed, so a pilot holding jump sees it try and fail.
     */
    private static final float ROTOR_STRAIN_DEGREES = 30f;
    /**
     * How far a straining rotor's speed surges each side of its mean, degrees per tick: the engine labours rather than
     * hums.
     */
    private static final float ROTOR_STRAIN_SURGE = 12f;
    /** Ticks between two surges of a straining rotor. */
    private static final float ROTOR_STRAIN_PERIOD = 12f;
    /** How fast the rotor's speed changes, degrees per tick, per tick. */
    private static final float ROTOR_SPIN_UP = 3f;
    /** How fast the rotor folds out or in, as a share of the whole fold per tick: half a second. */
    private static final float FOLD_PER_TICK = 0.1f;

    private static final float FAN_DEGREES = 24f;
    private static final float THRUST_PER_TICK = 0.1f;
    private static final float WALK_PER_TICK = 0.2f;
    /**
     * How fast the hull's shake fades in as the drill bites and out as it stops, a share of the whole a tick: a bore
     * stops for the drop after each slab, and a shake cut off mid-swing snaps the hull back (#2257).
     */
    private static final float SHAKE_PER_TICK = 0.1f;
    /** Blocks per tick below which the pod counts as standing still. */
    private static final double STILL = 0.01;
    /** Blocks per tick past which a move is a teleport (a breach crossing, a command), not driving: five times a pod's speed. */
    private static final double TELEPORT_SPEED = 1.0;
    /** The least step a speed is measured over, so two frames in one tick never read as a jump. */
    private static final float MIN_STEP = 0.25f;
    /** A frame after a long pause advances at most this many ticks. */
    private static final float MAX_STEP = 5f;

    private static final float PIXELS_PER_BLOCK = 16f;

    private boolean started;
    private float lastAge;
    private double lastX;
    private double lastZ;
    private float mountPitch;
    private float drillSpin;
    private float rotorSpeed;
    private float rotorSpin;
    private float rotorOut;
    private float fanSpin;
    private float thrust;
    private float travel;
    private float walk;
    private float shake;

    /**
     * Advances to the state's frame and writes the pose into it. {@code mountRestPitch} is the drill mount's idle angle
     * in the model, and {@code drillSpinScale} its share of the full drill spin ({@link
     * GeoModel#drillSpinScale(String)}). The pod is drawn facing its entity yaw at {@code partialTick} between ticks:
     * the server steers it (A and D, the grid), so the model follows.
     */
    public void advance(
            PodEntity pod, PodGeoRenderState state, float mountRestPitch, float drillSpinScale, float partialTick) {
        boolean firstFrame = !started;
        if (firstFrame) {
            started = true;
            lastAge = state.ageInTicks;
            lastX = state.x;
            lastZ = state.z;
            mountPitch = mountRestPitch;
        }
        float step = Mth.clamp(state.ageInTicks - lastAge, 0f, MAX_STEP);
        double dx = state.x - lastX;
        double dz = state.z - lastZ;
        // A frame drawn at an earlier partial tick than one already seen (a second view of the pod in one frame) must
        // not move the clock back,
        // or the next frame would count the same ticks again.
        lastAge = Math.max(lastAge, state.ageInTicks);
        lastX = state.x;
        lastZ = state.z;
        if (Math.sqrt(dx * dx + dz * dz) > TELEPORT_SPEED * Math.max(step, MIN_STEP)) {
            // A jump, not a drive: no turn, no stride.
            dx = 0;
            dz = 0;
        }

        boolean piloted = PodSeats.pilot(pod).isPresent();
        boolean powered = piloted && pod.fuel() > 0f && !pod.stranded();
        boolean drilling = pod.drilling();
        Direction drill = pod.drillDirection();
        boolean moving = step > 0f && Math.sqrt(dx * dx + dz * dz) > STILL * step;

        float heading = Mth.rotLerp(partialTick, pod.yRotO, pod.getYRot());
        float facingX = -Mth.sin(heading * Mth.DEG_TO_RAD);
        float facingZ = Mth.cos(heading * Mth.DEG_TO_RAD);
        travel += (float) (dx * facingX + dz * facingZ) * PIXELS_PER_BLOCK;

        float mountTarget = !drilling ? mountRestPitch : drill == Direction.DOWN ? 90f : 0f;
        mountPitch = Mth.approach(mountPitch, mountTarget, MOUNT_DEGREES * step);
        if (drilling) {
            drillSpin = (drillSpin + DRILL_SPIN_DEGREES * drillSpinScale * step) % 360f;
        }
        // The blades fold out to lift off and stay out while the pod is in the air, and fold in on landing and stay in
        // while the drill bites.
        // A pod first seen takes the pose its state asks for, so one that is already in the air or on the ground is not
        // seen unfolding.
        boolean straining = pod.straining() && !drilling;
        boolean rotorOutTarget = !drilling && (pod.flying() || straining || !pod.onGround());
        rotorOut = firstFrame
                ? (rotorOutTarget ? 1f : 0f)
                : Mth.approach(rotorOut, rotorOutTarget ? 1f : 0f, FOLD_PER_TICK * step);
        rotorSpeed =
                Mth.approach(rotorSpeed, rotorTarget(pod, drilling, straining, state.ageInTicks), ROTOR_SPIN_UP * step);
        // rotorSpeed is 0 while drilling and rotorOut scales it, so the rotor turns only with its blades out and the
        // engine lifting or straining.
        rotorSpin = (rotorSpin + rotorSpeed * rotorOut * step) % 360f;
        if (powered) {
            fanSpin = (fanSpin + FAN_DEGREES * step) % 360f;
        }
        thrust = Mth.approach(thrust, pod.flying() ? 1f : 0f, THRUST_PER_TICK * step);
        walk = Mth.approach(walk, moving ? 1f : 0f, WALK_PER_TICK * step);
        // A pod first seen drilling is already shaking, as one first seen in the air has its rotor out.
        float shakeTarget = drilling ? 1f : 0f;
        shake = firstFrame ? shakeTarget : Mth.approach(shake, shakeTarget, SHAKE_PER_TICK * step);

        state.heading = heading;
        state.mountPitch = mountPitch;
        state.drillSpin = drillSpin;
        state.rotorSpin = rotorSpin;
        state.rotorOut = rotorOut;
        state.fanSpin = fanSpin;
        state.thrust = thrust;
        state.travel = travel;
        state.walk = walk;
        state.shake = shake;
        state.flying = pod.flying();
        state.drilling = drilling;
        state.lit = powered && PodLights.lamps(pod) != PodLights.Lamps.OFF;
    }

    /**
     * The speed the rotor heads for: none while drilling; a surging half speed while it strains under a load it cannot
     * climb with, which wins over flying, since a pod with some lift left still sinks; full speed while it flies.
     */
    private static float rotorTarget(PodEntity pod, boolean drilling, boolean straining, float age) {
        if (drilling) {
            return 0f;
        }
        if (straining) {
            return ROTOR_STRAIN_DEGREES + ROTOR_STRAIN_SURGE * Mth.sin(age / ROTOR_STRAIN_PERIOD * Mth.TWO_PI);
        }
        return pod.flying() ? ROTOR_FLYING_DEGREES : 0f;
    }
}
