package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.HoldLoads;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The whole rescue trip on a stock tug (#2276): down to layer 1's floor, 100 blocks across to a pod, hook it, 100
 * blocks back and up the shaft with it on the cable, flown in the pilot's own inputs. One case for each pod a tug tows:
 * a dry Mole with a full hold, a Mole low on fuel and a wreck.
 */
public class TugTripTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(TugTripTest.class);
    private static final String SAMPLE = "deepcharter:campaign_sample";

    private static final int SHAFT_X = 29000;
    private static final int DRY_Z = 29000;
    private static final int LOW_Z = 29040;
    private static final int WRECK_Z = 29080;
    /** Blocks between the foot of the shaft and the pod to fetch. */
    private static final int ACROSS = 100;
    /** Blocks short of the pod the tug stops, within a cable's reach. */
    private static final int STOP_SHORT = 4;
    /** The top of the shaft, where the trip starts and ends: the colony's pad stands about here. */
    private static final int PAD_Y = LayerTuning.DEFAULT.seaLevel() + 7;
    /** The pilot holds the rotor while the tug sinks faster than this, in blocks a tick. */
    private static final double BRAKE_SPEED = -0.4;

    private static final int FLIGHT_TICKS = 6000;
    private static final float EAST = -90f;
    private static final float WEST = 90f;

    private enum Leg {
        DOWN,
        OUT,
        HOOK,
        BACK,
        UP
    }

    @GameTest(
            environment = CampaignEnvironments.D,
            dimension = SAMPLE,
            maxTicks = FarChunks.AWAIT_BUDGET_TICKS + FLIGHT_TICKS)
    public void aStockTugBringsADryMoleWithAFullHoldUpFromLayerOnesFloor(GameTestHelper helper) {
        trip(helper, DRY_Z, "a dry Mole with a full hold", pod -> {
            pod.setFuel(0f);
            pod.setStranded(true);
            ItemStack ore = OreRegistry.stack(OreType.values()[0]);
            while (HoldLoads.add(pod, ore.copy())) {
                // Fill the hold.
            }
            expect(helper, pod.cargoMass() > 0f, "the Mole's hold is loaded");
        });
    }

    @GameTest(
            environment = CampaignEnvironments.D,
            dimension = SAMPLE,
            maxTicks = FarChunks.AWAIT_BUDGET_TICKS + FLIGHT_TICKS)
    public void aStockTugBringsAMoleLowOnFuelUpFromLayerOnesFloor(GameTestHelper helper) {
        trip(helper, LOW_Z, "a Mole low on fuel", pod -> pod.setFuel(5f));
    }

    @GameTest(
            environment = CampaignEnvironments.D,
            dimension = SAMPLE,
            maxTicks = FarChunks.AWAIT_BUDGET_TICKS + FLIGHT_TICKS)
    public void aStockTugBringsAWreckUpFromLayerOnesFloor(GameTestHelper helper) {
        trip(helper, WRECK_Z, "a wreck", pod -> pod.damageHull(pod.maxHull()));
    }

    private static void trip(GameTestHelper helper, int z, String what, Consumer<PodEntity> condition) {
        ServerLevel level = helper.getLevel();
        int floorY = CampaignBands.LAYER_1.minY() + 8;
        Vec3 foot = new Vec3(SHAFT_X + 0.5, floorY, z + 0.5);
        BlockPos farEnd = BlockPos.containing(foot.add(ACROSS, 0, 0));
        PodEntity[] pods = {null, null};
        MockPlayer[] pilot = {null};
        Leg[] leg = {Leg.DOWN};
        float[] hull = {0f};
        Runnable end = () -> {
            if (pilot[0] != null) {
                pilot[0].leave();
            }
            for (PodEntity pod : pods) {
                if (pod != null) {
                    pod.discard();
                }
            }
        };
        // Every chunk the drive enters: a pod stops at the border of one that does not tick.
        List<BlockPos> chunks = new ArrayList<>();
        for (int x = SHAFT_X - 3; x <= SHAFT_X + ACROSS + 6; x += 16) {
            chunks.add(new BlockPos(x, floorY, z));
        }
        chunks.add(farEnd.offset(6, 0, 0));
        FarChunks.awaitAllEntityTicking(helper, level, chunks, () -> {
            carve(level, floorY, z);
            PodEntity pod = spawn(level, PodRegistry.POD, foot.add(ACROSS, 0, 0));
            condition.accept(pod);
            hull[0] = pod.hull();
            pods[1] = pod;
            Vec3 over = new Vec3(SHAFT_X + 0.5, PAD_Y + 2, z + 0.5);
            PodEntity tug = spawn(level, PodRegistry.TUG, over);
            tug.setYRot(EAST);
            pods[0] = tug;
            pilot[0] = MockPlayers.join(level.getServer(), "trip-pilot", level, over);
            expect(helper, pilot[0].player().startRiding(tug, true, false), "the pilot boards the tug");
        });
        TestTicks.each(helper, () -> {
            PodEntity tug = pods[0];
            PodEntity towed = pods[1];
            if (tug == null || pilot[0] == null) {
                return;
            }
            try {
                expect(helper, tug.hull() == tug.maxHull(), "%s: the tug took no damage on the %s leg", what, leg[0]);
                expect(
                        helper,
                        tug.fuel() > 0f,
                        "%s: the tug ran dry on the %s leg at %s",
                        what,
                        leg[0],
                        tug.position());
                switch (leg[0]) {
                    case DOWN -> {
                        pilot[0].setInput(tug.getDeltaMovement().y < BRAKE_SPEED ? Inputs.JUMP : Input.EMPTY);
                        if (tug.onGround() && tug.getY() <= floorY + 0.5) {
                            pilot[0].setInput(Inputs.FORWARD);
                            leg[0] = Leg.OUT;
                        }
                    }
                    case OUT -> {
                        tug.setYRot(EAST);
                        if (tug.getX() >= foot.x + ACROSS - STOP_SHORT) {
                            pilot[0].setInput(Input.EMPTY);
                            pilot[0].player().stopRiding();
                            pilot[0].teleportTo(level, tug.position().add(1.5, 0, 0), WEST, 0f);
                            pilot[0].player()
                                    .setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
                            leg[0] = Leg.HOOK;
                        }
                    }
                    case HOOK -> {
                        expect(helper, use(pilot[0], tug) == InteractionResult.SUCCESS, "%s: picking the tug", what);
                        expect(helper, use(pilot[0], towed) == InteractionResult.SUCCESS, "%s: hooking", what);
                        expect(helper, PodTowing.isTowed(towed), "%s is on the tug's cable", what);
                        expect(helper, pilot[0].player().startRiding(tug, true, false), "%s: boarding again", what);
                        tug.setYRot(WEST);
                        pilot[0].setInput(Inputs.FORWARD);
                        leg[0] = Leg.BACK;
                    }
                    case BACK -> {
                        tug.setYRot(WEST);
                        if (tug.getX() <= foot.x) {
                            pilot[0].setInput(Inputs.JUMP);
                            leg[0] = Leg.UP;
                        }
                    }
                    case UP -> {
                        pilot[0].setInput(Inputs.JUMP);
                        if (tug.getY() >= PAD_Y && towed.getY() >= PAD_Y - 10) {
                            expect(
                                    helper,
                                    PodTowing.isTowed(towed) && towed.hull() == hull[0],
                                    "%s comes up on the cable unharmed, hull %s of %s",
                                    what,
                                    towed.hull(),
                                    hull[0]);
                            LOGGER.info(
                                    "[tug-trip] {}: {} L of {} L left at the top",
                                    what,
                                    litres(tug),
                                    PodStats.of(tug).tankLitres());
                            end.run();
                            helper.succeed();
                        }
                    }
                }
            } catch (RuntimeException failed) {
                end.run();
                throw failed;
            }
        });
    }

    /** A 3 x 3 shaft from the pad down to a 3-high tunnel running east from its foot, in stone. */
    private static void carve(ServerLevel level, int floorY, int z) {
        RoomCarver.carve(level, SHAFT_X - 3, SHAFT_X + ACROSS + 6, floorY - 2, floorY + 4, z - 3, z + 3, Blocks.STONE);
        RoomCarver.carve(level, SHAFT_X - 3, SHAFT_X + 3, floorY, PAD_Y, z - 3, z + 3, Blocks.STONE);
        RoomCarver.carve(level, SHAFT_X - 1, SHAFT_X + ACROSS + 3, floorY, floorY + 2, z - 1, z + 1, Blocks.AIR);
        RoomCarver.carve(level, SHAFT_X - 1, SHAFT_X + 1, floorY, PAD_Y + 8, z - 1, z + 1, Blocks.AIR);
    }

    private static PodEntity spawn(ServerLevel level, EntityType<PodEntity> type, Vec3 at) {
        PodEntity pod = TestEntities.create(type, level);
        pod.setPos(at);
        if (!level.addFreshEntity(pod)) {
            throw new IllegalStateException("the level refused the pod");
        }
        return pod;
    }

    private static InteractionResult use(MockPlayer person, PodEntity pod) {
        return UseEntity.on(person.player(), pod.level(), InteractionHand.MAIN_HAND, pod);
    }

    private static float litres(PodEntity tug) {
        return tug.fuel()
                / PodTuning.DEFAULT.shell().fullFuel()
                * PodStats.of(tug).tankLitres();
    }
}
