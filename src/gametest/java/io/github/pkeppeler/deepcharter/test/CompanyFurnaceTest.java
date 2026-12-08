package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Server GameTests for #1421, #1835 and #1837 (ADR 0134): the vanilla furnace, smoker and blast furnace draw as the
 * Company firebox, kiln and boiler, and the crafting table and smithing table as the workbench and press, shaped models
 * smaller than their block, so none hides a face of a block beside it, or the world would show through the gap.
 * Everything else stays vanilla's: each still stops light as a solid block does, still has a whole block's collision and
 * still conducts redstone. The fletching table, which vanilla builds on the crafting table, keeps its whole occlusion.
 */
public class CompanyFurnaceTest {
    private static final int SOLID_LIGHT_DAMPENING = 15;

    @GameTest
    public void theFurnacesHideNoNeighbourFaceAndKeepTheirLightShapeAndRedstone(GameTestHelper helper) {
        expectShapedButSolid(helper, Blocks.FURNACE, Blocks.SMOKER, Blocks.BLAST_FURNACE);
        helper.succeed();
    }

    @GameTest
    public void theWorkstationsHideNoNeighbourFaceAndOtherTablesKeepTheirs(GameTestHelper helper) {
        expectShapedButSolid(helper, Blocks.CRAFTING_TABLE, Blocks.SMITHING_TABLE);
        for (Block whole : new Block[] {Blocks.FLETCHING_TABLE, Blocks.CARTOGRAPHY_TABLE}) {
            BlockState state = whole.defaultBlockState();
            for (Direction side : Direction.values()) {
                expect(
                        helper,
                        !state.getFaceOcclusionShape(side).isEmpty(),
                        "%s no longer hides its neighbour's face to the %s, though its model is a whole block",
                        state,
                        side);
            }
        }
        helper.succeed();
    }

    private static void expectShapedButSolid(GameTestHelper helper, Block... blocks) {
        BlockPos at = helper.absolutePos(new BlockPos(1, 1, 1));
        for (Block block : blocks) {
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                for (Direction side : Direction.values()) {
                    expect(
                            helper,
                            state.getFaceOcclusionShape(side).isEmpty(),
                            "%s hides its neighbour's face to the %s: its model leaves a gap there",
                            state,
                            side);
                }
                expect(
                        helper,
                        state.getLightDampening() == SOLID_LIGHT_DAMPENING,
                        "%s dampens light by %d, not vanilla's %d",
                        state,
                        state.getLightDampening(),
                        SOLID_LIGHT_DAMPENING);
                expect(
                        helper,
                        state.isCollisionShapeFullBlock(helper.getLevel(), at),
                        "%s lost the whole block's collision",
                        state);
                expect(
                        helper,
                        state.isRedstoneConductor(helper.getLevel(), at),
                        "%s no longer conducts redstone",
                        state);
            }
        }
    }
}
