package io.github.pkeppeler.deepcharter.outpost.tower;

import io.github.pkeppeler.deepcharter.layer.BlockReadouts;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * The block readout's hint for the light tower (#1614): what a right-click does, lit or dark. It reads only the block,
 * which the client has.
 */
public final class LightTowerReadout {
    private static final Component LIT = Component.translatable("hint.deepcharter.light_tower.lit");
    private static final Component DARK = Component.translatable("hint.deepcharter.light_tower.dark");

    private LightTowerReadout() {}

    public static void init() {
        BlockReadouts.SHARED.addHint((state, level, pos, viewer) -> state.getBlock() instanceof LightTowerBlock
                ? Optional.of(state.getValue(BlockStateProperties.LIT) ? LIT : DARK)
                : Optional.empty());
    }
}
