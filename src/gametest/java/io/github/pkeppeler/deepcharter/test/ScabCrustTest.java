package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.scab.FreshBores;
import io.github.pkeppeler.deepcharter.creature.scab.FreshBores.Row;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrust;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrust.Refusal;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrustBlock;
import io.github.pkeppeler.deepcharter.creature.scab.ScabLid;
import io.github.pkeppeler.deepcharter.creature.scab.ScabTuning;
import io.github.pkeppeler.deepcharter.fuel.ReturnGauge;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.GasHazard;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.outpost.TestOutposts;
import io.github.pkeppeler.deepcharter.pad.PadRegistry;
import io.github.pkeppeler.deepcharter.pod.ChargeSite;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodCrustPush;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UnloadedChunk;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.WreckRegistry;
import io.github.pkeppeler.deepcharter.wreck.WreckState;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the Scabs' crust (#931): what it does by itself, and where it may and may not close a bore. Each
 * test has a block of scoria in layer 6 with a shaft of a Hauler's width in it.
 */
public class ScabCrustTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int X = 36200;
    private static final int Z = 36200;
    /** Farther than a pod counts for a row. */
    private static final int STEP = 96;

    private static final int WIDTH = 4;
    private static final int DEEP = 30;
    /** The row most checks ask about, over the floor of the shaft. */
    private static final int ROW = 15;

    private static final int FLOOR = CampaignBands.LAYER_6.maxY() - 100;

    private interface Body {
        void run(ServerLevel level, BlockPos shaft);
    }

    /** Runs {@code body} at a shaft of its own: {@code shaft} is the low corner of its lowest row of air. */
    private static void shaft(GameTestHelper helper, int column, Body body) {
        ServerLevel level = helper.getLevel();
        BlockPos shaft = new BlockPos(X + STEP * column - 2, FLOOR, Z - 2);
        ChunkPos chunk = ChunkPos.containing(shaft);
        FarChunks.force(helper, level, chunk.x(), chunk.z());
        FarChunks.Deadline deadline = FarChunks.deadline();
        boolean[] ran = {false};
        TestTicks.each(helper, () -> {
            if (ran[0]) {
                return;
            }
            // What lies in a chunk comes later than its blocks, and no row closes before it is there.
            boolean there = level.isPositionEntityTicking(shaft) && level.areEntitiesLoaded(chunk.pack());
            deadline.await(helper, level, there, () -> "the shaft's chunk and its entities did not load");
            if (!there) {
                return;
            }
            ran[0] = true;
            RoomCarver.carve(
                    level, shaft.offset(-3, -3, -3), shaft.offset(6, DEEP, 6), LayerBlocks.SCORIA.defaultBlockState());
            RoomCarver.carve(level, shaft, shaft.offset(3, DEEP - 1, 3), Blocks.AIR.defaultBlockState());
            body.run(level, shaft);
        });
    }

    private static Row row(ServerLevel level, BlockPos shaft, int up) {
        List<BlockPos> cells = new ArrayList<>();
        for (BlockPos cell : BlockPos.betweenClosed(shaft.offset(0, up, 0), shaft.offset(WIDTH - 1, up, WIDTH - 1))) {
            cells.add(cell.immutable());
        }
        return new Row(Direction.Axis.Y, cells, level.getGameTime());
    }

    private static void expectRefused(GameTestHelper helper, ServerLevel level, Row row, Refusal why, String what) {
        Optional<Refusal> refusal = ScabCrust.refusal(level, row);
        expect(helper, refusal.equals(Optional.of(why)), "%s: %s, not %s", what, refusal, why);
        expect(helper, ScabCrust.layNext(level, row).isEmpty(), "%s: a cell was laid", what);
    }

    private static void expectOpen(GameTestHelper helper, ServerLevel level, Row row, String what) {
        Optional<Refusal> refusal = ScabCrust.refusal(level, row);
        expect(helper, refusal.isEmpty(), "%s: refused for %s", what, refusal);
    }

    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aRowClosesWholeAndNoFurther(GameTestHelper helper) {
        shaft(helper, 0, (level, shaft) -> {
            Row row = row(level, shaft, ROW);
            for (int n = 0; n < WIDTH * WIDTH; n++) {
                expect(helper, ScabCrust.layNext(level, row).isPresent(), "cell %s was not laid", n);
            }
            expect(helper, ScabCrust.layNext(level, row).isEmpty(), "a closed row took another cell");
            for (BlockPos cell : row.cells()) {
                expect(helper, level.getBlockState(cell).is(ScabCrust.BLOCK), "%s is open", cell);
                expect(
                        helper,
                        level.getBlockTicks().hasScheduledTick(cell, ScabCrust.BLOCK),
                        "nothing will cool the crust at %s",
                        cell);
            }
            helper.succeed();
        });
    }

    /** A block, lining, a pad, an outpost and a way to the side each hold a row open; so does its age. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void whatIsBuiltHoldsARowOpen(GameTestHelper helper) {
        shaft(helper, 1, (level, shaft) -> {
            Row row = row(level, shaft, ROW);
            expectOpen(helper, level, row, "a bare shaft");
            BlockPos corner = row.cells().getFirst();
            withBlock(level, corner, Blocks.LADDER.defaultBlockState(), () -> {
                expectRefused(helper, level, row, Refusal.FILLED, "a ladder in it");
                expectOpen(helper, level, row(level, shaft, ROW + 1), "the row over a ladder");
            });
            withBlock(
                    level,
                    corner.west(),
                    Blocks.AIR.defaultBlockState(),
                    () -> expectRefused(helper, level, row, Refusal.OPEN_SIDE, "a side way"));
            int reach = ScabTuning.DEFAULT.place().holdReach();
            withBlock(
                    level,
                    corner.offset(-1, -reach, 0),
                    SlagBrick.BLOCK.defaultBlockState(),
                    () -> expectRefused(helper, level, row, Refusal.LINED, "a brick in reach"));
            withBlock(
                    level,
                    corner.offset(-1, -reach - 1, 0),
                    SlagBrick.BLOCK.defaultBlockState(),
                    () -> expectOpen(helper, level, row, "a brick out of reach"));
            withBlock(
                    level,
                    corner.offset(1, -1, 1),
                    PadRegistry.PLATE.defaultBlockState(),
                    () -> expectRefused(helper, level, row, Refusal.PAD, "a pad under it"));
            Row old = new Row(
                    Direction.Axis.Y,
                    row.cells(),
                    level.getGameTime() - ScabTuning.DEFAULT.place().boreTicks() - 1);
            expectRefused(helper, level, old, Refusal.OLD, "an old bore");
            helper.succeed();
        });
    }

    private static void withBlock(ServerLevel level, BlockPos at, BlockState state, Runnable check) {
        BlockState before = level.getBlockState(at);
        int still = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        level.setBlock(at, state, still);
        try {
            check.run();
        } finally {
            level.setBlock(at, before, still);
        }
    }

    /** Whoever and whatever is in a row keeps it open. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void nothingIsWalledIn(GameTestHelper helper) {
        shaft(helper, 2, (level, shaft) -> {
            Row row = row(level, shaft, ROW);
            Vec3 middle = Vec3.atBottomCenterOf(row.cells().getFirst()).add(1, 0.2, 1);
            ItemEntity item = new ItemEntity(level, middle.x, middle.y, middle.z, new ItemStack(Items.DIRT));
            with(level, item, () -> expectRefused(helper, level, row, Refusal.OCCUPIED, "a dropped item"));
            MockPlayer person = MockPlayers.join(helper, "scab-person");
            person.teleportTo(level, middle, 0f, 0f);
            expectRefused(helper, level, row, Refusal.OCCUPIED, "a person");
            person.teleportTo(level, middle.add(0, 3, 0), 0f, 0f);
            expectOpen(helper, level, row, "a person over it");
            person.leave();
            helper.succeed();
        });
    }

    /** Four blocks behind one pod; between two only where both are far. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aRowKeepsOffThePodsOfItsBore(GameTestHelper helper) {
        shaft(helper, 3, (level, shaft) -> {
            int over = ScabTuning.DEFAULT.place().overPod();
            int between = ScabTuning.DEFAULT.place().betweenPods();
            // A Hauler is 3.9 tall.
            PodEntity lower = pod(level, PodRegistry.HAULER, shaft, 0);
            with(level, lower, () -> {
                expectRefused(helper, level, row(level, shaft, 3 + over), Refusal.POD, "3.1 over a pod");
                expectOpen(helper, level, row(level, shaft, 4 + over), "4.1 over a pod");
                PodEntity upper = pod(level, PodRegistry.POD, shaft, 5 + 2 * between);
                with(level, upper, () -> {
                    int middle = 4 + between;
                    expectRefused(helper, level, row(level, shaft, middle - 1), Refusal.POD, "near the lower pod");
                    expectOpen(helper, level, row(level, shaft, middle), "12 blocks from both pods");
                    expectRefused(helper, level, row(level, shaft, middle + 1), Refusal.POD, "near the upper pod");
                });
            });
            helper.succeed();
        });
    }

    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aTowLineIsNeverCut(GameTestHelper helper) {
        shaft(helper, 4, (level, shaft) -> {
            PodEntity towed = pod(level, PodRegistry.POD, shaft, 0);
            PodEntity tower = pod(level, PodRegistry.TUG, shaft, 8);
            with(
                    level,
                    towed,
                    () -> with(level, tower, () -> {
                        Row row = row(level, shaft, 5);
                        PodTowing.attach(tower, towed);
                        expectRefused(helper, level, row, Refusal.TOW_LINE, "a tow line");
                        PodTowing.detach(towed);
                        expectRefused(helper, level, row, Refusal.POD, "no line, two pods near");
                    }));
            helper.succeed();
        });
    }

    /** What the drill of a crewed pod opens is what may close. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 900)
    public void aCrewedPodsDrillOpensTheRows(GameTestHelper helper) {
        PodEntity[] pod = {null};
        MockPlayer pilot = MockPlayers.join(helper, "scab-driller");
        BlockPos[] floor = {null};
        shaft(helper, 5, (level, shaft) -> {
            pod[0] = pod(level, PodRegistry.HAULER, shaft, 0);
            pod[0].setNoGravity(false);
            level.addFreshEntity(pod[0]);
            pilot.teleportTo(level, pod[0].position(), 0f, 0f);
            expect(helper, pilot.player().startRiding(pod[0]), "the pilot could not board");
            pilot.setInput(Inputs.SPRINT);
            floor[0] = shaft;
        });
        TestTicks.each(helper, () -> {
            if (pod[0] == null) {
                return;
            }
            List<Row> rows = FreshBores.of(helper.getLevel(), pod[0].getUUID());
            if (rows.size() < 2) {
                return;
            }
            pilot.setInput(Input.EMPTY);
            Row first = rows.getLast();
            expect(helper, first.axis() == Direction.Axis.Y, "the bore runs along %s", first.axis());
            expect(helper, first.at() == floor[0].getY() - 1, "the first row is at %s", first.at());
            expect(
                    helper,
                    first.cells().size() == WIDTH * WIDTH && first.cells().contains(floor[0].offset(3, -1, 3)),
                    "the first row is %s",
                    first.cells());
            pilot.leave();
            pod[0].discard();
            helper.succeed();
        });
    }

    /** Crust laid where crust was broken waits its own time, and not what was left of the first's. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 1200)
    public void crustLaidAgainStartsItsOwnTime(GameTestHelper helper) {
        int cool = ScabTuning.DEFAULT.crust().coolTicks();
        BlockPos[] cell = {null, null};
        long[] again = {0};
        shaft(helper, 8, (level, shaft) -> {
            cell[0] = row(level, shaft, ROW).cells().get(0);
            cell[1] = cell[0].above(3);
            level.setBlockAndUpdate(cell[0], ScabCrust.BLOCK.defaultBlockState());
            // Cold crust waits longest: what is laid after it must not wait as long.
            level.setBlockAndUpdate(cell[1], ScabCrust.BLOCK.defaultBlockState().setValue(ScabCrustBlock.FRESH, false));
            again[0] = level.getGameTime() + cool - 100;
        });
        TestTicks.each(helper, () -> {
            ServerLevel level = helper.getLevel();
            if (cell[0] == null || level.getGameTime() < again[0]) {
                return;
            }
            long age = level.getGameTime() - again[0];
            for (int n = 0; n < 2; n++) {
                BlockPos at = cell[n];
                if (age == 0) {
                    level.destroyBlock(at, false);
                    level.setBlockAndUpdate(at, ScabCrust.BLOCK.defaultBlockState());
                } else {
                    boolean fresh = level.getBlockState(at).getValue(ScabCrustBlock.FRESH);
                    expect(helper, fresh == age < cool, "crust %s laid again is fresh %s after %s", n, fresh, age);
                }
            }
            if (age > cool) {
                helper.succeed();
            }
        });
    }

    /** Never more than five rows over a pod, whoever laid them. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void noMoreThanFiveRowsLieOverAPod(GameTestHelper helper) {
        shaft(
                helper,
                9,
                (level, shaft) -> with(level, pod(level, PodRegistry.HAULER, shaft, 0), () -> {
                    for (int n = 0; n < 5; n++) {
                        Row row = row(level, shaft, 9 + 2 * n);
                        expectOpen(helper, level, row, "row " + n);
                        close(level, row);
                    }
                    expectRefused(helper, level, row(level, shaft, 25), Refusal.ENOUGH, "a sixth row over them");
                    expectRefused(helper, level, row(level, shaft, 10), Refusal.ENOUGH, "a sixth row among them");
                    helper.succeed();
                }));
    }

    /**
     * The weakest pod there is, a stock Mole with all it can climb with: a row closes over it while its tank lasts
     * through it and the climb out of the layer, and not on what the climb alone takes.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void noRowClosesOverATankThatWouldNotLast(GameTestHelper helper) {
        shaft(helper, 10, (level, shaft) -> {
            PodEntity mole = pod(level, PodRegistry.POD, shaft, 0);
            mole.setNoGravity(false);
            with(level, mole, () -> {
                float room = PodLoad.of(mole).climbLimit() - PodLoad.of(mole).load();
                mole.cargo().tryAdd(mole, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM), 0.95f * room);
                Row row = row(level, shaft, ROW);
                expectOpen(helper, level, row, "a full tank");
                double up = CampaignBands.LAYER_6.maxY() + 1 - mole.getY();
                double climb = ReturnGauge.litresToClimb(mole, up).orElseThrow()
                        / PodStats.of(mole).tankLitres()
                        * 100;
                mole.setFuel((float) climb + 0.01f);
                expectRefused(helper, level, row, Refusal.TANK, "the climb and nothing for the row");
                mole.setFuel((float) climb + 5f);
                expectOpen(helper, level, row, "the climb and enough for the row");
            });
            helper.succeed();
        });
    }

    private static void close(ServerLevel level, Row row) {
        row.cells().forEach(cell -> level.setBlock(cell, ScabCrust.BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS));
    }

    /** Ground that is not loaded is left alone, and not loaded for the asking. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE)
    public void nothingClosesOnGroundThatIsNotLoaded(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos far = new BlockPos(X, FLOOR, Z + 4096);
        expectRefused(helper, level, row(level, far, ROW), Refusal.NOT_LOADED, "far ground");
        expect(helper, !LoadedBlocks.isLoaded(level, far), "asking loaded the ground");
        helper.succeed();
    }

    /** Who comes back to the world inside crust is let out of it. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void whoJoinsInsideCrustIsFreed(GameTestHelper helper) {
        shaft(helper, 11, (level, shaft) -> {
            Row row = row(level, shaft, ROW);
            BlockPos feet = row.cells().get(5);
            MockPlayer person = MockPlayers.join(helper, "scab-joiner");
            person.teleportTo(level, Vec3.atBottomCenterOf(feet), 0f, 0f);
            close(level, row);
            close(level, row(level, shaft, ROW + 1));
            ServerPlayerEvents.JOIN.invoker().onJoin(person.player());
            expect(
                    helper,
                    level.getBlockState(feet).isAir()
                            && level.getBlockState(feet.above()).isAir(),
                    "a player joined inside crust");
            person.leave();
            helper.succeed();
        });
    }

    /** A charge, a gas pocket and a stick each clear it. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void blastsClearIt(GameTestHelper helper) {
        shaft(helper, 12, (level, shaft) -> {
            Row row = row(level, shaft, ROW);
            BlockPos over = row.cells().get(5).above();
            close(level, row);
            PodCharge.burn(
                    level,
                    PodCharge.fuse(
                            PodCharge.Kind.CUBE, ChargeSite.cube(over, 1), 0, RepairTuning.DEFAULT, Optional.empty()),
                    (pod, damage) -> 0f);
            expect(helper, level.getBlockState(over.below()).isAir(), "a charge left crust");
            close(level, row);
            GasHazard.vent(level, over);
            expect(helper, level.getBlockState(over.below()).isAir(), "a gas blast left crust");
            close(level, row);
            PodEntity pod = pod(level, PodRegistry.HAULER, shaft, ROW + 1);
            MockPlayer pilot = MockPlayers.join(helper, "scab-blaster");
            with(level, pod, () -> {
                // Only its charter's crew may use a pod's sticks.
                ScannerPods.fit(level.getServer(), pilot.player(), pod, ComponentTrack.DRILL, 1);
                pilot.teleportTo(level, pod.position(), 0f, 0f);
                expect(helper, pilot.player().startRiding(pod), "the pilot could not board");
                // In the air it would drop the stick.
                pod.setOnGround(true);
                pilot.player()
                        .setItemInHand(
                                InteractionHand.MAIN_HAND, new ItemStack(RepairRegistry.item(Consumable.DYNAMITE)));
                pilot.player().getMainHandItem().use(level, pilot.player(), InteractionHand.MAIN_HAND);
                expect(helper, level.getBlockState(over.below()).isAir(), "a stick of dynamite left crust");
            });
            pilot.leave();
            helper.succeed();
        });
    }

    /** In any other layer a bore is no wound of theirs, however fresh. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 900)
    public void aBoreInTheLayerAboveIsNotTheirs(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = new BlockPos(X - 2, CampaignBands.LAYER_5.maxY() - 100, Z - 2);
        PodEntity[] pod = {null};
        int[] bored = {0};
        MockPlayer pilot = MockPlayers.join(helper, "scab-lattice");
        FarChunks.awaitEntityTicking(helper, level, at, () -> {
            RoomCarver.carve(level, at.offset(-3, -10, -3), at.offset(6, 8, 6), LayerBlocks.SCORIA.defaultBlockState());
            RoomCarver.carve(level, at, at.offset(3, 5, 3), Blocks.AIR.defaultBlockState());
            pod[0] = pod(level, PodRegistry.HAULER, at, 0);
            pod[0].setNoGravity(false);
            level.addFreshEntity(pod[0]);
            pilot.teleportTo(level, pod[0].position(), 0f, 0f);
            expect(helper, pilot.player().startRiding(pod[0]), "the pilot could not board");
            pilot.setInput(Inputs.SPRINT);
        });
        TestTicks.each(helper, () -> {
            if (pod[0] == null || pod[0].getY() > at.getY() - 2) {
                return;
            }
            bored[0] = FreshBores.of(level, pod[0].getUUID()).size();
            pilot.leave();
            pod[0].discard();
            expect(helper, bored[0] == 0, "%s rows of layer 5 count as theirs", bored[0]);
            helper.succeed();
        });
    }

    /**
     * A chunk saved and read back, as by a restart: a row that was half shut with an item in it stays as it was, from
     * the tick its blocks are there and before the item is, and the crust still cools and crumbles.
     */
    @GameTest(
            environment = CampaignEnvironments.D,
            dimension = SAMPLE,
            maxTicks = 2 * FarChunks.AWAIT_BUDGET_TICKS + 5000)
    public void crustAndWhatLiesInItOutliveAReload(GameTestHelper helper) {
        ScabTuning.Crust tuning = ScabTuning.DEFAULT.crust();
        ServerLevel level = helper.getLevel();
        BlockPos shaft = new BlockPos(X + STEP * 13 - 2, FLOOR, Z - 2);
        ChunkPos chunk = ChunkPos.containing(shaft);
        BlockPos shut = shaft.above(ROW);
        BlockPos open = shaft.offset(3, ROW + 1, 3);
        // When the item was there again, and when the crust was seen cold.
        long[] at = {0, 0};
        UnloadedChunk.cycle(
                helper,
                level,
                shaft,
                new UnloadedChunk.Stages(
                        () -> {
                            RoomCarver.carve(
                                    level,
                                    shaft.offset(-3, -3, -3),
                                    shaft.offset(6, DEEP, 6),
                                    LayerBlocks.SCORIA.defaultBlockState());
                            RoomCarver.carve(
                                    level, shaft, shaft.offset(3, DEEP - 1, 3), Blocks.AIR.defaultBlockState());
                            close(level, row(level, shaft, ROW));
                            Row half = row(level, shaft, ROW + 1);
                            for (int n = 0; n < 8; n++) {
                                expect(helper, ScabCrust.layNext(level, half).isPresent(), "cell %s was not laid", n);
                            }
                            Vec3 in = Vec3.atBottomCenterOf(open);
                            ItemEntity item = new ItemEntity(level, in.x, in.y, in.z, new ItemStack(Items.STICK));
                            item.setDeltaMovement(Vec3.ZERO);
                            level.addFreshEntity(item);
                            expectRefused(helper, level, half, Refusal.OCCUPIED, "before the save");
                        },
                        () -> {},
                        () -> {
                            if (!level.getChunkSource().hasChunk(chunk.x(), chunk.z())) {
                                return false;
                            }
                            long now = level.getGameTime();
                            boolean crust = level.getBlockState(shut).is(ScabCrust.BLOCK);
                            if (at[0] == 0) {
                                Optional<Refusal> why = ScabCrust.refusal(level, row(level, shaft, ROW + 1));
                                expect(helper, why.isPresent(), "a row with an item in it may close after a load");
                                if (why.get() == Refusal.OCCUPIED) {
                                    at[0] = now;
                                    expect(helper, level.getBlockState(open).isAir(), "crust lies on the item");
                                    expect(helper, crust, "the crust was lost");
                                }
                                return false;
                            }
                            if (crust && !level.getBlockState(shut).getValue(ScabCrustBlock.FRESH) && at[1] == 0) {
                                at[1] = now;
                            }
                            return !crust;
                        },
                        () -> "item seen %s, cold %s, now %s".formatted(at[0], at[1], level.getBlockState(shut)),
                        () -> {
                            expect(helper, at[1] > 0, "it was gone without having been cold");
                            long took = level.getGameTime() - at[1];
                            expect(
                                    helper,
                                    Math.abs(took - tuning.crumbleTicks()) <= 3,
                                    "it was gone %s ticks after it was cold",
                                    took);
                        }));
    }

    /** Whoever may have to come up through a row is asked, crewed or parked, in the shaft or off it. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void everyPodBelowKeepsItsWayUp(GameTestHelper helper) {
        shaft(helper, 19, (level, shaft) -> {
            RoomCarver.carve(level, shaft.offset(4, 0, 0), shaft.offset(6, 2, 3), Blocks.AIR.defaultBlockState());
            RoomCarver.carve(level, shaft.offset(-3, 0, 0), shaft.offset(-1, 2, 3), Blocks.AIR.defaultBlockState());
            Row row = row(level, shaft, ROW);
            PodEntity drawn = pod(level, PodRegistry.HAULER, shaft, ROW + 13);
            with(level, drawn, () -> {
                expectOpen(helper, level, row, "the pod they came for over it, alone");
                // Two pods in one shaft, and one parked and empty.
                expectKept(helper, level, row, shaft, new Vec3(2, 0, 2), Refusal.TANK, "a pod under it");
                // A branch to each side.
                expectKept(helper, level, row, shaft, new Vec3(6, 0, 2), Refusal.TANK, "a pod in the east branch");
                expectKept(helper, level, row, shaft, new Vec3(-2, 0, 2), Refusal.TANK, "a pod in the west branch");
                // Another shaft: they cannot tell it from a branch.
                expectKept(helper, level, row, shaft, new Vec3(30, 0, 2), Refusal.TANK, "a pod in a shaft beside it");
                // A tug on its way down to a wreck, far over the row.
                drawn.setPos(shaft.getX() + 2, shaft.getY() + 100, shaft.getZ() + 2);
                PodEntity tug = pod(level, PodRegistry.TUG, shaft, 60);
                with(level, tug, () -> expectRefused(helper, level, row, Refusal.POD, "a tug over it"));
            });
            helper.succeed();
        });
    }

    /**
     * On a full tank the Mole at {@code at} has nothing against {@code row}, and on what gets it home without a row it
     * has. Stranded as it is, with nobody aboard, it says nothing; with a pilot it does.
     */
    private static void expectKept(
            GameTestHelper helper, ServerLevel level, Row row, BlockPos shaft, Vec3 at, Refusal why, String what) {
        PodEntity mole = pod(level, PodRegistry.POD, shaft, 0);
        mole.setPos(Vec3.atLowerCornerOf(shaft).add(at));
        with(level, mole, () -> {
            expectOpen(helper, level, row, what + " on a full tank");
            fuelFor(mole, 0, Math.abs(at.x - 2));
            expectRefused(helper, level, row, why, what + " that just gets home");
            mole.setFuel(0f);
            expectOpen(helper, level, row, what + " on an empty tank, parked");
            MockPlayer pilot = MockPlayers.join(helper, "scab-kept-" + (int) at.x);
            pilot.teleportTo(level, mole.position(), 0f, 0f);
            expect(helper, pilot.player().startRiding(mole), "the pilot could not board");
            expectRefused(helper, level, row, why, what + " on an empty tank, crewed");
            pilot.player().stopRiding();
            pilot.teleportTo(level, mole.position().add(15, 0, 0), 0f, 0f);
            expectRefused(helper, level, row, why, what + " with its pilot 15 blocks off");
            pilot.teleportTo(level, mole.position().add(17, 0, 0), 0f, 0f);
            expectOpen(helper, level, row, what + " with its pilot 17 blocks off");
            pilot.leave();
        });
    }

    /** Fills {@code pod}'s tank with what it needs for {@code rows}, a drive and the climb, and no more. */
    private static void fuelFor(PodEntity pod, int rows, double drive) {
        double climb = CampaignBands.LAYER_6.maxY() + 1 - pod.getY();
        float fuel = 0;
        pod.setFuel(fuel);
        while (!PodCrustPush.tankLasts(pod, rows, drive, climb)) {
            fuel += 0.05f;
            pod.setFuel(fuel);
        }
    }

    /** One far down is asked too, and so is one beside a row whose middle is over the row's; one over it is not. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void howFarDownAPodIsAsked(GameTestHelper helper) {
        shaft(helper, 23, (level, shaft) -> {
            Row row = row(level, shaft, ROW);
            int far = FLOOR - CampaignBands.LAYER_6.minY() - 8;
            expect(helper, far > ScabTuning.DEFAULT.place().boreBlocks(), "only %s blocks lie under the shaft", far);
            expectKept(helper, level, row, shaft, new Vec3(2, -far, 2), Refusal.TANK, "a pod far down");
            PodEntity mole = pod(level, PodRegistry.POD, shaft, ROW);
            mole.setPos(shaft.getX() + 12, shaft.getY() + ROW, shaft.getZ() + 2);
            with(level, mole, () -> {
                fuelFor(mole, 0, 10);
                expectRefused(helper, level, row, Refusal.TANK, "a pod level with it");
                mole.setPos(mole.position().add(0, 1, 0));
                expectOpen(helper, level, row, "a pod wholly over it");
            });
            helper.succeed();
        });
    }

    /** A wreck keeps no way up, and still counts for a row between two pods. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aWreckWardsNoShaft(GameTestHelper helper) {
        shaft(helper, 24, (level, shaft) -> {
            PodEntity wreck = pod(level, PodRegistry.POD, shaft, 0);
            with(level, wreck, () -> {
                Row row = row(level, shaft, 10);
                fuelFor(wreck, 0, 0);
                expectRefused(helper, level, row, Refusal.TANK, "a parked pod");
                wreck.setAttached(WreckRegistry.STATE, Versioned.of(WreckState.WRECKED));
                expectOpen(helper, level, row, "the same as a wreck");
                with(
                        level,
                        pod(level, PodRegistry.HAULER, shaft, 29),
                        () -> expectRefused(helper, level, row, Refusal.POD, "a wreck under it and a pod over it"));
            });
            helper.succeed();
        });
    }

    /** For a row along a tunnel nobody knows how far the shaft is, and the tank has to last the longest drive. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aTunnelsRowCountsTheLongestDrive(GameTestHelper helper) {
        shaft(helper, 25, (level, shaft) -> {
            PodEntity mole = pod(level, PodRegistry.POD, shaft, 0);
            mole.setPos(shaft.getX() + 40, shaft.getY(), shaft.getZ() + 2);
            Row row = tunnel(level, shaft, 30);
            fuelFor(mole, 1, 0);
            expectWayHome(helper, level, mole, row, Optional.of(Refusal.TANK), "the row and the climb");
            fuelFor(mole, 1, ScabTuning.DEFAULT.place().sameBore());
            expectWayHome(helper, level, mole, row, Optional.empty(), "the row, the climb and 64 blocks");
            helper.succeed();
        });
    }

    /** A pod in a branch is one of the two that a row keeps farther off, too. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aPodInABranchCountsForBetweenTwo(GameTestHelper helper) {
        shaft(helper, 20, (level, shaft) -> {
            RoomCarver.carve(level, shaft.offset(4, 0, 0), shaft.offset(6, 2, 3), Blocks.AIR.defaultBlockState());
            Row row = row(level, shaft, 10);
            PodEntity mole = pod(level, PodRegistry.POD, shaft, 0);
            mole.setPos(shaft.getX() + 6, shaft.getY(), shaft.getZ() + 2);
            with(level, mole, () -> {
                expectOpen(helper, level, row, "one pod in a branch");
                with(level, pod(level, PodRegistry.HAULER, shaft, 29), () -> {
                    expectRefused(helper, level, row, Refusal.POD, "7 over one and 18 under the other");
                    expectOpen(helper, level, row(level, shaft, 16), "12 or more off both");
                });
            });
            helper.succeed();
        });
    }

    /** Rows that nobody remembers, as after a restart, are counted from the blocks: in the shaft and in the branch. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void oldRowsCountAfterARestart(GameTestHelper helper) {
        shaft(helper, 21, (level, shaft) -> {
            RoomCarver.carve(level, shaft.offset(4, 0, 0), shaft.offset(8, 3, 3), Blocks.AIR.defaultBlockState());
            PodEntity pod = pod(level, PodRegistry.HAULER, shaft, 0);
            pod.setPos(shaft.getX() + 7, shaft.getY(), shaft.getZ() + 2);
            Row next = row(level, shaft, ROW);
            for (int n = 0; n < 3; n++) {
                close(level, row(level, shaft, ROW + 1 + n));
            }
            close(level, tunnel(level, shaft, 4));
            expectWayHome(helper, level, pod, next, Optional.empty(), "four old rows");
            close(level, row(level, shaft, ROW + 4));
            expectWayHome(helper, level, pod, next, Optional.of(Refusal.ENOUGH), "five old rows");
            helper.succeed();
        });
    }

    /** The drive back to the shaft is part of the way home. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void theDriveToTheShaftCounts(GameTestHelper helper) {
        shaft(helper, 22, (level, shaft) -> {
            PodEntity mole = pod(level, PodRegistry.POD, shaft, 0);
            fuelFor(mole, 1, 0);
            Row row = row(level, shaft, ROW);
            expectWayHome(helper, level, mole, row, Optional.empty(), "just enough at the foot of the shaft");
            mole.setPos(shaft.getX() + 40, shaft.getY(), shaft.getZ() + 2);
            expectWayHome(helper, level, mole, row, Optional.of(Refusal.TANK), "the same 38 blocks off");
            helper.succeed();
        });
    }

    /** A pod that is off in a tunnel by now still has to come home this way, on what is in its tank. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aPodInASideTunnelCountsToo(GameTestHelper helper) {
        shaft(helper, 14, (level, shaft) -> {
            RoomCarver.carve(level, shaft.offset(4, 0, 0), shaft.offset(6, 2, 3), Blocks.AIR.defaultBlockState());
            PodEntity mole = pod(level, PodRegistry.POD, shaft, 0);
            mole.setPos(shaft.getX() + 6, shaft.getY(), shaft.getZ() + 2);
            with(level, mole, () -> {
                Row row = row(level, shaft, ROW);
                expectWayHome(helper, level, mole, row, Optional.empty(), "a full tank");
                fuelFor(mole, 0, 4);
                expectRefused(helper, level, row, Refusal.TANK, "the pod in the tunnel");
                expectWayHome(helper, level, mole, row, Optional.of(Refusal.TANK), "the climb and nothing for the row");
            });
            helper.succeed();
        });
    }

    /** Five rows are the most on a way home that turns a corner too. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void rowsRoundACornerCountTogether(GameTestHelper helper) {
        shaft(helper, 15, (level, shaft) -> {
            RoomCarver.carve(level, shaft.offset(4, 0, 0), shaft.offset(6, 3, 3), Blocks.AIR.defaultBlockState());
            PodEntity pod = pod(level, PodRegistry.HAULER, shaft, 0);
            for (int n = 0; n < 5; n++) {
                Row row = n < 3 ? row(level, shaft, ROW + n) : tunnel(level, shaft, n + 1);
                expectWayHome(helper, level, pod, row, Optional.empty(), "row " + n);
                while (ScabCrust.layNext(level, row).isPresent()) {
                    // on to the next cell
                }
            }
            expectWayHome(helper, level, pod, row(level, shaft, ROW + 3), Optional.of(Refusal.ENOUGH), "a sixth");
            helper.succeed();
        });
    }

    /** The row of a tunnel that runs east from the shaft's foot, {@code out} blocks along. */
    private static Row tunnel(ServerLevel level, BlockPos shaft, int out) {
        List<BlockPos> cells = new ArrayList<>();
        BlockPos.betweenClosed(shaft.offset(out, 0, 0), shaft.offset(out, 3, 3))
                .forEach(cell -> cells.add(cell.immutable()));
        return new Row(Direction.Axis.X, cells, level.getGameTime());
    }

    private static void expectWayHome(
            GameTestHelper helper, ServerLevel level, PodEntity pod, Row row, Optional<Refusal> why, String what) {
        Optional<Refusal> found = ScabCrust.wayHome(level, pod, row);
        expect(helper, found.equals(why), "%s: %s, not %s", what, found, why);
    }

    /** What holds back still lava gives it back: when it crumbles, by a hand and by a blast. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 5000)
    public void aStoppedLeakRunsAgain(GameTestHelper helper) {
        ScabTuning.Crust tuning = ScabTuning.DEFAULT.crust();
        BlockState plug = ScabCrust.BLOCK.defaultBlockState().setValue(ScabCrustBlock.PLUG, true);
        BlockPos[] waits = {null};
        long[] laid = {0};
        shaft(helper, 16, (level, shaft) -> {
            // Each in solid rock, so that nothing runs out of it.
            BlockPos dug = shaft.offset(-2, 4, 1);
            BlockPos blown = shaft.offset(-2, 12, 1);
            waits[0] = shaft.offset(-2, 20, 1);
            List.of(dug, blown, waits[0]).forEach(cell -> level.setBlockAndUpdate(cell, plug));
            laid[0] = level.getGameTime();
            MockPlayer person = MockPlayers.join(helper, "scab-plumber");
            person.player().setGameMode(GameType.SURVIVAL);
            person.teleportTo(level, Vec3.atBottomCenterOf(dug.offset(2, 0, 0)), 0f, 0f);
            expect(helper, person.player().gameMode.destroyBlock(dug), "a hand did not break it");
            expectSource(helper, level, dug, "a hand");
            person.leave();
            PodCharge.burn(
                    level,
                    PodCharge.fuse(
                            PodCharge.Kind.CUBE, ChargeSite.cube(blown, 1), 0, RepairTuning.DEFAULT, Optional.empty()),
                    (pod, damage) -> 0f);
            expectSource(helper, level, blown, "a blast");
        });
        TestTicks.each(helper, () -> {
            ServerLevel level = helper.getLevel();
            if (waits[0] == null || level.getBlockState(waits[0]).is(ScabCrust.BLOCK)) {
                return;
            }
            expectSource(helper, level, waits[0], "its own time");
            long due = (long) tuning.coolTicks() + tuning.crumbleTicks();
            expect(helper, level.getGameTime() - laid[0] >= due, "it was gone too soon");
            helper.succeed();
        });
    }

    private static void expectSource(GameTestHelper helper, ServerLevel level, BlockPos cell, String what) {
        expect(
                helper,
                level.getBlockState(cell).is(Blocks.LAVA)
                        && level.getFluidState(cell).isSource(),
                "%s left %s",
                what,
                level.getBlockState(cell));
    }

    /** A leak is lava that runs in from beside, and it is left to whoever lined it or stands in it. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void someLeaksAreLeft(GameTestHelper helper) {
        shaft(helper, 17, (level, shaft) -> {
            Row row = row(level, shaft, ROW);
            BlockPos source = shaft.offset(-1, ROW, 1);
            BlockState runs = Fluids.FLOWING_LAVA.getFlowing(7, false).createLegacyBlock();
            level.setBlock(source, Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
            expectLeak(helper, level, row, Optional.empty(), "none has run in");
            level.setBlock(source.east(), runs, Block.UPDATE_CLIENTS);
            expectLeak(helper, level, row, Optional.of(source), "a source beside it");
            Vec3 in = Vec3.atBottomCenterOf(source);
            with(
                    level,
                    new ItemEntity(level, in.x, in.y, in.z, new ItemStack(Items.NETHERITE_INGOT)),
                    () -> expectLeak(helper, level, row, Optional.empty(), "an item in it"));
            BlockPos near = source.below(2);
            level.setBlockAndUpdate(near, SlagBrick.BLOCK.defaultBlockState());
            expectLeak(helper, level, row, Optional.empty(), "slag brick by it");
            level.setBlockAndUpdate(near, LayerBlocks.SCORIA.defaultBlockState());
            level.setBlock(source, LayerBlocks.SCORIA.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(source.offset(1, -1, 0), Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
            expectLeak(helper, level, row, Optional.empty(), "lava under it");
            RoomCarver.carve(level, shaft, shaft.offset(3, DEEP - 1, 3), Blocks.AIR.defaultBlockState());
            helper.succeed();
        });
    }

    private static void expectLeak(
            GameTestHelper helper, ServerLevel level, Row row, Optional<BlockPos> leak, String what) {
        Optional<BlockPos> found = ScabCrust.leak(level, row);
        expect(helper, found.equals(leak), "%s: %s, not %s", what, found, leak);
    }

    /** What the readout says of a lid: the way, the blocks, the rows that shut the bore, and how many are hot. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aLidIsReadFromTheBlocks(GameTestHelper helper) {
        shaft(helper, 18, (level, shaft) -> {
            PodEntity pod = pod(level, PodRegistry.HAULER, shaft, 0);
            int over = ROW - pod.chassis().boreHeight();
            expectLid(helper, pod, Optional.empty(), "an open shaft");
            close(level, row(level, shaft, ROW));
            BlockState cold = ScabCrust.BLOCK.defaultBlockState().setValue(ScabCrustBlock.FRESH, false);
            // One cell of a row shuts it as well.
            level.setBlock(shaft.above(ROW + 1), cold, Block.UPDATE_CLIENTS);
            expectLid(helper, pod, Optional.of(new ScabLid(Direction.UP, over, 2, 1)), "a hot row and a cold one");
            // Over a roof it is another bore's.
            level.setBlock(shaft.above(ROW + 3), LayerBlocks.SCORIA.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(shaft.above(ROW + 5), cold, Block.UPDATE_CLIENTS);
            expectLid(helper, pod, Optional.of(new ScabLid(Direction.UP, over, 2, 1)), "crust over a roof");
            row(level, shaft, ROW).cells().forEach(cell -> level.setBlock(cell, cold, Block.UPDATE_CLIENTS));
            expectLid(helper, pod, Optional.of(new ScabLid(Direction.UP, over, 2, 0)), "two cold rows");
            RoomCarver.carve(level, shaft, shaft.offset(3, DEEP - 1, 3), Blocks.AIR.defaultBlockState());
            RoomCarver.carve(
                    level, shaft.offset(4, -1, -1), shaft.offset(8, 5, 4), LayerBlocks.SCORIA.defaultBlockState());
            RoomCarver.carve(level, shaft.offset(4, 0, 0), shaft.offset(8, 3, 3), Blocks.AIR.defaultBlockState());
            close(level, tunnel(level, shaft, 4));
            expectLid(helper, pod, Optional.empty(), "crust in a tunnel off an open shaft");
            pod.setPos(shaft.getX() + 7, shaft.getY(), shaft.getZ() + 2);
            expectLid(helper, pod, Optional.of(new ScabLid(Direction.WEST, 0, 1, 1)), "a pod in that tunnel");
            helper.succeed();
        });
    }

    private static void expectLid(GameTestHelper helper, PodEntity pod, Optional<ScabLid> lid, String what) {
        Optional<ScabLid> read = ScabLid.over(pod);
        expect(helper, read.equals(lid), "%s: %s, not %s", what, read, lid);
    }

    /** Fresh, then cold, then gone, with nobody there to see to it. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 5000)
    public void crustCoolsAndCrumbles(GameTestHelper helper) {
        ScabTuning.Crust tuning = ScabTuning.DEFAULT.crust();
        BlockPos[] cell = {null};
        long[] laid = {0, 0};
        shaft(helper, 6, (level, shaft) -> {
            cell[0] = ScabCrust.layNext(level, row(level, shaft, ROW)).orElseThrow();
            laid[0] = level.getGameTime();
        });
        TestTicks.each(helper, () -> {
            if (cell[0] == null) {
                return;
            }
            BlockState state = helper.getLevel().getBlockState(cell[0]);
            long age = helper.getLevel().getGameTime() - laid[0];
            if (laid[1] == 0 && state.is(ScabCrust.BLOCK) && !state.getValue(ScabCrustBlock.FRESH)) {
                laid[1] = age;
                expect(helper, Math.abs(age - tuning.coolTicks()) <= 2, "it was cold after %s ticks", age);
            } else if (state.isAir()) {
                int due = tuning.coolTicks() + tuning.crumbleTicks();
                expect(helper, laid[1] > 0 && Math.abs(age - due) <= 3, "it was gone after %s ticks", age);
                helper.succeed();
            }
        });
    }

    /** A person needs no tool, and a blast clears it. It is not rock, which no hand digs at that depth. */
    @GameTest
    public void aBareHandOpensIt(GameTestHelper helper) {
        MockPlayer person = MockPlayers.join(helper, "scab-hand");
        BlockState crust = ScabCrust.BLOCK.defaultBlockState();
        // In the air a hand digs five times as slowly.
        person.player().setOnGround(true);
        float each = crust.getDestroyProgress(person.player(), helper.getLevel(), helper.absolutePos(BlockPos.ZERO));
        expect(helper, each > 0f && 1f / each <= 80, "a bare hand takes %s ticks", 1f / each);
        expect(helper, !crust.requiresCorrectToolForDrops(), "crust asks for a tool");
        expect(
                helper,
                crust.getPistonPushReaction() == PushReaction.IMMOVEABLE,
                "a piston moves crust, and what a plug holds back with it");
        expect(helper, crust.is(HazardBlocks.BLASTABLE), "a blast leaves crust");
        expect(helper, !crust.is(HazardBlocks.NATURAL_ROCK), "crust counts as rock, which no hand digs down there");
        helper.succeed();
    }

    private static PodEntity pod(ServerLevel level, EntityType<PodEntity> type, BlockPos shaft, int up) {
        PodEntity pod = TestEntities.create(type, level);
        pod.setPos(shaft.getX() + 2, shaft.getY() + up, shaft.getZ() + 2);
        pod.setNoGravity(true);
        pod.setFuel(100f);
        return pod;
    }

    private static void with(ServerLevel level, Entity entity, Runnable check) {
        level.addFreshEntity(entity);
        try {
            check.run();
        } finally {
            entity.discard();
        }
    }

    /** An outpost of anybody's keeps crust out. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void anOutpostKeepsItOut(GameTestHelper helper) {
        shaft(helper, 7, (level, shaft) -> {
            Row row = row(level, shaft, ROW);
            expectOpen(helper, level, row, "before the outpost");
            TestOutposts.record(
                    level.getServer(),
                    new OutpostData.Outpost(
                            new CharterId(UUID.randomUUID()),
                            6,
                            level.dimension(),
                            row.cells().getFirst()));
            expectRefused(helper, level, row, Refusal.OUTPOST, "an outpost");
            helper.succeed();
        });
    }
}
