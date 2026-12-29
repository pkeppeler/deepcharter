package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import java.util.Optional;
import net.minecraft.network.chat.Component;

/**
 * The block readout's hints for what the layer feature owns (#859): the breach crust, and rock a hand cannot break or
 * breaks slowly ({@link HandBreak}, ADR 0131). A crust reads "Pod drill only"; rock below layer 1 says a hand drill or
 * a pod cuts it, or that it lies below the held drill's reach; layer 1 rock below its first zone says how much slower
 * a pick is there, so the cause shows for as long as it holds. Company rock reads its own hint ("Charges, or the best
 * drill", from the ore feature, which registers after this one), since that says what does break it, and so does
 * hornfels and scoria, from the pod feature: a swing at it still says why the hand fails. A creative
 * player is exempt from the rule, so they read no hint. The Lymphium node says how to take from it, and a drowned pod
 * of Convoy Nine that it is sealed (#2550).
 */
final class LayerReadouts {
    private LayerReadouts() {}

    static void init() {
        BlockReadouts.SHARED.addHint((state, level, pos, viewer) -> {
            Optional<HandRefusal> refusal = HandBreak.refusal(viewer, level, pos, state);
            if (refusal.isPresent()) {
                return state.is(HazardBlocks.COMPANY_ROCK)
                                || state.is(LayerBlocks.HORNFELS)
                                || state.is(LayerBlocks.SCORIA)
                        ? Optional.empty()
                        : Optional.of(Component.translatable(refusal.get().hint()));
            }
            if (HandBreak.slowed(viewer, level, pos, state)) {
                return Optional.of(HandBreak.slowedLine(HandDepth.slowdown(level, pos, state)));
            }
            return Optional.empty();
        });
        BlockReadouts.SHARED.addHint((state, level, pos, viewer) -> {
            if (state.is(LayerBlocks.LYMPHIUM_NODE)) {
                return Optional.of(Component.translatable("readout.deepcharter.lymphium_node"));
            }
            if (state.is(LayerBlocks.NERVIUM_NODE)) {
                return Optional.of(Component.translatable("readout.deepcharter.nervium_node"));
            }
            return state.is(LayerBlocks.DROWNED_POD)
                    ? Optional.of(Component.translatable("readout.deepcharter.drowned_pod"))
                    : Optional.empty();
        });
    }
}
