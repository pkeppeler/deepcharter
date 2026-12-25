package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.charter.Charter;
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
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Two pods of one charter that run into each other both lose hull by their closing speed, on the hard landing's curve
 * (#1660, ADR 0174): a crew sharing a bore keeps a traffic rule, down one side and up the other. Pods of different
 * charters never hurt each other (SPEC section 6, no PvP), nor does a pod that is unowned or whose owner is dormant or
 * gone, a wreck, or a tug and the pods it tows. Pods stay passable to each other: the hit is hull, a sound and a line,
 * not a stop. The rules are in mechanics.md, Pod collisions.
 *
 * <p>Every pod that ticks is noted; at the end of its level's tick, once all have moved, each pair near enough to have
 * met is swept along their own moves this tick to where they are now. A pair hits when their boxes start apart and
 * meet during the tick, so a contact costs once, however long the boxes then overlap. A pod set down inside the tick (a
 * hangar slot, a tow drag, a rock escape) after its own move starts the tick where it ends, so it is never charged for
 * where it was set down: only a pod that drives into it meets it.
 */
public final class PodCollisions {
    /**
     * The furthest a pod moves by itself in one tick, with room to spare: a fall at its terminal sink (3.92 blocks a
     * tick, from {@link PodTuning.Movement}'s gravity and drag) plus a block of drive. Pairs further apart than two of
     * these at the end of a tick cannot have met during it.
     */
    private static final double MAX_STEP = terminalSink(PodTuning.DEFAULT.movement()) + 1.0;

    /** How far a pod may sit from where its own move ended before it counts as set down since, in blocks. */
    private static final double PLACED = 1e-6;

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
                // Geometry first and the attachments last: most pairs are far apart, and few that meet are crew.
                if (near(a, b, level)) {
                    closingSpeed(a, b).filter(speed -> canHurt(a, b)).ifPresent(speed -> hit(level, a, b, speed));
                }
            }
        }
    }

    /** Whether the two pods, both still in {@code level}, end the tick near enough to have met during it. */
    private static boolean near(PodEntity a, PodEntity b, ServerLevel level) {
        return a != b
                && a.level() == level
                && b.level() == level
                && !a.isRemoved()
                && !b.isRemoved()
                && a.getBoundingBox().inflate(2 * MAX_STEP).intersects(b.getBoundingBox());
    }

    private static double terminalSink(PodTuning.Movement movement) {
        return movement.gravity() * movement.verticalDrag() / (1 - movement.verticalDrag());
    }

    /** Whether a meeting of the two pods costs hull: both working, one live charter's, not a tug and its tow. */
    private static boolean canHurt(PodEntity a, PodEntity b) {
        return !Wrecks.isWreck(a) && !Wrecks.isWreck(b) && crew(a, b).isPresent() && !towLinked(a, b);
    }

    /**
     * The charter that owns both pods, or empty. A pod that is unowned, or whose owner is dormant or gone, is anyone's
     * ({@link PodComponents#ownerCharter}), so it belongs to no charter and hurts and is hurt by none; components the
     * build cannot read leave the owner unknown, which reads the same.
     */
    private static Optional<Charter> crew(PodEntity a, PodEntity b) {
        Optional<Charter> owner = PodComponents.ownerCharter(a);
        Optional<CharterId> other = PodComponents.ownerCharter(b).map(Charter::id);
        return owner.filter(charter -> other.equals(Optional.of(charter.id())));
    }

    /**
     * A tug and a pod on its cable, or two pods on one tug's cables: the lines drag them into each other on every turn,
     * and that is not a crash. A towed pod cannot tow ({@code TOWER_IS_TOWED}), so the tug is one cable up.
     */
    private static boolean towLinked(PodEntity a, PodEntity b) {
        return (PodTowing.isTowed(a) || PodTowing.isTowed(b)) && tug(a).equals(tug(b));
    }

    /** The pod towing {@code pod}, or the pod itself when nothing tows it. */
    private static UUID tug(PodEntity pod) {
        return PodTowing.towerId(pod).orElse(pod.getUUID());
    }

    /**
     * The speed at which the two pods' boxes met this tick, in blocks per tick, along the face they met on; empty when
     * they did not meet this tick (apart all tick, already overlapping when it began, or one of them put down there).
     */
    private static Optional<Double> closingSpeed(PodEntity a, PodEntity b) {
        Vec3 movedA = moved(a);
        Vec3 movedB = moved(b);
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
        double closing = Math.abs(motion(a).get(face) - motion(b).get(face));
        return Optional.of(Math.max(closing, Math.abs(moved.get(face))));
    }

    /**
     * The pod's own velocity this tick: the one it set out with, before a floor or wall cut the move short, so a pod
     * that drops through another onto the ground in one tick hits it at its full sink speed. Zero for a pod that did
     * not move by itself this tick ({@link #ownMove}).
     */
    private static Vec3 motion(PodEntity pod) {
        return ownMove(pod).map(PodMovement.OwnMove::velocity).orElse(Vec3.ZERO);
    }

    /**
     * How far the pod moved by itself this tick: its own move, from where that move began to where it ended, so a
     * placement inside the tick before the move (a rock escape, a slot) is left out. Zero for a pod that did not move
     * by itself this tick ({@link #ownMove}): it starts the tick where it ends.
     */
    private static Vec3 moved(PodEntity pod) {
        return ownMove(pod).map(move -> move.to().subtract(move.from())).orElse(Vec3.ZERO);
    }

    /**
     * The pod's own move this tick, or empty when it had none: it did not move this tick, a cable places it (a towed
     * pod), or something set it down after its move ({@code setPos} by a tow step, a rock escape or a hangar slot). A
     * pod put down where it is only met there what it overlapped from the start, so it cannot be charged a meeting it
     * did not drive into: sweeping it from {@code end - velocity} would place it where it never was (#2011).
     */
    private static Optional<PodMovement.OwnMove> ownMove(PodEntity pod) {
        PodMovement.OwnMove move = pod.ownMove();
        if (move == null
                || PodTowing.isTowed(pod)
                || move.gameTime() != pod.level().getGameTime()
                || move.to().distanceToSqr(pod.position()) > PLACED * PLACED) {
            return Optional.empty();
        }
        return Optional.of(move);
    }

    private static void hit(ServerLevel level, PodEntity a, PodEntity b, double speed) {
        // Read before the hits: a lethal one ejects the crew, and the owner is the same for both.
        boolean anEmptyPod = !seated(a) || !seated(b);
        Optional<Charter> owner = crew(a, b);
        float lostA = hurt(a, speed);
        float lostB = hurt(b, speed);
        boolean wrecked = Wrecks.isWreck(a) || Wrecks.isWreck(b);
        if (Math.max(Math.round(lostA), Math.round(lostB)) >= 1 && (anEmptyPod || wrecked)) {
            owner.ifPresent(charter -> report(level, a, lostA, b, lostB, speed, charter));
        }
    }

    private static boolean seated(PodEntity pod) {
        return pod.getPassengers().stream().anyMatch(ServerPlayer.class::isInstance);
    }

    /** Hurts the pod by meeting another at {@code speed}, with its cue, and returns the hull it lost. */
    private static float hurt(PodEntity pod, double speed) {
        // The hard landing's curve, by the pod's own stats, so the two hazards read alike.
        PodStats stats = PodStats.of(pod);
        float damage = HardLanding.hullDamage(stats, speed, 1f);
        if (damage > 0f) {
            int metres = perSecond(speed);
            int safe = perSecond(stats.hardLandingSpeed());
            PodCues.hurtHull(
                    pod,
                    HullCause.COLLISION,
                    damage,
                    shown -> Component.translatable("deepcharter.pod.collision", metres, safe, shown),
                    DeepSound.POD_CRASH,
                    PodCues.HitSound.BY_SIZE,
                    ParticleTypes.CRIT,
                    16);
        }
        return damage;
    }

    /**
     * Tells the charter's online members what a collision did when no seated pilot heard it all: an empty pod was hit,
     * or a pod was wrecked, so its owners learn the cause from more than the wreck report.
     */
    private static void report(
            ServerLevel level, PodEntity a, float lostA, PodEntity b, float lostB, double speed, Charter charter) {
        Component message = Component.translatable(
                "deepcharter.pod.collision.report",
                perSecond(speed),
                PodTowing.nameOf(a),
                outcome(a, lostA),
                PodTowing.nameOf(b),
                outcome(b, lostB));
        var players = level.getServer().getPlayerList();
        for (UUID member : charter.roster()) {
            ServerPlayer player = players.getPlayer(member);
            if (player != null) {
                player.sendSystemMessage(message);
            }
        }
    }

    private static Component outcome(PodEntity pod, float lost) {
        return Wrecks.isWreck(pod)
                ? Component.translatable("deepcharter.pod.collision.wrecked")
                : Component.translatable("deepcharter.pod.collision.lost", Math.round(lost));
    }

    /** A speed in blocks a tick as whole blocks (metres) a second, as the SINK gauge shows it. */
    private static int perSecond(double blocksPerTick) {
        return (int) Math.round(blocksPerTick * 20);
    }
}
