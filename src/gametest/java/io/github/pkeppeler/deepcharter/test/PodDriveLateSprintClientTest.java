package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodSteeringTuning;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.PacketJitter;
import io.github.pkeppeler.deepcharter.test.support.PodDrives;
import io.github.pkeppeler.deepcharter.test.support.PodDrives.Drive;
import io.github.pkeppeler.deepcharter.test.support.PodDrives.Moveless;
import io.github.pkeppeler.deepcharter.test.support.PodDrives.Rig;
import io.github.pkeppeler.deepcharter.test.support.PodDrives.Stall;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Comparator;
import java.util.OptionalInt;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest for #1041, #1112 and #1408: a sprinting pod, and a pod stopped during a stall, through a server that
 * runs late, with a Mole and with the best engine, judged as {@link PodDriveLateClientTest} judges the flat cruises.
 */
public class PodDriveLateSprintClientTest extends PodDriveLateCases implements FabricClientGameTest {
    /** The chassis that works the best engine: the fastest a pod drives. */
    private static final Chassis TOP_CHASSIS = Chassis.all().stream()
            .max(Comparator.comparingInt(chassis -> chassis.cap(ComponentTrack.ENGINE)))
            .orElseThrow();

    private static final int TOP_ENGINE_TIER = TOP_CHASSIS.cap(ComponentTrack.ENGINE);

    /**
     * Client ticks of the stall that hides a stop: the keys are released one tick into it, so the server stops while
     * the client is blind.
     */
    private static final int STOP_STALL_TICKS = 4;

    private static final int STOP_RELEASE_TICK = STALL_AT_TICK - 1;

    private static final Logger LOGGER = LoggerFactory.getLogger(PodDriveLateSprintClientTest.class);

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            Rig rig = rig(context, two);

            double speed = PodTuning.DEFAULT.movement().horizontalSpeed();
            PacketJitter.start();
            try {
                PodDrives.drive(
                        context,
                        rig,
                        Drive.sprint(
                                "sprint drive through a lagging server stall",
                                STALL_DRIVE_TICKS,
                                speed * PodSteeringTuning.DEFAULT.sprintBoost(),
                                true,
                                new Moveless(STALL_AT_TICK, LAGGED_STALL_TICKS)));
                PodDrives.drive(
                        context,
                        rig,
                        Drive.forward(
                                "flat drive stopped during a server stall",
                                STALL_DRIVE_TICKS,
                                speed,
                                false,
                                false,
                                stopStall()));
            } finally {
                PacketJitter.stop();
                PodDrives.releaseAll(context, rig);
            }
            expectTopTierSprint(context, two, rig);
        }
    }

    /** The stall that hides a stop ({@link #STOP_STALL_TICKS}). */
    private static Stall stopStall() {
        return new Stall(STALL_AT_TICK, STOP_STALL_TICKS, OptionalInt.of(STOP_RELEASE_TICK), 0, true, false);
    }

    /** The fastest a pod drives, through the lagging stall and through a stop hidden by a stall (#1408). */
    private static void expectTopTierSprint(ClientGameTestContext context, TwoPlayerServer two, Rig moles) {
        Rig rig = PodDrives.rig(context, two, mountTopTier(context, two, moles));
        context.waitTicks(10);
        double speed = two.server().computeOnServer(server -> {
            PodEntity pod = TestEntities.require(server.overworld(), rig.ownPodId(), PodEntity.class);
            return (double) PodStats.of(pod).horizontalSpeed();
        });
        double sprint = speed * PodSteeringTuning.DEFAULT.sprintBoost();
        LOGGER.info(
                "PodDriveLateSprintClientTest: engine tier {} drives at {}, sprints at {}",
                TOP_ENGINE_TIER,
                speed,
                sprint);
        PacketJitter.start();
        try {
            PodDrives.drive(
                    context,
                    rig,
                    Drive.sprint(
                            "tier " + TOP_ENGINE_TIER + " sprint drive through a lagging server stall",
                            STALL_DRIVE_TICKS,
                            sprint,
                            true,
                            new Moveless(STALL_AT_TICK, LAGGED_STALL_TICKS)));
            PodDrives.drive(
                    context,
                    rig,
                    Drive.sprint(
                            "tier " + TOP_ENGINE_TIER + " sprint stopped during a server stall",
                            STALL_DRIVE_TICKS,
                            sprint,
                            false,
                            stopStall()));
        } finally {
            PacketJitter.stop();
            PodDrives.releaseAll(context, rig);
        }
    }

    /** Swaps both Moles for top-tier pods under their riders; returns the mock's. */
    // seats-pod: seats both riders in new pods
    private static int mountTopTier(ClientGameTestContext context, TwoPlayerServer two, Rig moles) {
        int mockPodId = two.server().computeOnServer(server -> {
            topTierPod(server, moles.ownPodId());
            return topTierPod(server, moles.mockPodId());
        });
        ClientWait.until(
                context,
                "the client riding a top-tier pod",
                client -> TestEntities.vehicle(ClientSession.player(client)).getType()
                        == PodRegistry.typeOf(TOP_CHASSIS));
        return mockPodId;
    }

    /** Server only: one Mole for a {@link #TOP_CHASSIS} pod with a {@link #TOP_ENGINE_TIER} engine; returns its id. */
    private static int topTierPod(MinecraftServer server, int moleId) {
        ServerLevel level = server.overworld();
        PodEntity mole = TestEntities.require(level, moleId, PodEntity.class);
        if (!(mole.getControllingPassenger() instanceof ServerPlayer rider)) {
            throw new AssertionError("no player rides the Mole " + moleId);
        }
        Vec3 at = mole.position();
        rider.stopRiding();
        mole.discard();
        PodEntity pod = TestEntities.create(PodRegistry.typeOf(TOP_CHASSIS), level);
        pod.setPos(at);
        level.addFreshEntity(pod);
        ScannerPods.fit(server, rider, pod, ComponentTrack.ENGINE, TOP_ENGINE_TIER);
        int tier = PodComponents.effectiveTier(pod, ComponentTrack.ENGINE);
        require(
                tier == TOP_ENGINE_TIER,
                "the " + TOP_CHASSIS.id() + " works its engine at tier " + tier + ", not " + TOP_ENGINE_TIER);
        require(rider.startRiding(pod), "the rider could not mount the " + TOP_CHASSIS.id());
        return pod.getId();
    }
}
