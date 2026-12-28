package io.github.pkeppeler.deepcharter.ore;

import io.github.pkeppeler.deepcharter.layer.BlockReadouts;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;

/**
 * The block readout's words for what the ore feature owns (#859). Company rock says what breaks it (ADR 0050, 0052). A gas pocket is drawn as
 * stone, so it reads as stone: its name would warn the player of what the sounder is for. Slag brick
 * says that it is fused, and when it is cracked, what mends it (#715).
 */
final class OreReadouts {
    private static final Component COMPANY_ROCK = Component.translatable("hint.deepcharter.company_rock");

    private static final Component MEND_BRICK = Component.translatable("hint.deepcharter.mend_brick");
    private static final Component FUSED_BRICK = Component.translatable("block.deepcharter.slag_brick.fused");

    private OreReadouts() {}

    static void init() {
        BlockReadouts readouts = BlockReadouts.SHARED;
        readouts.disguise(HazardBlocks.GAS_POCKET, Blocks.STONE);
        readouts.name(
                SlagBrick.BLOCK,
                state -> state.getValue(SlagBrickBlock.FUSED)
                        ? FUSED_BRICK
                        : state.getBlock().getName());
        readouts.addHint((state, level, pos, viewer) ->
                state.is(HazardBlocks.COMPANY_ROCK) ? Optional.of(COMPANY_ROCK) : Optional.empty());
        readouts.addHint((state, level, pos, viewer) -> state.is(SlagBrick.BLOCK) && SlagBrickBlock.isCracked(state)
                ? Optional.of(MEND_BRICK)
                : Optional.empty());
    }
}
