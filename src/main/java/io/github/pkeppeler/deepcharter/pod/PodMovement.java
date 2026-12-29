package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnits;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec3;

/**
 * Server-authoritative pod movement: treads on the ground, a rotor to climb. The server reads the pilot's vanilla
 * input, so there is no packet of our own; clients only see the pod move. W, S, A and D steer it with tank controls
 * ({@link PodSteering}).
 */
public final class PodMovement {
    private PodMovement() {}

    /**
     * A pod's move under its own drive and weight: the velocity it set out with, before blocks cut it short, and where
     * the move ran from and to, on the level's game tick {@code gameTime}; {@code spanning} when its treads held it
     * over a hole of its own size ({@link PodSpan}). A placement ({@code setPos}) is not one.
     */
    record OwnMove(Vec3 velocity, Vec3 from, Vec3 to, long gameTime, boolean spanning) {}

    public static void init() {}

    /**
     * The held rotor's upward acceleration with {@code lift} of the engine's power left: it scales with the lift, full
     * thrust at a lift equal to the engine's power. The one rule for the rotor's push: {@link PodLoad}'s climb and
     * brake limits are worked out from it.
     */
    public static double thrust(PodStats stats, float lift) {
        return stats.enginePower() > 0f ? stats.thrustAcceleration() * lift / stats.enginePower() : 0.0;
    }

    /** Called every pod tick, on the server only. */
    public static void tick(PodEntity pod, PodStats stats) {
        if (pod.cargoMass() < 0) {
            throw new IllegalStateException("pod cargo mass must not be negative, got " + pod.cargoMass());
        }
        PodTuning.Movement tuning = PodTuning.DEFAULT.movement();
        // A pod without power (stranded, or a PodEvents listener says so) ignores its pilot, and so does one that a
        // Recovery unit holds: its drill keys, which cut the clamp, are PodDrill's to read.
        ServerPlayer pilot = PodEvents.isPowered(pod)
                        && !RecoveryUnits.holds(pod)
                        && pod.getControllingPassenger() instanceof ServerPlayer player
                ? player
                : null;
        Input input = pilot == null ? Input.EMPTY : pilot.getLastClientInput();

        // Steer first: the throttle drives along the facing it gives. The drill and a bore as wide as the pod
        // hold the grid, so neither takes A and D freely (PodSteering).
        if (pilot == null || pod.drilling()) {
            PodSteering.stopTurning(pod);
            pod.setTurnTarget(null);
        } else if (!PodSteering.boreTurn(pod, input)) {
            PodSteering.steer(pod, input);
        }
        PodSteering.noteTurnKey(pod, input);
        Vec3 facing = Vec3.directionFromRotation(0, pod.getYRot());
        double throttle = pilot == null ? 0 : PodSteering.throttle(input, stats);
        double vx = facing.x * throttle;
        double vz = facing.z * throttle;

        PodLoad load = PodLoad.of(pod, stats);
        float lift = load.lift();
        boolean thrusting = input.jump() && lift > 0f;
        double vy = pod.getDeltaMovement().y;
        if (thrusting) {
            vy += thrust(stats, lift);
        }
        // No gravity drops only the gravity term: thrust, drag and the climb cap still apply.
        vy = Math.min(tuning.fall(vy, pod.gravityPull(tuning.gravity())), stats.maxClimbSpeed());

        // noPhysics makes Entity.move skip block collision; only this hook sets it on a pod.
        pod.noPhysics = PodEvents.ignoresBlockCollision(pod);
        boolean spanning = vy < 0 && PodSpan.holds(pod, input);
        if (spanning) {
            vy = 0;
        }

        pod.setFlying(thrusting);
        // A held rotor that cannot climb still labours, with or without lift left, so the pilot sees it try (#1963).
        pod.setStraining(input.jump() && load.cannotClimb());
        pod.setDeltaMovement(vx, vy, vz);
        Vec3 velocity = pod.getDeltaMovement();
        Vec3 from = pod.position();
        pod.move(MoverType.SELF, velocity);
        pod.setOwnMove(new OwnMove(velocity, from, pod.position(), pod.level().getGameTime(), spanning));
        if (spanning) {
            // A move with no fall in it meets no ground, so Entity.move took the pod for one in the air.
            pod.setOnGround(true);
        }
        PodSpan.cue(pod, pilot, load, from);
        // Entity.move leaves the speed it ran into. Clear it only if it still points into the surface, so a
        // bounce survives.
        double after = pod.getDeltaMovement().y;
        if (pod.verticalCollision && (pod.verticalCollisionBelow ? after < 0 : after > 0)) {
            pod.setDeltaMovement(pod.getDeltaMovement().multiply(1, 0, 1));
        }
    }
}
