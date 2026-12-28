package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Scoria, the Magma Belt's rock, is hot (#2717, ADR 0311): each slab of it that a drill bores costs hull, and a
 * radiator cuts that, the fifth tier most of it. It takes the last of a hull, as the breach crust does, and each slab
 * says so before that. Nothing else in the layer heats a pod that stands still or flies.
 */
public final class HotRock {
    public static final Identifier FIRST_CUT_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_hot_rock");

    /** The tick each pod's pilot was last told on. Not saved: a pilot who comes back is told again. */
    private static final Map<PodEntity, Integer> TOLD = new WeakHashMap<>();

    private HotRock() {}

    public static boolean is(BlockState state) {
        return state.is(LayerBlocks.SCORIA);
    }

    /** Hull that a slab with {@code state} in it costs {@code pod}. */
    public static float hullPerSlab(PodEntity pod, BlockState state) {
        return is(state)
                ? HotRockTuning.DEFAULT.cost(PodComponents.effectiveTier(pod, ComponentTrack.RADIATOR), pod.maxHull())
                : 0f;
    }

    /** {@code pod} has bored a slab with {@code state}, a hot rock, in it: the hull pays, and the crew reads why. */
    static void bored(PodEntity pod, BlockState state) {
        float cost = hullPerSlab(pod, state);
        HullLosses.take(pod, HullCause.HOT_ROCK, cost);
        for (Entity rider : pod.getPassengers()) {
            if (rider instanceof ServerPlayer player
                    && ReadMarks.isReadable(player)
                    && !ReadMarks.isRead(player, FIRST_CUT_MARK)) {
                ReadMarks.mark(player, FIRST_CUT_MARK);
                player.sendSystemMessage(Component.translatable(
                        "deepcharter.pod.drill.hot_rock_first", state.getBlock().getName()));
            }
        }
        if (pod.hull() <= 0f || !(pod.getControllingPassenger() instanceof ServerPlayer pilot)) {
            return;
        }
        if (pod.hull() <= HotRockTuning.DEFAULT.lowSlabs() * cost) {
            pilot.sendOverlayMessage(
                    Component.translatable("deepcharter.pod.drill.hot_rock_low", Mth.ceil(cost), Mth.ceil(pod.hull())));
            return;
        }
        int now = pod.tickCount;
        Integer told = TOLD.get(pod);
        if (told == null || now - told >= HotRockTuning.DEFAULT.tellTicks() || now < told) {
            TOLD.put(pod, now);
            pilot.sendOverlayMessage(Component.translatable("deepcharter.pod.drill.hot_rock", Mth.ceil(cost)));
        }
    }
}
