package io.github.pkeppeler.deepcharter.terminal;

import io.github.pkeppeler.deepcharter.layer.BlockReadouts;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import net.minecraft.network.chat.Component;

/**
 * The block readout's hint for every terminal (#859): the block of any registered {@link TerminalType} says how to use
 * it, or that it has no power.
 */
final class TerminalReadout {
    private static final Component RIGHT_CLICK =
            Component.translatable("hint.deepcharter.right_click_use", Component.keybind("key.use"));

    private static final Component NO_POWER = Component.translatable("hint.deepcharter.no_power");

    private TerminalReadout() {}

    static void init() {
        // The block shows whether its type is online (TerminalActivity), so the client needs no saved data.
        BlockReadouts.SHARED.addHint((state, level, pos, viewer) -> TerminalTypes.of(state.getBlock())
                .map(type -> state.getValue(TextureProperties.ACTIVE) ? RIGHT_CLICK : NO_POWER));
    }
}
