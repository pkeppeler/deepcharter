package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.scab.FreshBores;
import io.github.pkeppeler.deepcharter.creature.scab.FreshBores.Row;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrust;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrust.Refusal;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrustBlock;
import io.github.pkeppeler.deepcharter.creature.scab.ScabTuning;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.outpost.TestOutposts;
import io.github.pkeppeler.deepcharter.pad.PadRegistry;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the Scabs' crust (#931): what it does by itself, and where it may and may not close a bore. Each
 * test has a block of scoria in layer 6 with a shaft of a Hauler's width in it.
 */
public class ScabCrustTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int X = 36200;
    private static final int Z = 36200;
    private static final int STEP = 48;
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
        FarChunks.awaitEntityTicking(helper, level, shaft, () -> {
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

    /** A person needs no tool, at any depth, and a blast clears it. It is not rock, so no rule of the rock's holds it. */
    @GameTest
    public void aBareHandOpensIt(GameTestHelper helper) {
        MockPlayer person = MockPlayers.join(helper, "scab-hand");
        BlockState crust = ScabCrust.BLOCK.defaultBlockState();
        // In the air a hand digs five times as slowly.
        person.player().setOnGround(true);
        float each = crust.getDestroyProgress(person.player(), helper.getLevel(), helper.absolutePos(BlockPos.ZERO));
        expect(helper, each > 0f && 1f / each <= 80, "a bare hand takes %s ticks", 1f / each);
        expect(helper, !crust.requiresCorrectToolForDrops(), "crust asks for a tool");
        expect(helper, crust.is(HazardBlocks.BLASTABLE), "a blast leaves crust");
        expect(helper, !crust.is(HazardBlocks.NATURAL_ROCK), "crust counts as rock, which no hand digs down there");
        helper.succeed();
    }

    private static PodEntity pod(ServerLevel level, EntityType<PodEntity> type, BlockPos shaft, int up) {
        PodEntity pod = TestEntities.create(type, level);
        pod.setPos(shaft.getX() + 2, shaft.getY() + up, shaft.getZ() + 2);
        pod.setNoGravity(true);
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
