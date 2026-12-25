package io.github.pkeppeler.deepcharter.surface;

import io.github.pkeppeler.deepcharter.layer.BlockReadouts;
import java.util.Optional;
import net.minecraft.network.chat.Component;

/** The block readout's hint for the crashed lander and the mast (#471): unlike the town's plate, theirs comes apart. */
final class LanderReadout {
    private static final Component HINT = Component.translatable("hint.deepcharter.lander");

    private LanderReadout() {}

    static void init() {
        BlockReadouts.SHARED.addHint(
                (state, level, pos, viewer) -> LanderBlocks.is(state) ? Optional.of(HINT) : Optional.empty());
    }
}
