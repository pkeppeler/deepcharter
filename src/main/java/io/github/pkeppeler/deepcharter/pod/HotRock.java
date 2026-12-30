package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.TierRefusal;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Scoria, the Magma Belt's rock, is hot (#2717, ADR 0311): each slab of it that a drill bores costs hull, and a
 * radiator cuts that, the fifth tier most of it. It takes the last of a hull, as the breach crust does. The pilot is
 * warned after each slab while the hull has a few left, and while the drill is still in the slab that would take the
 * last of it. Nothing else in the layer heats a pod that stands still or flies.
 */
public final class HotRock {
    /** The layer whose rock it is. */
    public static final int LAYER = CampaignBands.LAYERS.indexOf(CampaignBands.LAYER_6) + 1;

    public static final Identifier FIRST_CUT_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_hot_rock");

    /** Ticks between two warnings while a drill is in a slab that takes the last of the hull. */
    private static final int LAST_SLAB_TICKS = 10;

    /** The tick a pod's pilot was last told on, and the one of its last hot slab. */
    private record Told(int at, int bored) {}

    /** Not saved: a pilot who comes back is told again. */
    private static final Map<PodEntity, Told> TOLD = new WeakHashMap<>();

    private HotRock() {}

    public static boolean is(BlockState state) {
        return state.is(LayerBlocks.SCORIA);
    }

    /** Hull that a slab with {@code state} in it costs {@code pod}. */
    public static float hullPerSlab(PodEntity pod, BlockState state) {
        return is(state)
                ? HotRockTuning.DEFAULT.cost(PodComponents.effectiveTier(pod, ComponentTrack.RADIATOR), pod.maxHull())
                        * PodCrawler.heatShare(pod.chassis())
                : 0f;
    }

    /**
     * Whether {@code pod}'s hull has so few slabs of {@code state} left that each warns its pilot to leave. False for a
     * rock that is not hot.
     */
    static boolean isLow(PodEntity pod, BlockState state) {
        return is(state) && pod.hull() <= HotRockTuning.DEFAULT.lowSlabs() * hullPerSlab(pod, state);
    }

    /**
     * Tick {@code ticks} of a slab under {@code pod}'s drill with {@code state}, a hot rock, in it: a pilot whose hull
     * does not outlast the slab is told while they can still let go.
     */
    static void cutting(PodEntity pod, BlockState state, int ticks) {
        float cost = hullPerSlab(pod, state);
        if (pod.hull() <= cost && ticks % LAST_SLAB_TICKS == 1) {
            warn(pod, cost);
        }
    }

    /** {@code pod} has bored a slab with {@code state}, a hot rock, in it: the hull pays, and the crew reads why. */
    static void bored(PodEntity pod, BlockState state) {
        float cost = hullPerSlab(pod, state);
        HullLosses.take(pod, HullCause.HOT_ROCK, cost);
        pod.feelHotSlab();
        pod.level()
                .playSound(
                        null, pod.getX(), pod.getY(), pod.getZ(), DeepSound.POD_HOT_ROCK.event(), SoundSource.NEUTRAL);
        boolean explained = false;
        for (Entity rider : pod.getPassengers()) {
            if (rider instanceof ServerPlayer player
                    && ReadMarks.isReadable(player)
                    && !ReadMarks.isRead(player, FIRST_CUT_MARK)) {
                ReadMarks.mark(player, FIRST_CUT_MARK);
                explained |= player == pod.getControllingPassenger();
                player.sendSystemMessage(Component.translatable(
                        "deepcharter.pod.drill.hot_rock_first" + wayOut(pod),
                        state.getBlock().getName(),
                        roomierPod()));
            }
        }
        if (pod.hull() <= 0f) {
            return;
        }
        if (isLow(pod, state)) {
            warn(pod, cost);
            return;
        }
        // The line in chat says it all at the first slab: the bar would say it again beside it.
        if (isToBeTold(pod) && !explained && pod.getControllingPassenger() instanceof ServerPlayer pilot) {
            // action-bar: deepcharter.pod.drill.hot_rock deepcharter.pod.drill.hot_rock.best
            // action-bar: deepcharter.pod.drill.hot_rock.never_fits
            pilot.sendOverlayMessage(Component.translatable(
                    "deepcharter.pod.drill.hot_rock" + wayOut(pod), Mth.ceil(cost), roomierPod()));
        }
    }

    /** Tells the pilot how much hull is left against a slab of {@code cost}, and to fly out. */
    static void warn(PodEntity pod, float cost) {
        if (pod.getControllingPassenger() instanceof ServerPlayer pilot) {
            pilot.sendOverlayMessage(Component.translatable(
                    "deepcharter.pod.drill.hot_rock_low",
                    Mth.ceil(cost),
                    Mth.ceil(pod.hull()),
                    Component.keybind("key.jump")));
        }
    }

    /**
     * Whether the pilot reads the cost at this slab: now and then while a better radiator would cut it, and once a dive
     * when their pod takes none. A dive is over once the pod has bored no hot rock for a while.
     */
    private static boolean isToBeTold(PodEntity pod) {
        HotRockTuning tuning = HotRockTuning.DEFAULT;
        int now = pod.tickCount;
        Told told = TOLD.get(pod);
        boolean due = told == null
                || now < told.at()
                || now - told.bored() >= tuning.diveTicks()
                || (wayOut(pod).isEmpty() && now - told.at() >= tuning.tellTicks());
        TOLD.put(pod, new Told(due || told == null ? now : told.at(), now));
        return due;
    }

    /**
     * What a line says that cuts the cost, as the end of its key: a better radiator, with nothing after it; another
     * pod, for one whose chassis takes no better; or nothing, with the best there is.
     */
    private static String wayOut(PodEntity pod) {
        int held = PodComponents.effectiveTier(pod, ComponentTrack.RADIATOR);
        if (held >= ComponentTrack.RADIATOR.maxTier()) {
            return ".best";
        }
        return held >= pod.chassis().cap(ComponentTrack.RADIATOR) ? ".never_fits" : "";
    }

    /** The smallest pod that takes the best radiator. */
    public static Component roomierPod() {
        return Chassis.smallestTaking(ComponentTrack.RADIATOR, ComponentTrack.RADIATOR.maxTier())
                .map(TierRefusal::chassisName)
                .orElseThrow(() -> new IllegalStateException("no pod takes the best radiator"));
    }
}
