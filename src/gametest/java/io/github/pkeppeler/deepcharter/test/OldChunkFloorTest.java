package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.layer.BreachEvents;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTest for a chunk made before layer 5 was built (#2563, ADR 0285): plain green shale from layer 4's crust
 * down, with no crust at the Lattice's floor. The drill goes through layer 4's crust and into the shale, and stops at
 * the last layer's floor rows all the same, and says so.
 */
public class OldChunkFloorTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int X = 33400;
    private static final int Z = 33400;
    private static final int REACH = 4;
    private static final String CRUST_LINE = "deepcharter.pod.drill.last_crust";
    private static final int FLOOR = CampaignBands.LAYER_5.minY() + CampaignBands.crustRows();
    private static final int BREACH = CampaignBands.LAYER_4.minY() + CampaignBands.crustRows();

    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 1500)
    public void theDrillOpensLayerFoursCrustOverPlainShale(GameTestHelper helper) {
        shaft(helper, X, BREACH, BREACH - 8, true);
    }

    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 1500)
    public void theDrillStopsAtTheLastFloorsRowsWithNoCrustInThem(GameTestHelper helper) {
        shaft(helper, X + 32, FLOOR + 5, FLOOR, false);
    }

    /** Coming down into a chunk with no zone of the layer tells the crew where the layer is; a new one says nothing. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void theCrewIsToldWhereTheLayerIs(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        int layer = CampaignBands.lastLayer();
        MockPlayer person = MockPlayers.join(helper, "old-chunk-told");
        person.player().setPermanentlyInvulnerable(true);
        BlockPos at = new BlockPos(X + 72, CampaignBands.LAYER_5.maxY(), Z);
        person.teleportTo(level, Vec3.atBottomCenterOf(at), 0f, 0f);
        FarChunks.whenBlocksLoaded(
                helper, FarChunks.overBlocks(level, at.getX(), at.getZ(), at.getX(), at.getZ()), () -> {
                    Runnable cross = () ->
                            BreachEvents.CROSSED.invoker().onCrossed(person.player(), level, level, layer - 1, layer);
                    helper.startSequence()
                            .thenExecute(cross)
                            // A mock reads its chat a tick late.
                            .thenIdle(3)
                            .thenExecute(() -> {
                                expect(helper, !told(person), "a crew in new ground is sent to look for the layer");
                                makeOld(level, at);
                                cross.run();
                            })
                            .thenIdle(3)
                            .thenExecute(() -> expect(
                                    helper, told(person), "a crew in an old chunk is not told where the layer is"))
                            .thenSucceed();
                });
    }

    /** Gives the column's cell at {@code at} the biome a chunk from before the layer has there. */
    private static void makeOld(ServerLevel level, BlockPos at) {
        level.getServer()
                .getCommands()
                .performPrefixedCommand(
                        level.getServer()
                                .createCommandSourceStack()
                                .withLevel(level)
                                .withSuppressedOutput(),
                        "fillbiome %1$d %2$d %3$d %1$d %2$d %3$d deepcharter:unbuilt_depth"
                                .formatted(at.getX(), at.getY(), at.getZ()));
    }

    private static boolean told(MockPlayer person) {
        return person.chatMessages().stream()
                .anyMatch(line -> line.getContents() instanceof TranslatableContents text
                        && text.getKey().equals("deepcharter.layer.old_ground"));
    }

    /** Drops a Prospector on rock whose top row is under {@code top}, holds the drill on, and expects it to get to
     * {@code goal}: past it when {@code on}, or else to stop there and be told. */
    private static void shaft(GameTestHelper helper, int x, int top, int goal, boolean on) {
        ServerLevel level = helper.getLevel();
        MockPlayer pilot = MockPlayers.join(helper, "old-chunk-" + x);
        pilot.player().setPermanentlyInvulnerable(true);
        Vec3 start = new Vec3(x + 0.5, top + 1, Z + 0.5);
        pilot.teleportTo(level, start, 0f, 0f);
        PodEntity[] pod = {null};
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(start), () -> {
            fill(level, x, goal - 6, top - 1, LayerBlocks.GREEN_SHALE);
            if (on) {
                fill(level, x, CampaignBands.LAYER_4.minY(), BREACH - 1, LayerBlocks.BREACH_CRUST);
            }
            fill(level, x, top, top + 5, Blocks.AIR);
            pod[0] = TestEntities.create(PodRegistry.PROSPECTOR, level);
            pod[0].setPos(start);
            level.addFreshEntity(pod[0]);
            expect(helper, pilot.player().startRiding(pod[0]), "the pilot could not board");
        });
        int[] still = {0};
        TestTicks.each(helper, () -> {
            if (pod[0] == null) {
                return;
            }
            pod[0].setHull(pod[0].maxHull());
            pod[0].setFuel(10f);
            if (pod[0].onGround()) {
                pilot.setInput(Inputs.SPRINT);
                still[0] = pod[0].drilling() ? 0 : still[0] + 1;
            }
            double y = pod[0].getY();
            if (on && y <= goal) {
                pod[0].discard();
                helper.succeed();
            } else if (still[0] > 90) {
                expect(helper, !on, "the drill stopped at %s", y);
                expect(helper, Math.abs(y - goal) < 0.01, "the drill stopped at %s, not on row %s", y, goal);
                expect(
                        helper,
                        pilot.actionBarMessages().stream()
                                .anyMatch(line -> line.getContents() instanceof TranslatableContents text
                                        && text.getKey().equals(CRUST_LINE)),
                        "the pilot was not told why: %s",
                        pilot.actionBarMessages());
                pod[0].discard();
                helper.succeed();
            }
        });
    }

    private static void fill(ServerLevel level, int x, int low, int high, Block block) {
        RoomCarver.carve(level, x - REACH, x + REACH, low, high, Z - REACH, Z + REACH, block);
    }
}
