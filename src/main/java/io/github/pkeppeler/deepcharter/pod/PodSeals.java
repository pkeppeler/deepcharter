package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.outpost.DepthRatings;
import io.github.pkeppeler.deepcharter.outpost.RatingAxis;
import io.github.pkeppeler.deepcharter.outpost.RatingTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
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

    /**
     * The mark of the chat line that warns, the first time a rider's pod reaches the floor zone of the layer over the
     * flooded one, that this cab will leak under the water below and which hull seals it (#2162).
     */
    public static final Identifier FLOODED_BELOW_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/flooded_below");

    /** The flooded layer, the Drowned Deep: its caverns are water (#2162), so the layer over it warns of it. */
    public static final int FLOODED_LAYER = 4;

    /** Ticks between two looks at where a pod is, for the warning. */
    private static final int WARN_TICKS = 20;

    /** The game time each pod's cab last leaked on a submerged rider. Server only. */
    private static final Map<PodEntity, Long> LEAKED_AT = new WeakHashMap<>();
    /** The game time each rider's air line was last red, by player, until they leave. Server only. */
    private static final Map<UUID, Long> AIR_RED_AT = new HashMap<>();

    private PodSeals() {}

    /** Why the cab leaks, if it does. */
    public enum Leak {
        SEALED,
        /** The depth asks more pressure than the hull's seals hold: a better hull, or a shallower dive, fixes it. */
        DEPTH,
        /** The hull would hold here, but limpets have cracked its seals (#921): getting them off fixes it. */
        LIMPETS,
        /** The hull is under its leak share: leaving the water, then a repair, fixes it. */
        HULL
    }

    public static void init() {
        PodEvents.AFTER_TICK.register(PodSeals::afterTick);
        ServerPlayConnectionEvents.DISCONNECT.register(
                (handler, server) -> AIR_RED_AT.remove(handler.getPlayer().getUUID()));
        // The stamps are game times of one server's world: the next one in this JVM starts over.
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> AIR_RED_AT.clear());
    }

    /** The pressure the pod's seals hold: its hull tier's, less a level for each seal a limpet has cracked (#921). */
    public static int seal(PodEntity pod) {
        return Math.max(0, tierSeal(pod) - PodLimpets.of(pod).cracked());
    }

    /** The pressure the hull tier's seals hold when none is cracked. */
    static int tierSeal(PodEntity pod) {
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
        if (pressure > tierSeal(pod)) {
            return Leak.DEPTH;
        }
        if (pressure > seal(pod)) {
            return Leak.LIMPETS;
        }
        return pod.hull() < pod.maxHull() * PodWaterTuning.DEFAULT.leakHullShare() ? Leak.HULL : Leak.SEALED;
    }

    /** The lowest hull tier sealing {@code pressure} the chassis works in full; empty when none, so too deep. */
    public static OptionalInt fittableTierSealing(PodEntity pod, int pressure) {
        int tier = PodWaterTuning.DEFAULT.tierSealing(pressure);
        Chassis chassis = pod.chassis();
        return chassis.takes(ComponentTrack.HULL) && tier <= chassis.cap(ComponentTrack.HULL)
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

    /** The seconds of air {@code rider} has left at a leaking cab's rate, rounded up, as the HUD's air line counts. */
    public static int airSecondsLeft(LivingEntity rider) {
        return (int) Math.ceil(rider.getAirSupply() / PodWaterTuning.DEFAULT.leakAirShare() / 20.0);
    }

    /** Whether so little air is left that the HUD's air line is red. */
    public static boolean airUrgent(LivingEntity rider) {
        return airSecondsLeft(rider) <= PodWaterTuning.DEFAULT.urgentAirSeconds();
    }

    /**
     * Stamps that {@code key}'s cause holds at {@code now}, so call it on every tick it does. True when its cue is due:
     * the first time, and again only after {@link PodWaterTuning#cueQuietSeconds} without it, so a pod that bobs at the
     * surface cues once.
     */
    private static <K> boolean stampAndCheckDue(Map<K, Long> lastHeld, K key, long now) {
        Long before = lastHeld.put(key, now);
        return before == null || now - before > PodWaterTuning.DEFAULT.cueQuietSeconds() * 20L;
    }

    /** Heard in the cab only: each rider's own client plays it at their ears, and no one outside is sent it. */
    private static void playLeak(PodEntity pod) {
        for (Entity passenger : pod.getPassengers()) {
            if (passenger instanceof ServerPlayer player) {
                SoundPackets.playTo(player, DeepSound.POD_CAB_LEAK, SoundSource.UI);
            }
        }
    }

    /** The pod ticks before its riders, whose tick then takes a breath: top up, or give back the unleaked share. */
    private static void afterTick(PodEntity pod) {
        if (pod.tickCount % WARN_TICKS == 0) {
            warnOfTheFloodBelow(pod);
        }
        Leak leak = riderUnderWater(pod) ? leak(pod) : Leak.SEALED;
        boolean leaking = leak != Leak.SEALED;
        long now = pod.level().getGameTime();
        if (leaking && stampAndCheckDue(LEAKED_AT, pod, now)) {
            playLeak(pod);
        }
        for (Entity passenger : pod.getPassengers()) {
            if (!(passenger instanceof LivingEntity rider) || !rider.isUnderWater()) {
                continue;
            }
            if (!leaking) {
                rider.setAirSupply(rider.getMaxAirSupply());
                continue;
            }
            if (rider.getAirSupply() > 0 && givesBack(now)) {
                rider.setAirSupply(Math.min(rider.getMaxAirSupply(), rider.getAirSupply() + 1));
            }
            if (rider instanceof ServerPlayer player) {
                if (airUrgent(player) && stampAndCheckDue(AIR_RED_AT, player.getUUID(), now)) {
                    SoundPackets.playTo(player, DeepSound.POD_AIR_LOW, SoundSource.UI);
                }
                explainFirstLeak(player, leak);
            }
        }
    }

    /**
     * Tells each rider, once ever, in the floor zone of the layer over the flooded one, that the water below leaks this
     * cab and which hull tier seals it, before they meet it. Said only when it would leak there; unreadable marks say
     * nothing.
     */
    private static void warnOfTheFloodBelow(PodEntity pod) {
        Optional<LayerChain.Band> band = LayerChain.layerAt(pod.level(), pod.getBlockY());
        if (band.isEmpty()
                || band.get().layer() != FLOODED_LAYER - 1
                || pod.getBlockY() < band.get().minY()
                || pod.getBlockY() > band.get().maxY()
                || Zones.index(band.get(), pod.getBlockY())
                        != Zones.count(band.get().layer()) - 1) {
            return;
        }
        int pressure = DepthRatings.forLayer(FLOODED_LAYER)
                .map(row -> row.of(RatingAxis.PRESSURE))
                .orElse(RatingTuning.DEFAULT.maxLevel());
        if (pressure <= tierSeal(pod)) {
            return;
        }
        OptionalInt tier = fittableTierSealing(pod, pressure);
        for (Entity passenger : pod.getPassengers()) {
            if (!(passenger instanceof ServerPlayer player)
                    || !ReadMarks.isReadable(player)
                    || ReadMarks.isRead(player, FLOODED_BELOW_MARK)) {
                continue;
            }
            ReadMarks.mark(player, FLOODED_BELOW_MARK);
            player.sendSystemMessage(
                    tier.isPresent()
                            ? Component.translatable("deepcharter.pod.flooded_below", tier.getAsInt())
                            : Component.translatable("deepcharter.pod.flooded_below_too_deep"));
        }
    }

    /** Whether the cab gives back this tick's breath: a {@code 1 - leakAirShare} share of ticks, spread evenly. */
    private static boolean givesBack(long gameTime) {
        double kept = 1.0 - PodWaterTuning.DEFAULT.leakAirShare();
        return Math.floor((gameTime + 1) * kept) > Math.floor(gameTime * kept);
    }

    /** The first leak of each cause gets one chat line, with its own mark so neither hides the other. */
    private static void explainFirstLeak(ServerPlayer player, Leak leak) {
        // A limpet's leak was explained as the limpet settled.
        if (leak == Leak.LIMPETS) {
            return;
        }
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
