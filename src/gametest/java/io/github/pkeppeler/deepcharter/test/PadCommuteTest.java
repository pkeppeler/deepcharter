package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.BoreBot.ROTOR;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.Arrival;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * The commute the pads replace (#2208): a stock Mole driven down and back up a shaft, in ticks a block, scaled to the
 * layer 3 floor of the campaign world. Both ways by pad are one press.
 */
public class PadCommuteTest {
    private static final int X = 7700;
    private static final int Z = 7600;
    private static final int SHAFT = 150;
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 3000;

    private enum Leg {
        DOWN,
        UP
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void theDriveToLayerThreeTakesMinutes(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 3);
        int floor = TestLayers.band(level, 3).minY() + 8;
        RoomCarver.carve(level, X - 3, X + 3, floor - 3, floor - 1, Z - 3, Z + 3, Blocks.STONE);
        RoomCarver.carve(level, X - 3, X + 3, floor, floor + SHAFT + 6, Z - 3, Z + 3, Blocks.AIR);
        Vec3 top = new Vec3(X, floor + SHAFT, Z);
        MockPlayer pilot = MockPlayers.join(helper, "commuter");
        pilot.teleportTo(level, top, -90f, 0f);
        Arrival<PodEntity> arrival = new Arrival<>("the Mole", "the shaft's chunk ticks");
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(top), () -> {
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(top);
            level.addFreshEntity(pod);
            if (!pilot.player().startRiding(pod)) {
                throw helper.assertionException("the pilot could not mount the pod");
            }
            arrival.set(pod);
        });
        Leg[] leg = {Leg.DOWN};
        int[] ticks = {0, 0};
        boolean[] done = {false};
        TestTicks.each(helper, () -> {
            if (!arrival.isPresent() || done[0]) {
                return;
            }
            PodEntity pod = arrival.get();
            ticks[leg[0].ordinal()]++;
            if (leg[0] == Leg.DOWN) {
                if (pod.onGround() && pod.getY() <= floor + 0.5) {
                    leg[0] = Leg.UP;
                    return;
                }
                boolean braking = !pod.onGround() && -pod.getDeltaMovement().y > EarlyRunModel.DRIVE_DOWN_SINK;
                pilot.setInput(braking ? ROTOR : Input.EMPTY);
                return;
            }
            if (pod.getY() < floor + SHAFT) {
                pilot.setInput(ROTOR);
                return;
            }
            done[0] = true;
            pilot.releaseInput();
            report(helper, ticks[0], ticks[1]);
        });
    }

    private static void report(GameTestHelper helper, int downTicks, int upTicks) {
        int depth = LayerTuning.DEFAULT.seaLevel() - CampaignBands.LAYER_3.minY();
        double down = downTicks / 20.0 * depth / SHAFT;
        double up = upTicks / 20.0 * depth / SHAFT;
        DeepCharter.LOGGER.info(
                "[pad-commute] {} blocks: down {} ticks, up {} ticks; scaled to depth {}: down {} s, up {} s",
                SHAFT,
                downTicks,
                upTicks,
                depth,
                Math.round(down),
                Math.round(up));
        // Each way is over a minute, which is why a pad is worth its fare.
        if (down < 60 || up < 60) {
            throw helper.assertionException("the commute to layer 3 is %s s down and %s s up", down, up);
        }
        helper.succeed();
    }
}
