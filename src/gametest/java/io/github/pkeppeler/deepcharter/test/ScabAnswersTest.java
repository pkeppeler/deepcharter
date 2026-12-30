package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.DEEP;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.DRAW;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.MAX_TICKS;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.OLD;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.drill;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.expectTold;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.oldShaft;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.said;

import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.DrifterAlarm;
import io.github.pkeppeler.deepcharter.creature.DrifterTuning;
import io.github.pkeppeler.deepcharter.creature.scab.Scab;
import io.github.pkeppeler.deepcharter.creature.scab.Scabs;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.ore.SlagBrickBlock;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.CrackProbe;
import io.github.pkeppeler.deepcharter.pod.LiningStrainTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RingPosts;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScabDrills;
import io.github.pkeppeler.deepcharter.test.support.ScabDrills.Stage;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for what a crew does about the Scabs (#931): bricks round a mouth, a flare, a kill that rings the
 * alarm; and a brick that cracks meanwhile ({@link ScabDrills}).
 */
public class ScabAnswersTest {
    private static final String MOUTHS = "deepcharter-test:scabs_mouths";
    private static final String ALARM = "deepcharter-test:scabs_alarm";

    /** One press of the lining key where a bore is to go lays four bricks, one a side, and nobody comes to it. */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void theLiningKeyLinesTheMouth(GameTestHelper helper) {
        int[] began = {0};
        drill(helper, 25, true, (stage, ticks) -> {
            PodEntity pod = stage.pod();
            if (began[0] == 0) {
                stage.pilot().setInput(Input.EMPTY);
                if (ticks == 0) {
                    PodLining.modify(pod, state -> LiningStocks.state(0, 10, 0, false, false));
                }
                if (ticks == 20) {
                    expect(helper, PodLining.mouth(pod).cells().size() == 4, "%s are due", PodLining.mouth(pod));
                    PodLining.toggle(stage.pilot().player());
                    expect(helper, PodLining.working(pod), "the press started nothing");
                }
                if (ticks > 20 && !PodLining.working(pod)) {
                    expectMouthLined(helper, stage, 6);
                    expectTold(helper, stage, "deepcharter.pod.lining.mouth");
                    stage.pilot().setInput(Inputs.SPRINT);
                    began[0] = ticks;
                }
                expect(helper, ticks < 200, "the lining did not end");
                return false;
            }
            expect(helper, stage.scabs().isEmpty(), "a pair came to a lined mouth");
            return ticks - began[0] > 900;
        });
    }

    /** Where a ring waits as well, as beside a post that lets no pod by, the line says that a press more lays it. */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void aMouthBeforeARingSaysSo(GameTestHelper helper) {
        drill(helper, 40, false, (stage, ticks) -> {
            if (ticks == 0) {
                stage.pilot().setInput(Input.EMPTY);
                RingPosts.stand(stage.pod(), LayerBlocks.SCORIA.defaultBlockState());
                PodLining.modify(stage.pod(), state -> LiningStocks.state(0, 10, 0, false, false));
            }
            if (ticks == 20) {
                PodLining.toggle(stage.pilot().player());
            }
            if (ticks < 80) {
                return false;
            }
            expectMouthLined(helper, stage, 6);
            expectTold(helper, stage, "deepcharter.pod.lining.mouth_ring");
            return true;
        });
    }

    /** One trouble at a time (#2732): while a brick beside the pod cracks none sets out, but not for good. */
    @GameTest(environment = ALARM, maxTicks = MAX_TICKS)
    public void aCrackHoldsThemOffForAWhile(GameTestHelper helper) {
        BlockPos[] brick = {null};
        int alone = 2 * DRAW.warmTicks() + DRAW.checkTicks();
        drill(helper, 26, true, (stage, ticks) -> {
            // The crack keeps up with the pod, which would leave a real one behind.
            ServerLevel level = stage.level();
            if (brick[0] != null) {
                level.setBlock(brick[0], LayerBlocks.SCORIA.defaultBlockState(), Block.UPDATE_CLIENTS);
                level.setBlock(brick[0].west(), LayerBlocks.SCORIA.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            brick[0] = BlockPos.containing(
                    stage.shaft().getX() - 1,
                    stage.pod().getY() + 1,
                    stage.shaft().getZ() + 1);
            BlockState cracked =
                    SlagBrick.BLOCK.defaultBlockState().setValue(SlagBrickBlock.CRACK, SlagBrickBlock.HAIRLINE);
            level.setBlock(brick[0], cracked, Block.UPDATE_CLIENTS);
            level.setBlock(brick[0].west(), Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
            boolean old = ticks > alone;
            CrackProbe.crack(stage.pod(), brick[0], old ? LiningStrainTuning.DEFAULT.aloneTicks() : 0);
            if (!old) {
                expect(helper, stage.scabs().isEmpty(), "a pair came to a crew with a crack after %s ticks", ticks);
            }
            expect(helper, ticks < alone + 3 * DRAW.checkTicks(), "an old crack holds them off: %s", stage.state());
            return old && Scabs.outFor(stage.pod());
        });
    }

    /**
     * The key leaves off the brick that would lie over a crew below, and says so: the other three are laid, a second
     * press lays no more, and the crew flies out.
     */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void aMouthLeavesACrewItsWayOut(GameTestHelper helper) {
        MockPlayer below = MockPlayers.join(helper, "scab-below");
        PodEntity deep = TestEntities.create(PodRegistry.HAULER, TestLayers.level(helper, 6));
        drill(helper, 27, false, (stage, ticks) -> {
            BlockPos shaft = stage.shaft().offset(4, 0, 0);
            if (ticks == 0) {
                stage.pilot().setInput(Input.EMPTY);
                PodLining.modify(stage.pod(), state -> LiningStocks.state(0, 10, 0, false, false));
                RoomCarver.carve(
                        stage.level(),
                        shaft.offset(0, -OLD, 0),
                        shaft.offset(3, -1, 3),
                        Blocks.AIR.defaultBlockState());
                deep.setPos(shaft.getX() + 2, shaft.getY() - OLD, shaft.getZ() + 2);
                deep.setFuel(100f);
                stage.level().addFreshEntity(deep);
                below.teleportTo(stage.level(), deep.position(), 0f, 0f);
                expect(helper, below.player().startRiding(deep), "the crew below could not board");
            }
            if (ticks == 20 || ticks == 80) {
                PodLining.toggle(stage.pilot().player());
            }
            if (ticks == 100) {
                int bricks = 0;
                for (BlockPos cell : BlockPos.betweenClosed(
                        stage.shaft().offset(-1, 0, -1), stage.shaft().offset(8, 3, 4))) {
                    boolean brick = stage.level().getBlockState(cell).is(SlagBrick.BLOCK);
                    bricks += brick ? 1 : 0;
                    expect(helper, !brick || cell.getX() < shaft.getX(), "a brick lies over the crew at %s", cell);
                }
                expect(helper, bricks == 3, "%s bricks were laid", bricks);
                stage.pilot().readSent();
                long told = said(stage.pilot().actionBarMessages(), "deepcharter.pod.lining.mouth_left");
                expect(helper, told == 2, "the pilot was told %s times for two presses", told);
                below.setInput(Inputs.JUMP);
            }
            expect(helper, ticks < 400, "the crew below is still at %s", deep.position());
            if (deep.getY() < stage.shaft().getY() + 1) {
                return false;
            }
            below.leave();
            deep.discard();
            return true;
        });
    }

    /** With every side over a crew nothing is laid, and the key says why. */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void noBrickOverCrewsAllRound(GameTestHelper helper) {
        noBrickOverCrews(helper, 28, false);
    }

    /** So it does with one side a tunnel no higher than the pod: the crew's line asks for a move, the other does not. */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void aCrewComesBeforeATunnel(GameTestHelper helper) {
        noBrickOverCrews(helper, 41, true);
    }

    private static void noBrickOverCrews(GameTestHelper helper, int column, boolean tunnel) {
        List<MockPlayer> crew = List.of(
                MockPlayers.join(helper, "scab-below-east-" + column),
                MockPlayers.join(helper, "scab-below-west-" + column),
                MockPlayers.join(helper, "scab-below-south-" + column),
                MockPlayers.join(helper, "scab-below-north-" + column));
        List<BlockPos> asides =
                List.of(new BlockPos(4, 0, 0), new BlockPos(-4, 0, 0), new BlockPos(0, 0, 4), new BlockPos(0, 0, -4));
        List<PodEntity> pods = new ArrayList<>();
        drill(helper, column, false, (stage, ticks) -> {
            if (ticks == 0) {
                stage.pilot().setInput(Input.EMPTY);
                PodLining.modify(stage.pod(), state -> LiningStocks.state(0, 10, 0, false, false));
                for (int n = 0; n < crew.size(); n++) {
                    BlockPos low = stage.shaft().offset(asides.get(n)).below(OLD);
                    PodEntity pod = TestEntities.create(PodRegistry.HAULER, stage.level());
                    pod.setNoGravity(true);
                    pod.noPhysics = true;
                    pod.setPos(low.getX() + 2, low.getY(), low.getZ() + 2);
                    stage.level().addFreshEntity(pod);
                    crew.get(n).teleportTo(stage.level(), pod.position(), 0f, 0f);
                    expect(helper, crew.get(n).player().startRiding(pod), "a crew could not board");
                    pods.add(pod);
                }
            }
            if (ticks == 0 && tunnel) {
                stage.level().setBlockAndUpdate(stage.shaft().offset(-1, 4, 0), LayerBlocks.SCORIA.defaultBlockState());
            }
            if (ticks == 20) {
                PodLining.Mouth mouth = PodLining.mouth(stage.pod());
                int low = tunnel ? 1 : 0;
                expect(helper, mouth.overCrew() == 4 - low && mouth.inTunnel() == low, "%s is left off", mouth);
                PodLining.toggle(stage.pilot().player());
            }
            expect(helper, !PodLining.working(stage.pod()), "a brick is on its way over a crew");
            if (ticks < 40) {
                return false;
            }
            expect(helper, PodLining.of(stage.pod()).bricks() == 10, "a brick was laid over a crew");
            expectTold(helper, stage, "deepcharter.pod.lining.mouth_left");
            crew.forEach(MockPlayer::leave);
            pods.forEach(PodEntity::discard);
            return true;
        });
    }

    /**
     * No press walls a pilot in (ADR 0330): a side that a pod could leave by, and could not over a brick, gets none.
     * That is read side by side, for each chassis that is sold: a tunnel as high as the pod, one a row higher, a cave,
     * and a tunnel that is higher one way.
     */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void aMouthIsReadSideBySideInATunnel(GameTestHelper helper) {
        drill(helper, 35, false, (stage, ticks) -> {
            stage.pilot().setInput(Input.EMPTY);
            for (EntityType<PodEntity> type : List.of(
                    PodRegistry.POD,
                    PodRegistry.PROSPECTOR,
                    PodRegistry.BADGER,
                    PodRegistry.HAULER,
                    PodRegistry.CRAWLER)) {
                Chassis chassis = PodRegistry.chassisOf(type);
                int high = chassis.boreHeight();
                expectMouth(helper, stage, type, high, high, 0, 2);
                expectMouth(helper, stage, type, high + 1, high + 1, 2, 0);
                expectMouth(helper, stage, type, high, high + 1, 1, 1);
                BlockPos low = deepRoom(stage).offset(1, 0, 1);
                RoomCarver.carve(
                        stage.level(), low.offset(-1, 0, -1), low.offset(6, high, 6), Blocks.AIR.defaultBlockState());
                expectMouth(helper, stage, type, low.offset(1, 0, 1), 4, 0);
            }
            return true;
        });
    }

    /**
     * What is due round a pod of {@code type} in a tunnel that is {@code west} rows high one way and {@code east} the
     * other.
     */
    private static void expectMouth(
            GameTestHelper helper, Stage stage, EntityType<PodEntity> type, int west, int east, int due, int left) {
        BlockPos low = deepRoom(stage).offset(4, 0, 1);
        int width = PodRegistry.chassisOf(type).boreWidth();
        RoomCarver.carve(
                stage.level(),
                deepRoom(stage),
                deepRoom(stage).offset(12, 7, 8),
                LayerBlocks.SCORIA.defaultBlockState());
        RoomCarver.carve(
                stage.level(),
                low.offset(-3, 0, 0),
                low.offset(-1, west - 1, width - 1),
                Blocks.AIR.defaultBlockState());
        RoomCarver.carve(
                stage.level(), low, low.offset(width + 2, east - 1, width - 1), Blocks.AIR.defaultBlockState());
        expectMouth(helper, stage, type, low, due, left);
    }

    private static void expectMouth(
            GameTestHelper helper, Stage stage, EntityType<PodEntity> type, BlockPos low, int due, int left) {
        PodEntity pod = TestEntities.create(type, stage.level());
        double half = pod.chassis().boreWidth() / 2.0;
        pod.setPos(low.getX() + half, low.getY(), low.getZ() + half);
        pod.setOnGround(true);
        PodLining.Mouth mouth = PodLining.mouth(pod);
        expect(
                helper,
                mouth.cells().size() == due && mouth.inTunnel() == left && mouth.overCrew() == 0,
                "a %s has %s due, not %s bricks and %s left off",
                pod.chassis().id(),
                mouth,
                due,
                left);
        pod.discard();
    }

    /** Rock under the hall, wide enough for any chassis with a row of cells round it. */
    private static BlockPos deepRoom(Stage stage) {
        return stage.shaft().offset(0, -OLD, -3);
    }

    /** In a tunnel as high as the pod a press lays nothing ahead or behind and says so, and the pod backs out. */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void aMoleBacksOutOfATunnelAfterAPress(GameTestHelper helper) {
        backsOut(helper, PodRegistry.POD, 36, 0, Inputs.BACK, 0, "deepcharter.pod.lining.mouth_tunnel");
    }

    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void aCrawlerBacksOutOfATunnelAfterAPress(GameTestHelper helper) {
        backsOut(helper, PodRegistry.CRAWLER, 37, 0, Inputs.BACK, 0, "deepcharter.pod.lining.mouth_tunnel");
    }

    /** In one a row higher the bricks are there, and the pod passes over the one behind it. */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void aMoleBacksOutOverABrick(GameTestHelper helper) {
        backsOut(helper, PodRegistry.POD, 38, 1, Inputs.BACK_JUMP, 2, "deepcharter.pod.lining.mouth");
    }

    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void aCrawlerBacksOutOverABrick(GameTestHelper helper) {
        backsOut(helper, PodRegistry.CRAWLER, 39, 1, Inputs.BACK_JUMP, 2, "deepcharter.pod.lining.mouth");
    }

    /**
     * A press in a tunnel {@code spare} rows higher than a pod of {@code type}, which then leaves backward by {@code
     * out}: {@code bricks} are laid, and still lie there once it is 8 blocks away.
     */
    private static void backsOut(
            GameTestHelper helper,
            EntityType<PodEntity> type,
            int column,
            int spare,
            Input out,
            int bricks,
            String line) {
        Chassis chassis = PodRegistry.chassisOf(type);
        int edge = (4 - chassis.boreWidth()) / 2;
        drill(helper, type, column, ScabDrills.FLOOR, false, (stage, ticks) -> {
            ServerLevel level = stage.level();
            BlockPos low = stage.shaft().offset(edge, 0, edge);
            BlockPos high = low.offset(0, chassis.boreHeight() - 1 + spare, chassis.boreWidth() - 1);
            PodEntity pod = stage.pod();
            if (ticks == 0) {
                stage.pilot().setInput(Input.EMPTY);
                RoomCarver.carve(
                        level,
                        stage.shaft().offset(-1, 0, -2),
                        stage.shaft().offset(23, 5, 5),
                        LayerBlocks.SCORIA.defaultBlockState());
                RoomCarver.carve(level, low.west(), high.east(23), Blocks.AIR.defaultBlockState());
                pod.setPos(
                        low.getX() + chassis.boreWidth() / 2.0,
                        low.getY(),
                        stage.shaft().getZ() + 2);
                pod.setYRot(Direction.WEST.toYRot());
                PodLining.modify(pod, state -> LiningStocks.state(0, 10, 0, false, false));
            }
            if (ticks == 20) {
                PodLining.toggle(stage.pilot().player());
            }
            if (ticks < 80) {
                return false;
            }
            if (ticks == 80) {
                expect(helper, !PodLining.working(pod), "the lining did not end");
                expectTold(helper, stage, line);
                stage.pilot().setInput(out);
            }
            expect(helper, ticks < 400, "the pod is still at %s", pod.position());
            if (pod.getX() < stage.shaft().getX() + 12) {
                return false;
            }
            long laid = BlockPos.betweenClosedStream(low.west(), high.east(23))
                    .filter(cell -> level.getBlockState(cell).is(SlagBrick.BLOCK))
                    .count();
            expect(helper, laid == bricks, "%s bricks lie in the tunnel, not %s", laid, bricks);
            return true;
        });
    }

    /** A liner lays no mouth: a brick never crumbles, and would shut the shaft of a pod that dives beside this one. */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void aLinerLeavesTheNextShaftOpen(GameTestHelper helper) {
        drill(helper, 29, false, (stage, ticks) -> {
            if (ticks == 0) {
                fitLiner(stage);
                RoomCarver.carve(
                        stage.level(),
                        stage.shaft().offset(4, -DEEP + 8, 0),
                        stage.shaft().offset(7, -1, 3),
                        Blocks.AIR.defaultBlockState());
            }
            for (BlockPos cell : BlockPos.betweenClosed(
                    stage.shaft().offset(4, -DEEP + 8, 0), stage.shaft().offset(7, 0, 3))) {
                expect(
                        helper,
                        stage.level().getBlockState(cell).isAir(),
                        "%s lies in the next shaft at %s",
                        stage.level().getBlockState(cell),
                        cell);
            }
            return stage.shaft().getY() - stage.pod().getY() > 12;
        });
    }

    /** A pod with a liner that drills down in a tunnel of its own height, and comes up again, drives on along it. */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void aLinerLeavesTheTunnelOpen(GameTestHelper helper) {
        boolean[] back = {false};
        drill(helper, 30, false, (stage, ticks) -> {
            PodEntity pod = stage.pod();
            if (ticks == 0) {
                fitLiner(stage);
                RoomCarver.carve(
                        stage.level(),
                        stage.shaft().offset(-1, 0, -2),
                        stage.shaft().offset(23, 5, 5),
                        LayerBlocks.SCORIA.defaultBlockState());
                RoomCarver.carve(
                        stage.level(), stage.shaft(), stage.shaft().offset(20, 3, 3), Blocks.AIR.defaultBlockState());
                pod.setYRot(Direction.EAST.toYRot());
            }
            back[0] |= stage.shaft().getY() - pod.getY() >= 4;
            if (!back[0]) {
                return false;
            }
            boolean up = pod.getY() >= stage.shaft().getY() - 0.01;
            stage.pilot().setInput(up ? Inputs.FORWARD_JUMP : Inputs.JUMP);
            expect(helper, ticks < 1200, "it stopped at %s", pod.position());
            return pod.getX() > stage.shaft().getX() + 9;
        });
    }

    /** Four bricks round the mouth of an old shaft keep them out of it, corners and all. */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void fourBricksCloseAnOldShaft(GameTestHelper helper) {
        drill(helper, 31, true, (stage, ticks) -> {
            if (ticks < 20) {
                stage.pilot().setInput(Input.EMPTY);
                return false;
            }
            if (ticks == 20) {
                List<PodLining.Cell> mouth = PodLining.mouth(stage.pod()).cells();
                expect(helper, mouth.size() == 4, "%s bricks are due", mouth);
                mouth.forEach(cell -> stage.level().setBlockAndUpdate(cell.pos(), SlagBrick.BLOCK.defaultBlockState()));
                oldShaft(stage);
                stage.pilot().setInput(Inputs.SPRINT);
            }
            expect(helper, stage.scabs().isEmpty(), "a pair passed four bricks after %s ticks", ticks);
            return ticks > 1000;
        });
    }

    /** A flare by the mouth turns them back on their way, and none sets out while it burns; then they come again. */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void aFlareTurnsThemBack(GameTestHelper helper) {
        int[] came = {0};
        drill(helper, 32, true, (stage, ticks) -> {
            BlockPos flare = stage.shaft().offset(-1, 1, 6);
            if (came[0] == 0) {
                expect(helper, ticks < 1000, "none came: %s", stage.state());
                if (!stage.scabs().isEmpty()) {
                    came[0] = ticks;
                    burn(stage, flare);
                }
                return false;
            }
            int since = ticks - came[0];
            // As long as it takes the next pair to be drawn, and some.
            int burns = 2 * (DRAW.restTicks() + DRAW.warmTicks());
            if (since < burns) {
                expect(
                        helper,
                        since < 2 || !Scabs.outFor(stage.pod()),
                        "a pair is out by a flare after %s ticks",
                        since);
                expect(helper, stage.crust() == 0, "%s cells were laid by a flare", stage.crust());
            } else if (since == burns) {
                expectTold(helper, stage, "creature.deepcharter.scabs_lured");
                long lines = said(stage.pilot().actionBarMessages(), "creature.deepcharter.scabs_come");
                expect(helper, lines == 1, "they were announced %s times by a flare", lines);
                stage.level().removeBlock(flare, false);
            }
            expect(helper, since < burns + 300, "none came once the flare was out: %s", stage.state());
            return since > burns && Scabs.outFor(stage.pod());
        });
    }

    /** One by the pod does too, however far the mouth is. */
    @GameTest(environment = MOUTHS, maxTicks = MAX_TICKS)
    public void aFlareByThePodTurnsThemBack(GameTestHelper helper) {
        int[] came = {0};
        drill(helper, 33, true, (stage, ticks) -> {
            if (came[0] == 0) {
                expect(helper, ticks < 1000, "none came: %s", stage.state());
                // Far enough down that the mouth is not near the flare as well.
                double down = stage.shaft().getY() - stage.pod().getY();
                if (!stage.scabs().isEmpty() && down > DRAW.flareReach() + 4) {
                    expect(helper, Scabs.outFor(stage.pod()), "the pair left by itself");
                    came[0] = ticks;
                    BlockPos flare = BlockPos.containing(
                            stage.shaft().getX() - 1,
                            stage.pod().getY(),
                            stage.shaft().getZ() + 1);
                    burn(stage, flare);
                }
                return false;
            }
            expect(helper, ticks - came[0] < 2 || !Scabs.outFor(stage.pod()), "a pair is out by a flare");
            return ticks - came[0] > 5;
        });
    }

    /**
     * Killing a pair rings the alarm of its zone, and three come next, in little more than half the time. The hall is
     * in the lowest third of the layer, where the alarm rings for no other test.
     */
    @GameTest(environment = ALARM, maxTicks = MAX_TICKS)
    public void aKillBringsThreeAndSooner(GameTestHelper helper) {
        Zones.Span lowest = Zones.span(TestLayers.band(TestLayers.level(helper, 6), 6), 2);
        MockPlayer onFoot = MockPlayers.join(helper, "scab-alarmed");
        int[] killed = {0};
        drill(helper, 34, lowest.high() - 10, true, (stage, ticks) -> {
            ServerLevel level = stage.level();
            int y = stage.shaft().getY();
            if (killed[0] == 0) {
                expect(helper, ticks < 1000, "none came: %s", stage.state());
                if (stage.scabs().isEmpty()) {
                    return false;
                }
                expect(
                        helper,
                        stage.scabs().size() == DRAW.pair(),
                        "%s came first",
                        stage.scabs().size());
                expect(helper, !DrifterAlarm.isRinging(level, y), "the alarm rings before a kill");
                expect(helper, DrifterAlarm.isOfScabs(level, y), "the alarm of layer 6 names something else");
                onFoot.teleportTo(level, Vec3.atBottomCenterOf(stage.shaft().offset(9, 0, 1)), 0f, 0f);
                stage.scabs()
                        .forEach(scab ->
                                scab.hurtServer(level, level.damageSources().generic(), DRAW.health()));
                expect(helper, stage.scabs().stream().noneMatch(Scab::isAlive), "a blow of 8 left one");
                killed[0] = ticks;
                long left = DrifterAlarm.ticksLeft(level, y);
                expect(helper, left == DrifterTuning.DEFAULT.alarm().ticks(), "the alarm rings for %s ticks", left);
                onFoot.readSent();
                expect(
                        helper,
                        said(onFoot.actionBarMessages(), "creature.deepcharter.alarm_foot_scabs") == 1,
                        "who is on foot was not told of the alarm");
                return false;
            }
            int since = ticks - killed[0];
            List<Scab> next = stage.scabs().stream().filter(Scab::isAlive).toList();
            // What a pod gets free and the heat that draws them both pass at the alarm's pace.
            int drilled = (DRAW.restTicks() + DRAW.warmTicks()) / DRAW.alarmTimes();
            if (next.isEmpty()) {
                expect(helper, since < 2 * drilled, "none came by %s ticks: %s", since, stage.state());
                return false;
            }
            expect(helper, since >= drilled, "they came after %s ticks", since);
            expect(helper, next.size() == DRAW.alarmPair(), "%s came under the alarm", next.size());
            expect(helper, DrifterAlarm.warning(stage.pod()).isPresent(), "the pilot does not read of the alarm");
            onFoot.leave();
            return true;
        });
    }

    private static void fitLiner(Stage stage) {
        ScannerPods.fit(stage.level().getServer(), stage.pilot().player(), stage.pod(), ComponentTrack.LINER, 1);
        PodLining.modify(stage.pod(), state -> LiningStocks.state(0, 10, 0, false, false));
    }

    private static void expectMouthLined(GameTestHelper helper, Stage stage, int left) {
        int bricks = 0;
        for (BlockPos cell : BlockPos.betweenClosed(
                stage.shaft().offset(-1, 0, -1), stage.shaft().offset(4, 3, 4))) {
            bricks += stage.level().getBlockState(cell).is(SlagBrick.BLOCK) ? 1 : 0;
        }
        int rack = PodLining.of(stage.pod()).bricks();
        expect(helper, bricks == 4 && rack == left, "%s bricks laid, %s left of 10", bricks, rack);
    }

    private static void burn(Stage stage, BlockPos at) {
        stage.level().setBlockAndUpdate(at, RepairRegistry.FLARE_LIGHT.defaultBlockState());
        DrawSources.addFlare(
                stage.level(), at, RepairRegistry.FLARE_LIGHT, 1, stage.level().getGameTime() + MAX_TICKS);
    }
}
