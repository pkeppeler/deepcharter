package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.layer.BreachEvents;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.GasHazard;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.pod.ChargeSite;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.ChargeUse;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTest for a chunk made before layer 5 was built (#2563, ADR 0285): plain green shale from layer 4's crust
 * down, with no crust at any floor under it. The drill goes through layer 4's crust and into the shale, and stops at
 * the last layer's floor rows all the same, and says so. Nothing else that takes rock away opens those rows either.
 */
public class OldChunkFloorTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int X = 33400;
    private static final int Z = 33400;
    private static final int REACH = 4;
    private static final String CRUST_LINE = "deepcharter.pod.drill.last_crust";
    private static final String DRY_LINE = "deepcharter.layer.dry_breach";
    private static final int FLOOR = CampaignBands.LAYER_6.minY() + CampaignBands.crustRows();
    private static final int BREACH = CampaignBands.LAYER_4.minY() + CampaignBands.crustRows();

    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 1500)
    public void theDrillOpensLayerFoursCrustOverPlainShale(GameTestHelper helper) {
        shaft(helper, X, BREACH, BREACH - 8, true);
    }

    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 1500)
    public void theDrillStopsAtTheLastFloorsRowsWithNoCrustInThem(GameTestHelper helper) {
        shaft(helper, X + 32, FLOOR + 5, FLOOR, false);
    }

    /** Under the floor there is no layer, and a drill that got there all the same takes nothing. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 1500)
    public void theDrillTakesNothingUnderTheLastFloor(GameTestHelper helper) {
        int row = CampaignBands.LAYER_6.minY() - 40;
        shaft(helper, X + 192, row, row, false);
    }

    /**
     * No blast opens the last floor's rows where they are plain shale: a charge set or launched, a shaped charge, a
     * stick and a gas pocket each take the rock over them and leave them whole.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void noBlastOpensTheLastFloorsRows(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        int x = X + 128;
        BlockPos top = new BlockPos(x, FLOOR + 1, Z);
        FarChunks.awaitEntityTicking(helper, level, top, () -> {
            RepairTuning tuning = RepairTuning.DEFAULT;
            BlockPos inFloor = new BlockPos(x, FLOOR - 1, Z);
            ChargeSite down = ChargeSite.onFace(top, Direction.UP, 0, 1, tuning.chargeDepth());
            ChargeSite column = ChargeSite.onFace(top, Direction.UP, 0, 1, tuning.shapedDepth());
            ChargeSite cube = ChargeSite.cube(top, tuning.plasticRadius());
            Map<String, Runnable> ways = new LinkedHashMap<>();
            ways.put("a set charge", () -> burn(level, PodCharge.Kind.BLASTING, down));
            ways.put(
                    "a launched charge",
                    () -> PodCharge.detonate(
                            level, down, 0f, tuning.chargeReach(), (pod, damage) -> 0f, Optional.empty()));
            ways.put("a shaped charge", () -> burn(level, PodCharge.Kind.SHAPED, column));
            ways.put("a stick", () -> burn(level, PodCharge.Kind.CUBE, cube));
            ways.put("a gas pocket", () -> GasHazard.vent(level, top));
            ways.forEach((what, blast) -> {
                fill(level, x, FLOOR - 8, FLOOR + 1, LayerBlocks.GREEN_SHALE);
                fill(level, x, FLOOR + 2, FLOOR + 5, Blocks.AIR);
                // A charge needs Densestone to go off in, and a shaped one takes nothing else: some in the floor too.
                for (int row = 0; row <= 4; row++) {
                    level.setBlock(top.below(row), HazardBlocks.COMPANY_ROCK.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
                blast.run();
                expect(
                        helper,
                        (what.equals("a stick") || what.equals("a gas pocket"))
                                ? level.getBlockState(top.north()).isAir()
                                : level.getBlockState(top).isAir(),
                        "%s opened nothing over the floor either",
                        what);
                for (BlockPos cell : BlockPos.betweenClosed(
                        new BlockPos(x - 3, FLOOR - 8, Z - 3), new BlockPos(x + 3, FLOOR - 1, Z + 3))) {
                    expect(
                            helper,
                            !level.getBlockState(cell).isAir(),
                            "%s opened the last floor at %s",
                            what,
                            cell.toShortString());
                }
                expect(
                        helper,
                        level.getBlockState(inFloor).is(HazardBlocks.COMPANY_ROCK),
                        "%s took the Densestone in the last floor",
                        what);
            });
            helper.succeed();
        });
    }

    /** A stick used from the seat of a pod that stands on the last floor takes nothing of it. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 400)
    public void aStickFromTheSeatLeavesTheLastFloor(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        int x = X + 160;
        BlockPos feet = new BlockPos(x, FLOOR, Z);
        MockPlayer pilot = MockPlayers.join(helper, "old-chunk-stick");
        pilot.teleportTo(level, Vec3.atBottomCenterOf(feet), 0f, 0f);
        pilot.player().setPermanentlyInvulnerable(true);
        PodEntity[] pod = {null};
        FarChunks.awaitEntityTicking(helper, level, feet, () -> {
            fill(level, x, FLOOR - 8, FLOOR - 1, LayerBlocks.GREEN_SHALE);
            fill(level, x, FLOOR, FLOOR + 5, Blocks.AIR);
            pilot.player().setGameMode(GameType.SURVIVAL);
            pod[0] = TestEntities.create(PodRegistry.PROSPECTOR, level);
            pod[0].setPos(Vec3.atBottomCenterOf(feet));
            level.addFreshEntity(pod[0]);
            expect(helper, pilot.player().startRiding(pod[0]), "the pilot could not board");
        });
        TestTicks.each(helper, () -> {
            if (pod[0] == null || !pod[0].onGround()) {
                return;
            }
            ChargeUse.use(pilot.player(), Consumable.PLASTIC_EXPLOSIVES);
            for (BlockPos cell : BlockPos.betweenClosed(feet.offset(-2, -4, -2), feet.offset(2, -1, 2))) {
                expect(
                        helper,
                        level.getBlockState(cell).is(LayerBlocks.GREEN_SHALE),
                        "the stick opened the last floor at %s",
                        cell.toShortString());
            }
            pod[0].discard();
            helper.succeed();
        });
    }

    private static void burn(ServerLevel level, PodCharge.Kind kind, ChargeSite site) {
        PodCharge.burn(
                level, PodCharge.fuse(kind, site, 0, RepairTuning.DEFAULT, Optional.empty()), (pod, damage) -> 0f);
    }

    /** Coming down into a chunk with no zone of the layer tells the crew where the layer is; a new one says nothing. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void theCrewIsToldWhereTheLayerIs(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        int layer = CampaignBands.lastLayer();
        MockPlayer person = MockPlayers.join(helper, "old-chunk-told");
        person.player().setPermanentlyInvulnerable(true);
        BlockPos at = new BlockPos(X + 72, CampaignBands.layer(layer).maxY(), Z);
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

    /** The first way down out of the Basin tells a player that the water stays there, and no other crossing does. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = 100)
    public void theDryBreachIsExplainedOnce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        int layer = CampaignBands.LAYERS.indexOf(CampaignBands.LAYER_5) + 1;
        MockPlayer person = MockPlayers.join(helper, "dry-breach-told");
        BiConsumer<Integer, Integer> cross =
                (from, to) -> BreachEvents.CROSSED.invoker().onCrossed(person.player(), level, level, from, to);
        helper.startSequence()
                .thenExecute(() -> {
                    cross.accept(layer - 2, layer - 1);
                    cross.accept(layer, layer - 1);
                })
                // A mock reads its chat a tick late.
                .thenIdle(3)
                .thenExecute(() -> {
                    expect(helper, times(person, DRY_LINE) == 0, "another crossing speaks of the Basin");
                    cross.accept(layer - 1, layer);
                    cross.accept(layer, layer - 1);
                    cross.accept(layer - 1, layer);
                })
                .thenIdle(3)
                .thenExecute(() -> expect(
                        helper, times(person, DRY_LINE) == 1, "told %s times, not once", times(person, DRY_LINE)))
                .thenSucceed();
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
        return times(person, "deepcharter.layer.old_ground." + CampaignBands.lastLayer()) > 0;
    }

    private static long times(MockPlayer person, String key) {
        return person.chatMessages().stream()
                .filter(line -> line.getContents() instanceof TranslatableContents text
                        && text.getKey().equals(key))
                .count();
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
