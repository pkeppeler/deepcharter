package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.creature.scab.ScabCrust;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrustBlock;
import io.github.pkeppeler.deepcharter.creature.scab.ScabTuning;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodCoolant;
import io.github.pkeppeler.deepcharter.pod.PodCrustPush;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for a pod that goes through the Scabs' crust (#931): up a shaft, back along a tunnel, and the tug,
 * which has no drill, down. Each has a bore of the pod's own width in a block of stone.
 */
public class PodCrustPushTest {
    /** Two pilots of one name could not both found a charter. */
    private static final AtomicInteger PILOTS = new AtomicInteger();

    private static final Logger LOGGER = LoggerFactory.getLogger(PodCrustPushTest.class);
    private static final String BORE = "deepcharter-test:scab_bore";
    private static final int MOST_ROWS = 5;
    /** Ticks for the worst of the cases: five cold rows with all a pod can lift, and the climb. */
    private static final int MAX_TICKS = 900;
    /** Rows of air between the pod's roof and the first row of crust. */
    private static final int GAP = 1;

    private static final int LOW = 2;
    private static final int LENGTH = 16;

    @GameTest(structure = BORE, maxTicks = MAX_TICKS)
    public void aStockMoleClimbsOutThroughFiveColdRows(GameTestHelper helper) {
        climbsOut(helper, PodRegistry.POD, false, 100f, 1f, false);
    }

    @GameTest(structure = BORE, maxTicks = MAX_TICKS)
    public void aStockHaulerClimbsOutThroughFiveFreshRows(GameTestHelper helper) {
        climbsOut(helper, PodRegistry.HAULER, true, 100f, 1f, false);
    }

    @GameTest(structure = BORE, maxTicks = MAX_TICKS)
    public void aRescueTugClimbsOutThroughFiveFreshRows(GameTestHelper helper) {
        climbsOut(helper, PodRegistry.TUG, true, 100f, 1f, false);
    }

    /** The weakest there can be: a stock tank with 15% in it, a tenth of a hull, and all the load it can climb with. */
    @GameTest(structure = BORE, maxTicks = MAX_TICKS)
    public void theWeakestPodComesThroughFiveColdRows(GameTestHelper helper) {
        climbsOut(helper, PodRegistry.POD, false, 15f, 0.1f, true);
    }

    @GameTest(structure = BORE, maxTicks = MAX_TICKS)
    public void theWeakestPodComesThroughFiveFreshRowsWithSomeHull(GameTestHelper helper) {
        climbsOut(helper, PodRegistry.POD, true, 15f, 0.1f, true);
    }

    private static void climbsOut(
            GameTestHelper helper, EntityType<PodEntity> type, boolean fresh, float fuel, float hull, boolean laden) {
        Rig rig = Rig.build(helper, type, Direction.UP);
        PodEntity pod = rig.pod;
        pod.setFuel(fuel);
        pod.setHull(hull * pod.maxHull());
        if (laden) {
            float room = PodLoad.of(pod).climbLimit() - PodLoad.of(pod).load();
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM), 0.95f * room);
        }
        int first = LOW + pod.chassis().boreHeight() + GAP;
        for (int n = 0; n < MOST_ROWS; n++) {
            rig.crust(first + n, fresh);
        }
        // 1.5 s fresh and 2 s cold, and nearly twice that with nearly all it can climb with.
        float perRow = (fresh ? 30 : 40) * (laden ? 1.95f : 1f);
        expect(
                helper,
                Math.abs(PodCrustPush.ticksPerRow(pod, fresh) - perRow) < 0.1f,
                "%s ticks a row, not %s",
                PodCrustPush.ticksPerRow(pod, fresh),
                perRow);
        float before = pod.hull();
        int[] pushed = {-1, 0};
        rig.pilot.setInput(Inputs.JUMP);
        TestTicks.each(helper, () -> {
            boolean shut = rig.crustLeft() > 0;
            if (pushed[0] < 0 && rig.crustLeft() < MOST_ROWS * rig.width * rig.width) {
                pushed[0] = (int) helper.getTick();
            }
            if (shut
                    || pod.getY()
                            < helper.absolutePos(new BlockPos(0, first + MOST_ROWS, 0))
                                    .getY()) {
                return;
            }
            float litres = (fuel - pod.fuel()) / 100f * PodStats.of(pod).tankLitres();
            LOGGER.info(
                    "[scab-push] {} {} rows, load {} of {}: {} ticks a row, out after {} ticks, {} L burned, fuel {}%, hull {} of {}",
                    pod.chassis().id(),
                    fresh ? "fresh" : "cold",
                    PodLoad.of(pod).load(),
                    PodLoad.of(pod).climbLimit(),
                    perRow,
                    helper.getTick(),
                    litres,
                    pod.fuel(),
                    pod.hull(),
                    pod.maxHull());
            expect(helper, pod.fuel() > 0f, "the tank ran dry under the crust");
            expect(
                    helper,
                    helper.getTick() >= MOST_ROWS * perRow,
                    "%s rows took %s ticks, under %s each",
                    MOST_ROWS,
                    helper.getTick(),
                    perRow);
            float least = ScabTuning.DEFAULT.push().leastHull() * pod.maxHull();
            float due = fresh
                    ? Math.max(
                            least,
                            before - MOST_ROWS * ScabTuning.DEFAULT.push().freshHull() * pod.maxHull())
                    : before;
            expect(
                    helper,
                    Math.abs(pod.hull() - due) < 0.01f * pod.maxHull(),
                    "the hull is %s, not %s",
                    pod.hull(),
                    due);
            rig.finish();
            helper.succeed();
        });
    }

    /** A pod that only leans, and lets go for longer than a second, starts over. */
    @GameTest(structure = BORE, maxTicks = 200)
    public void aPodThatLetsGoStartsOver(GameTestHelper helper) {
        twoShortPushes(helper, 2 * ScabTuning.DEFAULT.push().restTicks(), false);
    }

    /** A key let go for a moment loses nothing. */
    @GameTest(structure = BORE, maxTicks = 200)
    public void aMomentsRestLosesNothing(GameTestHelper helper) {
        twoShortPushes(helper, 5, true);
    }

    /** Two pushes, each too short for a row, with {@code rest} ticks between. */
    private static void twoShortPushes(GameTestHelper helper, int rest, boolean breaks) {
        Rig rig = Rig.build(helper, PodRegistry.POD, Direction.UP);
        rig.crust(LOW + rig.pod.chassis().boreHeight(), false);
        int cells = rig.crustLeft();
        int each = ScabTuning.DEFAULT.push().cooledTicks() - 8;
        int[] before = {0};
        rig.pilot.setInput(Inputs.JUMP);
        helper.startSequence()
                .thenIdle(each)
                .thenExecute(() -> {
                    before[0] = rig.pod.pushing();
                    expect(helper, before[0] > 25 && before[0] < 100, "the readout has %s%%", before[0]);
                    expect(helper, rig.crustLeft() == cells, "one short push broke the row");
                    rig.pilot.setInput(Input.EMPTY);
                })
                .thenIdle(rest)
                .thenExecute(() -> {
                    int left = breaks ? before[0] : 0;
                    expect(
                            helper,
                            rig.pod.pushing() - left <= 5 && rig.pod.pushing() >= left,
                            "%s%% of %s%% are left after a rest",
                            rig.pod.pushing(),
                            before[0]);
                    rig.pilot.setInput(Inputs.JUMP);
                })
                .thenIdle(each)
                .thenExecute(() -> {
                    expect(
                            helper,
                            (rig.crustLeft() == 0) == breaks,
                            "%s cells are left after two pushes",
                            rig.crustLeft());
                    expect(helper, rig.pod.pushing() == 0 == breaks, "the readout has %s%%", rig.pod.pushing());
                    rig.finish();
                })
                .thenSucceed();
    }

    /** Along a level tunnel the crust stands as a wall. A pod backs through it, */
    @GameTest(structure = BORE, maxTicks = 300)
    public void aPodBacksOutOfATunnel(GameTestHelper helper) {
        alongATunnel(helper, PodRegistry.HAULER, Direction.NORTH, Inputs.BACK, 0f);
    }

    /** and one that has turned round drills it. */
    @GameTest(structure = BORE, maxTicks = 300)
    public void aPodThatTurnedRoundDrillsOutOfATunnel(GameTestHelper helper) {
        alongATunnel(helper, PodRegistry.HAULER, Direction.NORTH, Inputs.FORWARD, 180f);
    }

    /** The tug has no drill and drives through. */
    @GameTest(structure = BORE, maxTicks = 300)
    public void aRescueTugDrivesOnThroughATunnel(GameTestHelper helper) {
        alongATunnel(helper, PodRegistry.TUG, Direction.NORTH, Inputs.FORWARD, 180f);
    }

    /** A Hauler that turns inside a bore of its own size comes round and drills out. */
    @GameTest(structure = BORE, maxTicks = 600)
    public void aPodTurnsRoundInATunnelOfItsOwnSize(GameTestHelper helper) {
        Rig rig = Rig.build(helper, PodRegistry.HAULER, Direction.NORTH);
        rig.wall(false);
        TestTicks.each(helper, () -> {
            float off = Math.abs(Mth.wrapDegrees(180f - rig.pod.getYRot()));
            if (rig.crustLeft() == 0) {
                rig.finish();
                helper.succeed();
            } else if (off < 20f) {
                rig.pilot.setInput(Inputs.FORWARD);
            } else {
                // In a bore each press is a quarter turn, so the key is let go now and then.
                rig.pilot.setInput(helper.getTick() % 10 == 0 ? Input.EMPTY : Inputs.RIGHT);
            }
        });
    }

    private static void alongATunnel(
            GameTestHelper helper, EntityType<PodEntity> type, Direction to, Input input, float yaw) {
        Rig rig = Rig.build(helper, type, to);
        rig.pod.setYRot(yaw);
        rig.wall(false);
        double wall = rig.wallZ();
        rig.pilot.setInput(input);
        TestTicks.each(helper, () -> {
            if (rig.crustLeft() == 0 && rig.pod.getZ() < wall) {
                rig.finish();
                helper.succeed();
            }
        });
    }

    /** Over a wreck that lies under crust the tug sinks through by its own weight. */
    @GameTest(structure = BORE, maxTicks = 300)
    public void aRescueTugSinksThroughCrustUnderIt(GameTestHelper helper) {
        Rig rig = Rig.build(helper, PodRegistry.TUG, Direction.UP);
        rig.crust(LOW + 1, false);
        rig.pod.setPos(rig.pod.position().add(0, 2, 0));
        TestTicks.each(helper, () -> {
            if (rig.crustLeft() == 0 && rig.pod.onGround() && rig.pod.getY() < rig.floor() + 0.1) {
                rig.finish();
                helper.succeed();
            }
        });
    }

    /** A tug that climbs off crust does not sink through it. */
    @GameTest(structure = BORE, maxTicks = 100)
    public void aRescueTugThatClimbsLeavesTheCrustUnderIt(GameTestHelper helper) {
        Rig rig = Rig.build(helper, PodRegistry.TUG, Direction.UP);
        rig.crust(LOW + 1, false);
        rig.pod.setPos(rig.pod.position().add(0, 2, 0));
        rig.pilot.setInput(Inputs.JUMP);
        helper.runAfterDelay(60, () -> {
            expect(helper, rig.crustLeft() == 1, "a tug that climbs broke the crust under it");
            rig.finish();
            helper.succeed();
        });
    }

    /** A radiator takes its share off what a fresh row costs: tier 2 leaves three quarters of it. */
    @GameTest(structure = BORE, maxTicks = 200)
    public void aRadiatorCutsWhatAFreshRowCosts(GameTestHelper helper) {
        oneFreshRow(helper, ComponentTrack.RADIATOR, 2, 0, 1f, 0.75f * 0.03f, 0);
    }

    /** A heat shield burns brick for it: 3 hull of 100 is one brick. */
    @GameTest(structure = BORE, maxTicks = 200)
    public void aHeatShieldBurnsBrickForAFreshRow(GameTestHelper helper) {
        oneFreshRow(helper, ComponentTrack.HEAT_SHIELD, 1, 10, 1f, 0f, 1);
    }

    /** On its last twentieth of hull a pod pays nothing, and so its shield burns nothing. */
    @GameTest(structure = BORE, maxTicks = 200)
    public void atTheFloorAShieldKeepsItsBrick(GameTestHelper helper) {
        oneFreshRow(helper, ComponentTrack.HEAT_SHIELD, 1, 10, 0.05f, 0f, 0);
    }

    /** A coolant system sets the row cold first, a quench a cell, so it takes no hull. */
    @GameTest(structure = BORE, maxTicks = 200)
    public void coolantSetsAFreshRowCold(GameTestHelper helper) {
        PodEntity pod = oneFreshRow(helper, ComponentTrack.COOLANT, 1, 0, 1f, 0f, 0);
        int full = PodCoolant.capacity(pod);
        int cells = pod.chassis().boreWidth() * pod.chassis().boreWidth();
        PodCoolant.setQuenches(pod, full);
        helper.runAfterDelay(
                20,
                () -> expect(
                        helper,
                        PodCoolant.quenches(pod) == full - cells,
                        "a row of %s cells left %s of %s quenches",
                        cells,
                        PodCoolant.quenches(pod),
                        full));
    }

    private static PodEntity oneFreshRow(
            GameTestHelper helper, ComponentTrack part, int tier, int rack, float hull, float share, int bricks) {
        Rig rig = Rig.build(helper, PodRegistry.POD, Direction.UP);
        PodEntity pod = rig.pod;
        ScannerPods.fit(helper.getLevel().getServer(), rig.pilot.player(), pod, part, tier);
        PodLining.modify(pod, state -> LiningStocks.state(0, rack, 0, false, false));
        pod.setHull(hull * pod.maxHull());
        float before = pod.hull();
        rig.crust(LOW + pod.chassis().boreHeight(), true);
        rig.pilot.setInput(Inputs.JUMP);
        TestTicks.each(helper, () -> {
            if (rig.crustLeft() > 0) {
                return;
            }
            float lost = before - pod.hull();
            expect(helper, Math.abs(lost - share * pod.maxHull()) < 0.01f, "a fresh row took %s hull", lost);
            rig.pilot.readSent();
            boolean told = rig.pilot.actionBarMessages().stream()
                    .anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                            && contents.getKey().equals("creature.deepcharter.scab_burns"));
            expect(helper, told == (share > 0), "told of hull lost: %s, for a share of %s", told, share);
            int burned = rack - PodLining.of(pod).bricks();
            expect(helper, burned == bricks, "a fresh row burned %s bricks, not %s", burned, bricks);
            rig.finish();
            helper.succeed();
        });
        return pod;
    }

    /** A pod with nobody at its controls breaks nothing. */
    @GameTest(structure = BORE, maxTicks = 100)
    public void anEmptyPodLeavesTheCrust(GameTestHelper helper) {
        Rig rig = Rig.build(helper, PodRegistry.TUG, Direction.UP);
        rig.crust(LOW + 1, false);
        rig.pod.setPos(rig.pod.position().add(0, 2, 0));
        rig.pod.ejectPassengers();
        helper.runAfterDelay(80, () -> {
            expect(helper, rig.crustLeft() > 0, "an empty tug broke crust");
            rig.finish();
            helper.succeed();
        });
    }

    /** A pod with a pilot at the low end of a bore of its own width: a shaft up, or a tunnel that runs to -z. */
    private record Rig(GameTestHelper helper, PodEntity pod, MockPlayer pilot, int width, Direction way) {
        private static final int SIDE = 6;

        static Rig build(GameTestHelper helper, EntityType<PodEntity> type, Direction way) {
            PodEntity pod = type.create(helper.getLevel(), EntitySpawnReason.COMMAND);
            if (pod == null) {
                throw failure(helper, "no pod of type %s", type);
            }
            int width = pod.chassis().boreWidth();
            boolean up = way == Direction.UP;
            fill(helper, SIDE, up ? LENGTH : SIDE + 2, up ? SIDE : LENGTH, Blocks.STONE.defaultBlockState());
            for (BlockPos cell : BlockPos.betweenClosed(
                    1, LOW, 1, width, up ? LENGTH : LOW + pod.chassis().boreHeight() - 1, up ? width : LENGTH - 1)) {
                helper.setBlock(cell, Blocks.AIR);
            }
            Vec3 at = new Vec3(1 + width / 2.0, LOW, up ? 1 + width / 2.0 : LENGTH - width / 2.0);
            pod.setPos(helper.absoluteVec(at));
            pod.setYRot(0f);
            helper.getLevel().addFreshEntity(pod);
            MockPlayer pilot = MockPlayers.join(helper, "scab-push-" + PILOTS.incrementAndGet());
            pilot.teleportTo(helper.getLevel(), pod.position(), 0f, 0f);
            expect(helper, pilot.player().startRiding(pod), "the pilot could not board");
            return new Rig(helper, pod, pilot, width, way);
        }

        double floor() {
            return helper.absolutePos(new BlockPos(0, LOW, 0)).getY();
        }

        /** Closes the row {@code y} of a shaft. */
        void crust(int y, boolean fresh) {
            for (BlockPos cell : BlockPos.betweenClosed(1, y, 1, width, y, width)) {
                helper.setBlock(cell, state(fresh));
            }
        }

        private static int wallAt(int width) {
            return LENGTH - width - 3;
        }

        double wallZ() {
            return helper.absolutePos(new BlockPos(0, 0, wallAt(width))).getZ();
        }

        /** Closes the tunnel two blocks from the pod. */
        void wall(boolean fresh) {
            int z = wallAt(width);
            for (BlockPos cell :
                    BlockPos.betweenClosed(1, LOW, z, width, LOW + pod.chassis().boreHeight() - 1, z)) {
                helper.setBlock(cell, state(fresh));
            }
        }

        private static BlockState state(boolean fresh) {
            return ScabCrust.BLOCK.defaultBlockState().setValue(ScabCrustBlock.FRESH, fresh);
        }

        int crustLeft() {
            int left = 0;
            for (BlockPos cell : BlockPos.betweenClosed(0, 0, 0, SIDE, LENGTH, LENGTH)) {
                left += helper.getBlockState(cell).is(ScabCrust.BLOCK) ? 1 : 0;
            }
            return left;
        }

        void finish() {
            pilot.leave();
            pod.discard();
            boolean up = way == Direction.UP;
            fill(helper, SIDE, up ? LENGTH : SIDE + 2, up ? SIDE : LENGTH, Blocks.AIR.defaultBlockState());
        }

        private static void fill(GameTestHelper helper, int x, int y, int z, BlockState state) {
            for (BlockPos cell : BlockPos.betweenClosed(0, 1, 0, x, y, z)) {
                helper.getLevel().setBlock(helper.absolutePos(cell), state, Block.UPDATE_CLIENTS);
            }
        }
    }
}
