package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import java.util.Optional;
import net.minecraft.network.chat.Component;

/**
 * The block readout's hints for what the layer feature owns (#859): the breach crust, and rock a hand cannot break or
 * breaks slowly ({@link HandBreak}, ADR 0131). A crust reads "Pod drill only"; rock below layer 1 says a hand drill or
 * a pod cuts it, or that it lies below the held drill's reach; layer 1 rock below its first zone says how much slower
 * a pick is there, so the cause shows for as long as it holds. Company rock reads its own hint ("Charges, or the best
 * drill", from the ore feature, which registers after this one), since that says what does break it. A creative
 * player is exempt from the rule, so they read no hint.
 */
final class LayerReadouts {
    private static final Component POD_DRILL_ONLY = Component.translatable("hint.deepcharter.pod_drill_only");
    private static final Component TOO_HARD = Component.translatable("hint.deepcharter.too_hard_by_hand");
    private static final Component BEYOND_DRILL = Component.translatable("hint.deepcharter.beyond_drill");

    private LayerReadouts() {}

    static void init() {
        BlockReadouts.SHARED.addHint((state, level, pos, viewer) -> {
            Optional<String> refusal = HandBreak.refusalKey(viewer, level, pos, state);
            if (refusal.isPresent()) {
                if (state.is(HazardBlocks.COMPANY_ROCK)) {
                    return Optional.empty();
                }
                return Optional.of(
                        switch (refusal.get()) {
                            case HandBreak.TOO_HARD_KEY -> TOO_HARD;
                            case HandBreak.BEYOND_DRILL_KEY -> BEYOND_DRILL;
                            default -> POD_DRILL_ONLY;
                        });
            }
            if (HandBreak.slowed(viewer, level, pos, state)) {
                return Optional.of(HandBreak.slowedLine(HandDepth.slowdown(level, pos, state)));
            }
            return Optional.empty();
        });
    }
}
