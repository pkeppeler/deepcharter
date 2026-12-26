package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.netty.buffer.ByteBuf;
import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.Level;

/**
 * The crust warning and the breach brace (#378). The crust at the foot of a layer takes {@link PodStats#crustHullDamage} from the hull for each
 * row the drill bores, and a pod that came down hurt by gas and lava often has less hull than the crust costs. The warning is for every pod: when the
 * hull that is left would not outlast the crust rows still to be bored, the pilot is told while there is still time to act. The brace is a part that
 * acts: near the crust, while the pod rests, it burns an ore to patch the hull until it outlasts the crust. It never burns an ore that costs more a hull
 * than Hull Nanobots do ({@link #oreValueCap}), so the part is a discount on the nanobots and never a dearer way to the same hull.
 *
 * <p>The warning also prices the landing of a free fall into open space under the crust ({@link VoidBelow}, #1387);
 * the brace patches for the crust alone.
 */
public final class PodBrace {
    /**
     * A hull the crust would end.
     *
     * @param slabsAway  slabs between the pod's feet and the top of the crust, 0 once the pod is in it
     * @param crustSlabs crust rows left to bore
     * @param cost       hull the crust rows left would take from this pod
     * @param hull       hull the pod has
     * @param drop       hull the landing of a free fall into the open space under the crust takes, 0 over solid rock
     */
    public record Warning(int slabsAway, int crustSlabs, float cost, float hull, float drop) {}

    /** What the brace is doing now. */
    public enum Patching {
        /** No brace, or a hull that needs no patch. */
        IDLE,
        /** A patch is wanted and the pod is not at rest: the pilot gives input, or the pod is in the air, or has been within the rest time. */
        WAITS_FOR_REST,
        /** A patch is wanted and the bay is empty: there is nothing to burn. */
        NO_ORE,
        /** A patch is wanted and every ore in the bay costs more a hull than Hull Nanobots do. */
        NO_CHEAP_ORE,
        /** The brace is burning ore into hull. */
        WORKING
    }

    /** What the bay has for the brace to burn. */
    public enum BraceOre {
        /** No ore, or a hold that cannot be read. */
        NONE,
        /** Ore, and all of it costs more a hull than Hull Nanobots do. */
        DEAR,
        /** An ore the brace may burn. */
        CHEAP;

        private static final StreamCodec<ByteBuf, BraceOre> STREAM =
                ByteBufCodecs.VAR_INT.map(id -> values()[id], BraceOre::ordinal);
    }

    private static final int BRACE_ORE_VERSION = 1;

    /**
     * {@link BraceOre} of a braced pod, for the HUD. It is synced and not saved: the hold says it, and the brace works
     * it out again as the pod loads and each tick.
     */
    private static final AttachmentType<Versioned<BraceOre>> BRACE_ORE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_brace_ore"),
            builder -> builder.initializer(() -> Versioned.of(BraceOre.NONE))
                    .syncWith(
                            Versioned.streamCodec(BRACE_ORE_VERSION, BraceOre.STREAM), AttachmentSyncPredicate.all()));

    /** What the HUD reads for a pod: its warning and what its brace does about it. */
    public record Status(Optional<Warning> warning, Patching patching) {}

    /** The ticks of the last time each pod was not at rest, server side. A pod with no entry has not moved since the brace first saw it. */
    private static final Map<PodEntity, Integer> LAST_ACTIVE = new WeakHashMap<>();

    private PodBrace() {}

    public static void init() {
        PodEvents.AFTER_TICK.register(PodBrace::afterTick);
        // A loaded pod is seen before its first tick, so its state is worked out as it loads too.
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof PodEntity pod && tier(pod) > 0) {
                keepBraceOre(pod);
            }
        });
    }

    /** The tier the pod's brace works at: 0 for none, a void part or an unreadable one. */
    public static int tier(PodEntity pod) {
        return PodComponents.effectiveTier(pod, ComponentTrack.BRACE);
    }

    /**
     * The most an ore may be worth for the brace to burn it: what Hull Nanobots charge for the hull of one patch. So a patch never costs more a hull than the
     * nanobots do; the cheapest ore is a deliberate discount.
     */
    public static float oreValueCap() {
        return (float) Consumable.HULL_NANOBOTS.price()
                / RepairTuning.DEFAULT.nanobotHp()
                * PodBraceTuning.DEFAULT.hullPerOre();
    }

    /**
     * The crust rows left and the slabs to them, what they would cost the pod, and what the fall into the open space
     * under them would; empty where there is no crust to bore or the pod is out of reach of it.
     */
    private record Ahead(int slabsAway, int crustSlabs, float cost, float drop) {}

    private static Optional<Ahead> ahead(PodEntity pod) {
        Level level = pod.level();
        int feetY = PodFootprint.of(pod).feetY();
        Optional<Band> band = LayerChain.layerAt(level, feetY);
        if (band.isEmpty() || band.get().layer() >= LayerChain.layerCount(level)) {
            return Optional.empty();
        }
        int thickness = LayerTuning.DEFAULT.crustThickness();
        int aboveFloor = feetY - band.get().minY();
        int crustSlabs = Math.min(thickness, aboveFloor);
        int slabsAway = Math.max(0, aboveFloor - thickness);
        if (crustSlabs < 1 || slabsAway > PodBraceTuning.DEFAULT.warnSlabs()) {
            return Optional.empty();
        }
        PodStats stats = PodStats.of(pod);
        return Optional.of(new Ahead(
                slabsAway,
                crustSlabs,
                crustSlabs * stats.crustHullDamage(),
                VoidBelow.dropCost(stats, VoidBelow.fallAfter(pod, band.get().minY()))));
    }

    /**
     * The warning for this pod now, empty unless it is in a layer with a crust to bore, within {@link PodBraceTuning#warnSlabs} of the crust or in it, with a hull no
     * greater than what the crust rows left and the drop under them would take (a hull of exactly that is gone on
     * landing); and what the brace does about it, for {@code resting} as the caller judges it. Works on both sides,
     * from synced state and the blocks each side has.
     */
    public static Status status(PodEntity pod, boolean resting) {
        Optional<Ahead> crust = ahead(pod);
        Optional<Warning> warning = crust.filter(c -> pod.hull() > 0f && pod.hull() <= c.cost() + c.drop())
                .map(c -> new Warning(c.slabsAway(), c.crustSlabs(), c.cost(), pod.hull(), c.drop()));
        return new Status(warning, patching(pod, crust, resting));
    }

    private static Patching patching(PodEntity pod, Optional<Ahead> crust, boolean resting) {
        if (tier(pod) == 0 || pod.hull() <= 0f || pod.stranded()) {
            return Patching.IDLE;
        }
        if (crust.isEmpty() || pod.hull() >= crust.get().cost() + PodBraceTuning.DEFAULT.reserveHull()) {
            return Patching.IDLE;
        }
        return switch (braceOre(pod)) {
            case NONE -> Patching.NO_ORE;
            case DEAR -> Patching.NO_CHEAP_ORE;
            case CHEAP -> resting ? Patching.WORKING : Patching.WAITS_FOR_REST;
        };
    }

    /** What the bay has for the brace, as the server last found it. Either side. */
    private static BraceOre braceOre(PodEntity pod) {
        return Versioned.readable(pod, BRACE_ORE).orElse(BraceOre.NONE);
    }

    /** Whether the pilot gives no drill, drive or rotor input. A pod with no pilot has none. Server only. */
    private static boolean pilotIdle(PodEntity pod) {
        if (!(pod.getControllingPassenger() instanceof ServerPlayer pilot)) {
            return true;
        }
        return idle(pilot.getLastClientInput());
    }

    /** Whether {@code input} asks the pod for nothing: no sprint (the drill), no direction (the drive) and no jump (the rotor). */
    public static boolean idle(Input input) {
        return !(input.forward()
                || input.backward()
                || input.left()
                || input.right()
                || input.jump()
                || input.sprint());
    }

    /** What the hold has for the brace now. Server only: a client has no hold. */
    private static BraceOre oreInHold(PodEntity pod) {
        if (!pod.cargo().isReadable() || pod.cargo().entries().isEmpty()) {
            return BraceOre.NONE;
        }
        return cheapest(pod).isPresent() ? BraceOre.CHEAP : BraceOre.DEAR;
    }

    private static Optional<OreType> cheapest(PodEntity pod) {
        return pod.cargo().entries().stream()
                .map(entry -> OreRegistry.typeOf(entry.stack()).orElseThrow())
                .min(Comparator.comparingInt(OreType::value))
                .filter(ore -> ore.value() <= oreValueCap());
    }

    /** Sets what {@link #braceOre} reads from the hold. Server only, and the one place that sets it. */
    private static void keepBraceOre(PodEntity pod) {
        BraceOre found = oreInHold(pod);
        if (braceOre(pod) != found) {
            pod.setAttached(BRACE_ORE, Versioned.of(found));
        }
    }

    private static void afterTick(PodEntity pod) {
        if (tier(pod) == 0) {
            LAST_ACTIVE.remove(pod);
            return;
        }
        PodBraceTuning tuning = PodBraceTuning.DEFAULT;
        keepBraceOre(pod);
        if (!pod.onGround() || !pilotIdle(pod)) {
            LAST_ACTIVE.put(pod, pod.tickCount);
            return;
        }
        boolean rested = pod.tickCount - LAST_ACTIVE.getOrDefault(pod, Integer.MIN_VALUE / 2) >= tuning.restTicks();
        if (!rested
                || pod.tickCount % tuning.patchTicks() != 0
                || !PodEvents.isPowered(pod)
                || status(pod, true).patching() != Patching.WORKING) {
            return;
        }
        Optional<OreType> ore = cheapest(pod);
        if (ore.isEmpty() || pod.cargo().take(pod, HoldReason.BRACE, ore.get(), 1) == 0) {
            return;
        }
        pod.setHull(Math.min(pod.maxHull(), pod.hull() + tuning.hullPerOre()));
        pod.level()
                .playSound(
                        null,
                        pod.getX(),
                        pod.getY(),
                        pod.getZ(),
                        DeepSound.REPAIR_NANOBOTS.event(),
                        SoundSource.NEUTRAL);
    }
}
