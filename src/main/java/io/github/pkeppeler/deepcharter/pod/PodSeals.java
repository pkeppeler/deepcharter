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
 * The cab's seals (#2163): a rider whose head is under water keeps a full breath unless the cab leaks, for the depth's
 * pressure above {@link PodWaterTuning#seal} or a hull under {@link PodWaterTuning#leakHullShare}. Passive: needs no
 * power. Reads only what the client has too, so the HUD asks the same functions.
 */
public final class PodSeals {
    /** The mark of the chat line that says, the first time a rider's cab leaks for the depth, why and what fixes it. */
    public static final Identifier FIRST_DEPTH_LEAK_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_cab_leak_depth");
    /** The mark of the chat line that says, the first time a rider's cab leaks for its hull, why and what fixes it. */
    public static final Identifier FIRST_HULL_LEAK_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_cab_leak_hull");

    /** The pods whose cab leaked on a submerged rider last tick, so the hiss plays once per leak. Server only. */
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

    /** The pressure the depth asks: its row's, or the highest level where no row exists, as the suit reads it. */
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

    /** The lowest hull tier sealing {@code pressure} the chassis works in full; empty when none, so too deep. */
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

    /** The pod ticks before its riders, whose tick then takes a breath: top up, or give back the unleaked share. */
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

    /** Whether the cab gives back this tick's breath: a {@code 1 - leakAirShare} share of ticks, spread evenly. */
    private static boolean givesBack(long gameTime) {
        double kept = 1.0 - PodWaterTuning.DEFAULT.leakAirShare();
        return Math.floor((gameTime + 1) * kept) > Math.floor(gameTime * kept);
    }

    /** The first leak of each cause gets one chat line, with its own mark so neither hides the other. */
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
