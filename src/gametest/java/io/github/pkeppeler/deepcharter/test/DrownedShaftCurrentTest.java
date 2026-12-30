package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.FLOOR;
import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.STILL;
import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.TALL;
import static io.github.pkeppeler.deepcharter.test.support.DrownedShaft.run;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.DrownedShaft.Case;
import io.github.pkeppeler.deepcharter.test.support.DrownedShaft.Stage;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * What water does to a pod in its shaft in layer 4 (#2792): a flown pod climbs through a fall of it with a full load,
 * and one that nobody flies is pushed. And the drill takes the obsidian that lava and water leave.
 */
public class DrownedShaftCurrentTest {
    private static final BlockState FALLING_WATER =
            Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 8);

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 600)
    public void aLadenMoleClimbsThroughFallingWater(GameTestHelper helper) {
        climbs(helper, 20, PodRegistry.POD);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 600)
    public void aLadenProspectorClimbsThroughFallingWater(GameTestHelper helper) {
        climbs(helper, 21, PodRegistry.PROSPECTOR);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 600)
    public void aLadenBadgerClimbsThroughFallingWater(GameTestHelper helper) {
        climbs(helper, 22, PodRegistry.BADGER);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 600)
    public void aLadenHaulerClimbsThroughFallingWater(GameTestHelper helper) {
        climbs(helper, 23, PodRegistry.HAULER);
    }

    /** A tug lifts little of its own, so it is laden as a tow would load it. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 600)
    public void aLadenTugClimbsThroughFallingWater(GameTestHelper helper) {
        climbs(helper, 24, PodRegistry.TUG);
    }

    /** At 98% of the load its gauge says it lifts, under water that falls the whole height of its shaft. */
    private static void climbs(GameTestHelper helper, int place, EntityType<PodEntity> type) {
        run(helper, place, type, DrownedShaftCurrentTest::fall, scene -> {
            if (scene.ticks == 1) {
                PodLining.modify(scene.pod, state -> LiningStocks.state(0, 0, 0, false, false));
                scene.pod.setCargoMass(0.98f * PodLoad.of(scene.pod).climbLimit());
            }
            scene.pod.setFuel(100f);
            scene.pilot.setInput(Inputs.JUMP);
            expect(
                    helper,
                    scene.ticks < 500,
                    "with %s it hangs %.2f blocks up after 25 s",
                    PodLoad.of(scene.pod),
                    scene.pod.getY() - FLOOR);
            return scene.pod.getY() > FLOOR + 6;
        });
    }

    /** Water falls through every cell of the pod's shaft, from a row of sources at its top. */
    private static void fall(Case scene) {
        int low = scene.low();
        int high = scene.high();
        BlockPos.betweenClosed(scene.at(low, 0, low), scene.at(high, TALL - 4, high))
                .forEach(cell -> scene.level.setBlock(cell, FALLING_WATER, STILL));
        BlockPos.betweenClosed(scene.at(low, TALL - 3, low), scene.at(high, TALL - 3, high))
                .forEach(cell -> scene.level.setBlock(cell, Blocks.WATER.defaultBlockState(), STILL));
    }

    /** An empty pod, one without power and a wreck are pushed down by falling water as they were. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void anEmptyPodIsPushedDownByFallingWater(GameTestHelper helper) {
        isPushed(helper, 25, scene -> scene.pilot.player().stopRiding());
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aStrandedPodIsPushedDownByFallingWater(GameTestHelper helper) {
        isPushed(helper, 27, scene -> scene.pod.setStranded(true));
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aWreckIsPushedDownByFallingWater(GameTestHelper helper) {
        isPushed(helper, 28, scene -> scene.pod.damageHull(scene.pod.maxHull()));
    }

    /** Let go in the middle of its shaft, it sinks faster than its weight alone takes it. */
    private static void isPushed(GameTestHelper helper, int place, Stage fault) {
        double[] byWeight = {0};
        run(helper, place, PodRegistry.POD, DrownedShaftCurrentTest::fall, scene -> {
            if (scene.ticks == 1) {
                fault.set(scene);
                scene.pod.setPos(scene.pod.getX(), FLOOR + 14, scene.pod.getZ());
                scene.pod.setDeltaMovement(Vec3.ZERO);
                return false;
            }
            PodTuning.Movement movement = PodTuning.DEFAULT.movement();
            byWeight[0] = movement.fall(byWeight[0], movement.gravity());
            if (scene.ticks < 10) {
                return false;
            }
            double sinks = scene.pod.getDeltaMovement().y;
            expect(
                    helper,
                    sinks < byWeight[0] - 0.05,
                    "it sinks at %.3f a tick, and by its weight alone at %.3f",
                    sinks,
                    byWeight[0]);
            return true;
        });
    }

    /** A slab with obsidian in it takes a drill as long as the layer's rock. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 2400)
    public void theDrillTakesObsidianAsTheLayersRock(GameTestHelper helper) {
        int[] rockTook = {0};
        run(
                helper,
                26,
                PodRegistry.POD,
                scene -> scene.level.setBlock(scene.at(0, -2, 0), Blocks.OBSIDIAN.defaultBlockState(), STILL),
                scene -> {
                    scene.pod.setFuel(100f);
                    scene.pilot.setInput(Inputs.SPRINT);
                    double down = FLOOR - scene.pod.getY();
                    if (rockTook[0] == 0) {
                        rockTook[0] = down > 0.9 ? scene.ticks : 0;
                        return false;
                    }
                    int took = scene.ticks - rockTook[0];
                    expect(
                            helper,
                            took <= rockTook[0] + 20,
                            "a slab with obsidian takes over %s ticks, one of rock %s",
                            took,
                            rockTook[0]);
                    if (down < 1.9) {
                        return false;
                    }
                    DeepCharter.LOGGER.info("[obsidian] {} ticks, rock {}", took, rockTook[0]);
                    return true;
                });
    }
}
