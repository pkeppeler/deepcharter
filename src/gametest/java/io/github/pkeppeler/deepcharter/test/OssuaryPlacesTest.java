package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.layer.FixedPlace;
import io.github.pkeppeler.deepcharter.layer.FixedSites;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.gen.SurveyBayFeature;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.List;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Server GameTests for the two places of layer 7 that each world has one of (#2813): the great furnace and the bay of
 * Survey One's Behemoth. {@code CheckpointTest} holds how a {@link FixedPlace} is settled and saved.
 */
public class OssuaryPlacesTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";

    /** The bay is clear from wall to wall for the wreck, on a whole floor, and its ribs stand along the walls alone. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS)
    public void theBayIsOpenAndItsFloorIsWhole(GameTestHelper helper) {
        visit(helper, FixedPlace.SURVEY_BAY, middle -> {
            ServerLevel level = helper.getLevel();
            int half = SurveyBayFeature.HALF_LENGTH;
            for (BlockPos pos : BlockPos.betweenClosed(middle.offset(-half, 0, -10), middle.offset(half, 8, 10))) {
                expect(helper, level.getBlockState(pos).isAir(), "%s stands in the bay at %s", state(level, pos), pos);
            }
            int wide = SurveyBayFeature.HALF_WIDTH;
            for (BlockPos pos :
                    BlockPos.betweenClosed(middle.offset(-half, -1, -wide), middle.offset(half, -1, wide))) {
                expect(helper, state(level, pos).isSolidRender(), "the bay's floor is open at %s", pos);
            }
            int ribs = count(
                    level, middle, half, wide, SurveyBayFeature.HEIGHT, LayerBlocks.VAULT_BONE.defaultBlockState());
            expect(helper, ribs > 100, "the bay has %s blocks of ribs", ribs);
        });
    }

    /** The figure of the great furnace and the heap of masks before it are whole, and its hall is open over them. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS)
    public void theGreatFurnaceHasItsFigureAndItsMasks(GameTestHelper helper) {
        visit(helper, FixedPlace.GREAT_FURNACE, middle -> {
            ServerLevel level = helper.getLevel();
            int bronze = count(level, middle, 27, 27, 30, LayerBlocks.COLD_BRONZE.defaultBlockState());
            int masks = count(level, middle, 27, 27, 30, LayerBlocks.MASK_HEAP.defaultBlockState());
            expect(helper, bronze > 3000, "the figure has %s blocks of bronze", bronze);
            expect(helper, masks > 100, "the heap has %s blocks of masks", masks);
            for (BlockPos pos : BlockPos.betweenClosed(middle.offset(2, 8, -8), middle.offset(20, 16, 8))) {
                expect(helper, state(level, pos).isAir(), "%s stands in the hall at %s", state(level, pos), pos);
            }
        });
    }

    private static void visit(GameTestHelper helper, FixedPlace place, Consumer<BlockPos> look) {
        ServerLevel level = helper.getLevel();
        BlockPos middle = FixedSites.middle(level, place)
                .orElseThrow(() -> new IllegalStateException("no site for " + place + " was settled"));
        BlockPos first = place.sites(level.getSeed(), TestLayers.band(level, place.layer()))
                .getFirst();
        expect(helper, middle.equals(first), "a new world put %s at %s, not at its first site", place, middle);
        List<ChunkPos> chunks = place.chunks(middle);
        FarChunks.whenBlocksLoaded(
                helper,
                FarChunks.overBlocks(
                        level,
                        chunks.getFirst().getMinBlockX(),
                        chunks.getFirst().getMinBlockZ(),
                        chunks.getLast().getMaxBlockX(),
                        chunks.getLast().getMaxBlockZ()),
                () -> {
                    look.accept(middle);
                    helper.succeed();
                });
    }

    private static BlockState state(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos);
    }

    private static int count(ServerLevel level, BlockPos middle, int x, int z, int up, BlockState wanted) {
        int found = 0;
        for (BlockPos pos : BlockPos.betweenClosed(middle.offset(-x, 0, -z), middle.offset(x, up, z))) {
            found += state(level, pos).is(wanted.getBlock()) ? 1 : 0;
        }
        return found;
    }
}
