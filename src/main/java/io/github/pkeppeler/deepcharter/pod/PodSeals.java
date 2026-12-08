package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.outpost.DepthRatings;
import io.github.pkeppeler.deepcharter.outpost.RatingAxis;
import io.github.pkeppeler.deepcharter.outpost.RatingTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Map;
import java.util.OptionalInt;
import java.util.WeakHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/**
 * The cab's seals (#2163): while they hold, a rider whose head is under water keeps a full breath. They leak where the
 * depth's pressure ({@link DepthRatings}) is above what the hull's tier seals ({@link PodWaterTuning#seal}), or where
 * the hull is under {@link PodWaterTuning#leakHullShare} of its most; then a submerged rider's air runs down at {@link
 * PodWaterTuning#leakAirShare} of open water's rate, and vanilla drowning follows once it is spent. Seals are passive:
 * a pod with no power seals as well as one with it. The rule reads only the pod, its hull, its parts, its height and
 * its riders, which the client has too, so the HUD works it out itself.
 */
public final class PodSeals {
    /** The mark of the chat line that says, the first time a rider's cab leaks for the depth, why and what fixes it. */
    public static final Identifier FIRST_DEPTH_LEAK_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_cab_leak_depth");
    /** The mark of the chat line that says, the first time a rider's cab leaks for its hull, why and what fixes it. */
    public static final Identifier FIRST_HULL_LEAK_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_cab_leak_hull");

    /**
     * The pods whose cab leaked on a submerged rider last tick, so the hiss plays once as a leak starts. Server only.
     */
    private static final Map<PodEntity, Boolean> LEAKING = new WeakHashMap<>();

    private PodSeals() {}

    /** Why the cab leaks, if it does. */
    public enum Leak {
        SEALED,
        /** The depth asks more pressure than the hull's seals hold: a better hull, or a shallower dive, fixes it. */
        DEPTH,
        /** The hull is under its leak share: leaving the water, then a repair, fixes it. */
        HULL
    }

    public static void init() {
        PodEvents.AFTER_TICK.register(PodSeals::afterTick);
    }

    /** The pressure the pod's seals hold: its hull tier's. */
    public static int seal(PodEntity pod) {
        return PodWaterTuning.DEFAULT.seal(PodComponents.effectiveTier(pod, ComponentTrack.HULL));
    }

    /**
     * The pressure the depth at the pod asks: its row's, and the highest a tag can give where the campaign has no row
     * (the unbuilt depth), as the suit reads it.
     */
    public static int pressureAt(PodEntity pod) {
        return DepthRatings.requiredAt(pod.level(), pod.getBlockY())
                .map(row -> row.of(RatingAxis.PRESSURE))
                .orElse(RatingTuning.DEFAULT.maxLevel());
    }

    /** Whether the cab leaks here, and why. The depth comes before the hull: a repair alone does not stop its leak. */
    public static Leak leak(PodEntity pod) {
        return leakAt(pod, pressureAt(pod));
    }

    /** Whether the cab would leak where the depth asks {@code pressure}, and why. */
    public static Leak leakAt(PodEntity pod, int pressure) {
        if (pressure > seal(pod)) {
            return Leak.DEPTH;
        }
        return pod.hull() < pod.maxHull() * PodWaterTuning.DEFAULT.leakHullShare() ? Leak.HULL : Leak.SEALED;
    }

    /**
     * The lowest hull tier that seals {@code pressure} and that this pod's chassis can work in full: what the HUD's
     * depth leak line names as the fix. Empty when only a hull past the chassis' cap would seal it, or the chassis
     * takes no hull: then the pod is too deep, whatever it fits.
     */
    public static OptionalInt fittableTierSealing(PodEntity pod, int pressure) {
        int tier = PodWaterTuning.DEFAULT.tierSealing(pressure);
        Chassis chassis = pod.chassis();
        return chassis.takes(ComponentTrack.HULL) && tier <= chassis.tierCap()
                ? OptionalInt.of(tier)
                : OptionalInt.empty();
    }

    /** Whether a rider's head is under water: only then does a leak cost air, so only then does the HUD warn of one. */
    public static boolean riderUnderWater(PodEntity pod) {
        for (Entity passenger : pod.getPassengers()) {
            if (passenger instanceof LivingEntity rider && rider.isUnderWater()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Each submerged rider's air. The pod ticks before its riders, and a rider's own tick takes a breath of air under
     * water after this, so a sealed cab tops the air up to full and a leaking one gives back the share of that breath
     * it does not let in, until the air is spent: then the rider drowns at vanilla's pace. A leak that starts on a
     * submerged rider hisses once at the pod.
     */
    private static void afterTick(PodEntity pod) {
        Leak leak = riderUnderWater(pod) ? leak(pod) : Leak.SEALED;
        boolean leaking = leak != Leak.SEALED;
        if (leaking && !LEAKING.getOrDefault(pod, false)) {
            pod.level()
                    .playSound(
                            null,
                            pod.getX(),
                            pod.getY(),
                            pod.getZ(),
                            DeepSound.POD_SEEP_HISS.event(),
                            SoundSource.NEUTRAL);
        }
        LEAKING.put(pod, leaking);
        for (Entity passenger : pod.getPassengers()) {
            if (!(passenger instanceof LivingEntity rider) || !rider.isUnderWater()) {
                continue;
            }
            if (!leaking) {
                rider.setAirSupply(rider.getMaxAirSupply());
                continue;
            }
            if (rider.getAirSupply() > 0 && givesBack(pod.level().getGameTime())) {
                rider.setAirSupply(Math.min(rider.getMaxAirSupply(), rider.getAirSupply() + 1));
            }
            if (rider instanceof ServerPlayer player) {
                explainFirstLeak(player, leak);
            }
        }
    }

    /**
     * Whether the cab gives back this tick's breath: on a {@code 1 - leakAirShare} share of ticks, spread evenly, so a
     * leak of a half gives back every other tick.
     */
    static boolean givesBack(long gameTime) {
        double kept = 1.0 - PodWaterTuning.DEFAULT.leakAirShare();
        return Math.floor((gameTime + 1) * kept) > Math.floor(gameTime * kept);
    }

    /**
     * The one chat line for each cause, the first time it leaks a rider's cab: one mark for each, so neither hides the
     * other.
     */
    private static void explainFirstLeak(ServerPlayer player, Leak leak) {
        Identifier mark = leak == Leak.DEPTH ? FIRST_DEPTH_LEAK_MARK : FIRST_HULL_LEAK_MARK;
        if (!ReadMarks.isReadable(player) || ReadMarks.isRead(player, mark)) {
            return;
        }
        ReadMarks.mark(player, mark);
        player.sendSystemMessage(
                leak == Leak.DEPTH
                        ? Component.translatable("deepcharter.pod.first_leak_depth")
                        : Component.translatable(
                                "deepcharter.pod.first_leak_hull",
                                Math.round(PodWaterTuning.DEFAULT.leakHullShare() * 100)));
    }
}
