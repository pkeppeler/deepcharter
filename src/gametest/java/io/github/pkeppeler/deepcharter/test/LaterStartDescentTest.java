package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.pod.HardLanding;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.start.Stage;
import io.github.pkeppeler.deepcharter.start.StageKits;
import io.github.pkeppeler.deepcharter.start.TestLaterStart;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The way down a later start's shaft and up again (#2345), with the rotor feathered, in every pod a stage hands out: it
 * lands with a whole hull, and one tank covers the way both ways. Each flies a bore of {@link #ROWS} rows, and what
 * that burned is counted up to the depth of its stage's shaft.
 */
public class LaterStartDescentTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(LaterStartDescentTest.class);

    private static final int X = 34_000;
    private static final int Z = 34_000;
    /** Blocks between two bores: no two share a chunk. */
    private static final int STEP = 32;

    private static final int ROWS = 120;
    private static final int FLOOR_Y = TestLayers.worldY(1, 20);
    private static final int FLIGHT_TICKS = 1_600;

    /** The pad's ground: each stage's client class measures the real one. */
    private static final BlockPos MOUTH = new BlockPos(0, 64, 0); // fixed-pos: only for a depth, no block is read

    /** One pod's flight. The deepest shaft of the stages that hand this pod out is the one it has to make. */
    private static final class Flight { // class-ok: what happened so far
        private final StageKits.Rig rig;
        private final int drop;
        private boolean landed;
        private boolean home;
        private float left;
        private final MockPlayer pilot;
        private final PodEntity pod;

        private Flight(StageKits.Rig rig, int drop, MockPlayer pilot, PodEntity pod) {
            this.rig = rig;
            this.drop = drop;
            this.pilot = pilot;
            this.pod = pod;
        }
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + FLIGHT_TICKS)
    public void everyPodOfAStageGetsDownItsShaftUnhurtAndUpAgainOnOneTank(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper.getLevel().getServer(), 1);
        Map<StageKits.Rig, Integer> drops = new LinkedHashMap<>();
        for (Stage stage : Stage.values()) {
            for (int crew : new int[] {1, StageKits.CREW}) {
                // The wreck can lie anywhere in layer 2.
                int drop = stage == Stage.WRECK_FOUND
                        ? MOUTH.getY() + 1 - CampaignBands.layer(2).minY()
                        : TestLaterStart.drop(level, stage, MOUTH);
                StageKits.of(stage, crew).pods().forEach(rig -> drops.merge(rig, drop, Math::max));
            }
        }
        List<Map.Entry<StageKits.Rig, Integer>> all = List.copyOf(drops.entrySet());
        List<MockPlayer> pilots = new ArrayList<>();
        List<BlockPos> floors = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            MockPlayer pilot = MockPlayers.join(helper, "descent-" + i);
            pilot.player().setGameMode(GameType.SURVIVAL);
            pilots.add(pilot);
            floors.add(new BlockPos(X + i * STEP, FLOOR_Y, Z));
        }
        List<Flight> flights = new ArrayList<>();
        FarChunks.awaitEntityTicking(helper, level, floors, i -> {
            StageKits.Rig rig = all.get(i).getKey();
            flights.add(board(helper, level, floors.get(i), rig, all.get(i).getValue(), pilots.get(i)));
        });
        TestTicks.each(helper, () -> flights.forEach(flight -> fly(helper, flight)));
        helper.succeedWhen(() -> {
            if (flights.size() < all.size() || !flights.stream().allMatch(flight -> flight.home)) {
                throw failure(helper, "the pods are not all home");
            }
            for (Flight flight : flights) {
                float burned = (100f - flight.left) * flight.drop / ROWS;
                float tank = PodStats.of(flight.pod).tankLitres();
                LOGGER.info(
                        "[later-start] a {} down {} rows and up burns {} of {} L",
                        flight.rig.chassis().id(),
                        flight.drop,
                        burned / 100f * tank,
                        tank);
                if (burned >= 100f) {
                    throw failure(
                            helper,
                            "a %s burns %s%% of its tank down %s rows and up",
                            flight.rig.chassis().id(),
                            burned,
                            flight.drop);
                }
                flight.pilot.leave();
                flight.pod.discard();
            }
        });
    }

    private static Flight board(
            GameTestHelper helper, ServerLevel level, BlockPos floor, StageKits.Rig rig, int drop, MockPlayer pilot) {
        BlockPos low = floor.offset(-2, 0, -2);
        RoomCarver.carve(level, low, low.offset(4, 0, 4), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        RoomCarver.carve(
                level, low.above(), low.offset(4, ROWS + 8, 4), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        CharterId charter = CharterId.random();
        PodEntity pod = TestEntities.create(PodRegistry.typeOf(rig.chassis()), level);
        pod.setPos(Vec3.atBottomCenterOf(floor.above(1 + ROWS)));
        PodComponents.register(pod, charter);
        level.addFreshEntity(pod);
        TestLaterStart.fit(level, pod, rig, charter);
        pilot.teleportTo(level, pod.position(), 0f, 0f);
        if (!pilot.player().startRiding(pod, true, false)) {
            throw failure(
                    helper, "the pilot could not board the %s", rig.chassis().id());
        }
        return new Flight(rig, drop, pilot, pod);
    }

    /** Down with the rotor held whenever the pod sinks fast, then up with it held all the way. */
    private static void fly(GameTestHelper helper, Flight flight) {
        PodEntity pod = flight.pod;
        if (flight.home) {
            return;
        }
        if (!flight.landed) {
            double sink = HardLanding.sinkSpeed(pod.getDeltaMovement().y);
            flight.pilot.setInput(sink > EarlyRunModel.DRIVE_DOWN_SINK ? Inputs.JUMP : Input.EMPTY);
            if (pod.onGround() && pod.getBlockY() == FLOOR_Y + 1) {
                flight.landed = true;
                if (pod.hull() < pod.maxHull()) {
                    throw failure(
                            helper,
                            "a braked %s lands with %s hull of %s",
                            flight.rig.chassis().id(),
                            pod.hull(),
                            pod.maxHull());
                }
            }
            return;
        }
        flight.pilot.setInput(Inputs.JUMP);
        if (pod.getY() >= FLOOR_Y + 1 + ROWS) {
            flight.home = true;
            flight.left = pod.fuel();
            flight.pilot.releaseInput();
        }
    }
}
