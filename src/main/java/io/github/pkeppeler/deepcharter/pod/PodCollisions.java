package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Two pods of one charter that run into each other both lose hull by their closing speed, on the hard landing's curve
 * (#1660, ADR 0174): a crew sharing a bore keeps a traffic rule, down one side and up the other. Pods of different
 * charters never hurt each other (SPEC section 6, no PvP), nor does an unowned pod, a wreck, or two pods of one tow
 * train. Pods stay passable to each other: the hit is hull, a sound and a line, not a stop. The rules are in
 * mechanics.md, Pod collisions.
 *
 * <p>Every pod that ticks is noted; at the end of its level's tick, once all have moved, each pair is swept from where
 * the two were when the tick began to where they are now. A pair hits when their boxes start apart and meet during the
 * tick, so a contact costs once, however long the boxes then overlap, and a pod put down overlapping another (a
 * hangar slot, a tow drag) costs nothing.
 */
public final class PodCollisions {
    /**
     * A pod that moved further than this in one tick was put somewhere, not driven: a pod's own top speed is under 4
     * blocks a tick (the free fall's terminal sink), so this is no collision.
     */
    private static final double TELEPORT_BLOCKS = 6.0;

    /** The most cables {@link #trainHead} follows up a train. */
    private static final int MAX_TRAIN = 16;

    /** The pods that ticked in each level this tick, in tick order. Server thread only; cleared at the level's end. */
    private static final Map<ServerLevel, List<PodEntity>> TICKED = new WeakHashMap<>();

    private PodCollisions() {}

    public static void init() {
        PodEvents.AFTER_TICK.register(PodEvents.OBSERVE, PodCollisions::note);
        ServerTickEvents.END_LEVEL_TICK.register(PodCollisions::sweep);
    }

    private static void note(PodEntity pod) {
        if (pod.level() instanceof ServerLevel level) {
            TICKED.computeIfAbsent(level, l -> new ArrayList<>()).add(pod);
        }
    }

    private static void sweep(ServerLevel level) {
        List<PodEntity> pods = TICKED.remove(level);
        if (pods == null || pods.size() < 2) {
            return;
        }
        for (int i = 0; i < pods.size(); i++) {
            for (int j = i + 1; j < pods.size(); j++) {
                PodEntity a = pods.get(i);
                PodEntity b = pods.get(j);
                if (canHurt(a, b, level)) {
                    closingSpeed(a, b).ifPresent(speed -> hit(a, b, speed));
                }
            }
        }
    }

    /** Whether a hit between these two pods costs hull: both working and in {@code level}, one charter's, no cable between. */
    private static boolean canHurt(PodEntity a, PodEntity b, ServerLevel level) {
        return a != b
                && a.level() == level
                && b.level() == level
                && !a.isRemoved()
                && !b.isRemoved()
                && !Wrecks.isWreck(a)
                && !Wrecks.isWreck(b)
                && sameCharter(a, b)
                && !towLinked(a, b);
    }

    /**
     * Whether both pods are registered to the same charter. An unowned pod belongs to no charter, so it hurts and is
     * hurt by none; components the build cannot read leave the owner unknown, which reads as unowned.
     */
    private static boolean sameCharter(PodEntity a, PodEntity b) {
        Optional<CharterId> owner = PodComponents.registration(a).map(PodComponents.Registration::owner);
        return owner.isPresent() && owner.equals(PodComponents.registration(b).map(PodComponents.Registration::owner));
    }

    /** Two pods of one tow train: the line drags each into the next, and a chain bunches up, so that is not a crash. */
    private static boolean towLinked(PodEntity a, PodEntity b) {
        return (PodTowing.isTowed(a) || PodTowing.isTowed(b)) && trainHead(a).equals(trainHead(b));
    }

    /**
     * The UUID of the pod at the front of {@code pod}'s tow train: up the cables while each tower is here, then the
     * id of the first tower that is away. A cable loop (never made) stops after {@link #MAX_TRAIN} links.
     */
    private static UUID trainHead(PodEntity pod) {
        PodEntity at = pod;
        for (int link = 0; link < MAX_TRAIN; link++) {
            Optional<UUID> up = PodTowing.towerId(at);
            if (up.isEmpty()) {
                return at.getUUID();
            }
            Optional<PodEntity> tower = PodTowing.tower(at);
            if (tower.isEmpty()) {
                return up.get();
            }
            at = tower.get();
        }
        return at.getUUID();
    }

    /**
     * The speed at which the two pods' boxes met this tick, in blocks per tick, along the face they met on; empty when
     * they did not meet this tick (apart all tick, already overlapping when it began, or one of them put down there).
     */
    private static Optional<Double> closingSpeed(PodEntity a, PodEntity b) {
        Vec3 movedA = a.position().subtract(a.xo, a.yo, a.zo);
        Vec3 movedB = b.position().subtract(b.xo, b.yo, b.zo);
        if (movedA.length() > TELEPORT_BLOCKS || movedB.length() > TELEPORT_BLOCKS) {
            return Optional.empty();
        }
        // In b's frame: a's middle moves by the difference, against b's box grown by half a's size each way.
        Vec3 moved = movedA.subtract(movedB);
        AABB boxA = a.getBoundingBox();
        AABB target = b.getBoundingBox().inflate(boxA.getXsize() / 2, boxA.getYsize() / 2, boxA.getZsize() / 2);
        Vec3 end = boxA.getCenter();
        Vec3 start = end.subtract(moved);
        double enter = Double.NEGATIVE_INFINITY;
        double exit = Double.POSITIVE_INFINITY;
        Direction.@Nullable Axis face = null;
        for (Direction.Axis axis : Direction.Axis.values()) {
            double from = start.get(axis);
            double by = moved.get(axis);
            double min = target.min(axis);
            double max = target.max(axis);
            if (by == 0) {
                // Faces that only touch do not meet: a pod sliding past another's side grazes it.
                if (from <= min || from >= max) {
                    return Optional.empty();
                }
                continue;
            }
            double t1 = (min - from) / by;
            double t2 = (max - from) / by;
            double axisEnter = Math.min(t1, t2);
            if (axisEnter > enter) {
                enter = axisEnter;
                face = axis;
            }
            exit = Math.min(exit, Math.max(t1, t2));
        }
        // Meeting needs a start outside (enter above 0), a meeting within the tick and a real overlap after it.
        if (face == null || enter <= 0 || enter > 1 || enter >= exit) {
            return Optional.empty();
        }
        double closing =
                Math.abs(motion(a, movedA).get(face) - motion(b, movedB).get(face));
        return Optional.of(Math.max(closing, Math.abs(moved.get(face))));
    }

    /**
     * The velocity the pod moved at this tick: the one it set out with, before a floor or wall cut the move short, so
     * a pod that drops through another onto the ground in one tick hits it at its full sink speed. A towed pod's own
     * velocity is not how it moved, the cable's drag is, so it moves by where it went.
     */
    private static Vec3 motion(PodEntity pod, Vec3 moved) {
        return PodTowing.isTowed(pod) ? moved : pod.moveVelocity();
    }

    private static void hit(PodEntity a, PodEntity b, double speed) {
        hurt(a, speed);
        hurt(b, speed);
    }

    private static void hurt(PodEntity pod, double speed) {
        // The hard landing's curve, by the pod's own stats, so the two hazards read alike.
        float damage = HardLanding.hullDamage(PodStats.of(pod), speed, 1f);
        if (damage > 0f) {
            PodCues.hurtHull(
                    pod,
                    HullCause.COLLISION,
                    damage,
                    "deepcharter.pod.collision",
                    DeepSound.POD_CRASH,
                    ParticleTypes.CRIT,
                    16);
        }
    }
}
