package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.DRAW;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.MAX_TICKS;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.OLD;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.POOL;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.drill;
import static io.github.pkeppeler.deepcharter.test.support.ScabDrills.oldShaft;

import io.github.pkeppeler.deepcharter.creature.scab.ScabCrust;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrustBlock;
import io.github.pkeppeler.deepcharter.creature.scab.ScabTuning;
import io.github.pkeppeler.deepcharter.creature.scab.Scabs;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ScabDrills;
import io.github.pkeppeler.deepcharter.test.support.ScabDrills.Stage;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the ways the Scabs (#931) come by, what they do there and when they leave ({@link
 * ScabDrills}).
 */
public class ScabWaysTest {
    /** A second one: a level has room for three pairs, and a fourth test in a batch would wait for one. */
    private static final String WALKS = "deepcharter-test:scabs_walk";

    private static final String HOME = "deepcharter-test:scabs_home";
    private static final String LEAKS = "deepcharter-test:scabs_leak";

    /** They climb: down an old shaft to where a pod bores on from its foot. */
    @GameTest(environment = WALKS, maxTicks = MAX_TICKS)
    public void theyClimbDownAnOldShaft(GameTestHelper helper) {
        drill(helper, 15, true, (stage, ticks) -> {
            if (ticks == 0) {
                oldShaft(stage);
            }
            expect(helper, ticks < 2000, "no crust under an old shaft: %s", stage.state());
            return stage.crust() >= 16;
        });
    }

    /** A ring of slag brick round that shaft stops them. */
    @GameTest(environment = WALKS, maxTicks = MAX_TICKS)
    public void aRingOfBrickStopsThem(GameTestHelper helper) {
        drill(helper, 16, true, (stage, ticks) -> {
            if (ticks == 0) {
                oldShaft(stage);
                BlockPos low = stage.shaft().offset(-1, -OLD / 2, -1);
                for (BlockPos cell : BlockPos.betweenClosed(low, low.offset(5, 0, 5))) {
                    if (!stage.level().getBlockState(cell).isAir()) {
                        stage.level().setBlockAndUpdate(cell, SlagBrick.BLOCK.defaultBlockState());
                    }
                }
            }
            expect(helper, stage.scabs().isEmpty(), "a pair passed a ring of brick after %s ticks", ticks);
            return ticks > 1000;
        });
    }

    /** The wall of an artery lets them out as open lava does. */
    @GameTest(environment = WALKS, maxTicks = MAX_TICKS)
    public void theyComeOutOfAnArtery(GameTestHelper helper) {
        drill(helper, 17, false, (stage, ticks) -> {
            if (ticks == 0) {
                stage.level()
                        .setBlockAndUpdate(stage.shaft().offset(POOL, -1, 0), LayerBlocks.ARTERY.defaultBlockState());
            }
            expect(helper, ticks < 1000, "none came: %s", stage.state());
            return !stage.scabs().isEmpty();
        });
    }

    /** With their pod gone, they go home. */
    @GameTest(environment = WALKS, maxTicks = MAX_TICKS)
    public void withoutThePodTheyGoHome(GameTestHelper helper) {
        int[] came = {0};
        drill(helper, 18, true, (stage, ticks) -> {
            if (came[0] == 0) {
                expect(helper, ticks < 1000, "none came: %s", stage.state());
                if (!stage.scabs().isEmpty()) {
                    came[0] = ticks;
                    stage.pod().discard();
                }
                return false;
            }
            expect(helper, ticks - came[0] < 400, "%s stayed", stage.scabs().size());
            return stage.scabs().isEmpty();
        });
    }

    /** Lava that runs into the shaft they stop first, in the wall beside it, and then they close the shaft. */
    @GameTest(environment = LEAKS, maxTicks = MAX_TICKS)
    public void runningLavaIsStoppedFirst(GameTestHelper helper) {
        boolean[] seen = {false, false};
        drill(helper, 19, true, (stage, ticks) -> {
            BlockPos source = stage.shaft().offset(-1, -2, 1);
            if (ticks == 200) {
                // By now the pod has bored past it.
                stage.level().setBlockAndUpdate(source, Blocks.LAVA.defaultBlockState());
            }
            if (ticks <= 200) {
                return false;
            }
            stage.pilot().player().clearFire();
            stage.pod().setHull(stage.pod().maxHull());
            BlockPos inside = source.east();
            boolean runs = stage.level().getFluidState(inside).is(FluidTags.LAVA);
            seen[0] |= runs;
            if (!seen[1] && stage.level().getBlockState(source).is(ScabCrust.BLOCK)) {
                seen[1] = true;
                expect(helper, stage.crust() == 0, "%s cells were laid before the leak was stopped", stage.crust());
            }
            expect(helper, ticks < 2400, "leak stopped %s, lava runs %s: %s", seen[1], runs, stage.state());
            if (stage.crust() < 16) {
                return false;
            }
            expect(helper, seen[0] && seen[1] && !runs, "ran %s, stopped %s, runs still %s", seen[0], seen[1], runs);
            return true;
        });
    }

    /** None comes out of a wall beside a person on foot. */
    @GameTest(environment = LEAKS, maxTicks = MAX_TICKS)
    public void noneComesOutBesideAPerson(GameTestHelper helper) {
        MockPlayer person = MockPlayers.join(helper, "scab-bystander");
        drill(helper, 20, false, (stage, ticks) -> {
            if (ticks == 0) {
                BlockPos artery = stage.shaft().offset(POOL, -1, 0);
                stage.level().setBlockAndUpdate(artery, LayerBlocks.ARTERY.defaultBlockState());
                person.teleportTo(stage.level(), Vec3.atBottomCenterOf(artery.offset(2, 1, 0)), 0f, 0f);
            }
            expect(helper, stage.scabs().isEmpty(), "a pair came out beside a person after %s ticks", ticks);
            if (ticks > 1000) {
                person.leave();
                return true;
            }
            return false;
        });
    }

    /** A pod that is off in a tunnel with next to nothing in its tank keeps its shaft open. */
    @GameTest(environment = LEAKS, maxTicks = MAX_TICKS)
    public void aTunnelDoesNotHideAnEmptyTank(GameTestHelper helper) {
        int[] came = {0};
        drill(helper, 21, true, (stage, ticks) -> {
            if (came[0] == 0) {
                expect(helper, ticks < 1000, "none came: %s", stage.state());
                if (!stage.scabs().isEmpty()) {
                    came[0] = ticks;
                    stage.pilot().setInput(Inputs.FORWARD);
                }
                return false;
            }
            stage.pod().setFuel(1f);
            expect(helper, stage.crust() == 0, "%s cells were laid over 1%% of a tank", stage.crust());
            return ticks - came[0] > 600;
        });
    }

    /** Behind a radiator of tier 5 the rock takes more than twice as long to heat. */
    @GameTest(environment = WALKS, maxTicks = MAX_TICKS)
    public void aRadiatorKeepsThemOffForLonger(GameTestHelper helper) {
        drill(helper, 22, true, (stage, ticks) -> {
            if (ticks == 0) {
                ScannerPods.fit(
                        stage.level().getServer(), stage.pilot().player(), stage.pod(), ComponentTrack.RADIATOR, 5);
            }
            expect(helper, stage.scabs().isEmpty(), "a pair came after %s ticks", ticks);
            return ticks > 2 * DRAW.warmTicks() + 60;
        });
    }

    /** A pair that can lay nothing for 45 s goes home, however long the drill works. */
    @GameTest(environment = WALKS, maxTicks = MAX_TICKS)
    public void aPairDoesNotWaitForEver(GameTestHelper helper) {
        int[] came = {0};
        drill(helper, 23, true, (stage, ticks) -> {
            if (came[0] == 0) {
                expect(helper, ticks < 1000, "none came: %s", stage.state());
                if (!stage.scabs().isEmpty()) {
                    came[0] = ticks;
                    // Something lies in each of the rows by the mouth.
                    for (int down = 1; down <= DRAW.rows(); down++) {
                        leaveAnItem(stage, stage.shaft().offset(1, -down, 1));
                    }
                }
                return false;
            }
            int since = ticks - came[0];
            int most = (int) (DRAW.minSteps() / DRAW.speed()) + DRAW.stayTicks();
            expect(helper, stage.crust() == 0, "%s cells were laid on an item", stage.crust());
            if (since < DRAW.stayTicks()) {
                expect(helper, Scabs.outFor(stage.pod()), "it left after %s ticks", since);
            }
            expect(helper, since < most + 60, "it is still there: %s", stage.state());
            return since >= DRAW.stayTicks() && !Scabs.outFor(stage.pod());
        });
    }

    /** What a pair tends does not cool, however long it stands there, and does once it is gone. */
    @GameTest(environment = HOME, maxTicks = MAX_TICKS)
    public void crustStaysHotWhileTheyTendIt(GameTestHelper helper) {
        int cool = ScabTuning.DEFAULT.crust().coolTicks();
        int[] at = {0, 0};
        drill(helper, 24, true, (stage, ticks) -> {
            BlockPos first = stage.shaft().below(DRAW.rows());
            if (at[0] == 0) {
                expect(helper, ticks < 1500, "no crust: %s", stage.state());
                if (stage.level().getBlockState(first).is(ScabCrust.BLOCK)) {
                    at[0] = ticks;
                    // The row at the mouth has to wait, and the pair with it.
                    leaveAnItem(stage, stage.shaft().offset(1, -1, 1));
                }
                return false;
            }
            BlockState crust = stage.level().getBlockState(first);
            expect(helper, crust.is(ScabCrust.BLOCK), "the crust is gone");
            if (Scabs.outFor(stage.pod())) {
                expect(helper, crust.getValue(ScabCrustBlock.FRESH), "it is cold after %s ticks", ticks - at[0]);
                at[1] = ticks;
                return false;
            }
            expect(helper, at[1] - at[0] > cool + 100, "they left after %s ticks", at[1] - at[0]);
            expect(helper, ticks - at[1] <= cool + 5, "it is still hot %s ticks after they left", ticks - at[1]);
            return !crust.getValue(ScabCrustBlock.FRESH);
        });
    }

    /** An item that stays where it is left. */
    private static void leaveAnItem(Stage stage, BlockPos cell) {
        Vec3 in = Vec3.atCenterOf(cell);
        ItemEntity item =
                new ItemEntity(stage.level(), in.x, in.y, in.z, new ItemStack(Items.NETHERITE_INGOT), 0, 0, 0);
        item.setNoGravity(true);
        stage.level().addFreshEntity(item);
    }
}
