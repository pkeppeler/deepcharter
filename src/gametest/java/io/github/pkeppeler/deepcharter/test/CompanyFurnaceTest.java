package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Server GameTests for #1421 (ADR 0133): the vanilla furnace draws as the Company firebox, a shaped model smaller than
 * its block, so it hides no face of a block beside it, or the world would show through the gap. Everything else stays
 * vanilla's: it still stops light as a solid block does, still has a whole block's collision and still conducts
 * redstone. The smoker and the blast furnace are not restyled yet, so they stay whole occluders.
 */
public class CompanyFurnaceTest {
    private static final int SOLID_LIGHT_DAMPENING = 15;

    @GameTest
    public void theFireboxHidesNoNeighbourFaceAndKeepsTheFurnacesLightShapeAndRedstone(GameTestHelper helper) {
        BlockPos at = helper.absolutePos(new BlockPos(1, 1, 1));
        for (BlockState state : Blocks.FURNACE.getStateDefinition().getPossibleStates()) {
            for (Direction side : Direction.values()) {
                expect(
                        helper,
                        state.getFaceOcclusionShape(side).isEmpty(),
                        "%s hides its neighbour's face to the %s: the firebox leaves a gap there",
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
            expect(helper, state.isRedstoneConductor(helper.getLevel(), at), "%s no longer conducts redstone", state);
        }
        for (BlockState other :
                new BlockState[] {Blocks.SMOKER.defaultBlockState(), Blocks.BLAST_FURNACE.defaultBlockState()}) {
            expect(helper, other.isSolidRender(), "%s stopped occluding, but only the furnace is restyled", other);
        }
        helper.succeed();
    }
}
