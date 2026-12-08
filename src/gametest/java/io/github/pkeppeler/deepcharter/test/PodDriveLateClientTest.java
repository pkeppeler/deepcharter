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
import io.github.pkeppeler.deepcharter.test.support.PodDrives.Lag;
import io.github.pkeppeler.deepcharter.test.support.PodDrives.Lateness;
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
 * Client GameTest for #1041 and #1112: a pod drives smoothly on a client through a server that runs late, judged by
 * {@link PodDrives} over {@link PacketJitter}'s irregular network, as {@link PodDriveSmoothClientTest} judges an
 * on-time one. A stall holds every move for a few client ticks and hands them over in one ({@link PacketJitter#stall});
 * a lag makes the connection slower ({@link PacketJitter#lag}). The lagging stall is counted in moveless ticks ({@link
 * Moveless}), so it lands on the jitter's skipped tick the same way in every run, and held to full speed, for a cruise,
 * a sprint and a sprint at the best engine (#1408). Stalls beyond 6 ticks are not covered: a longer one stands the pod
 * for the rest of it, and a gap over {@code snapGap} blocks glides over as before (ADR 0082).
 */
public class PodDriveLateClientTest implements FabricClientGameTest {
    /** Long enough for a stall in the middle of it and the pod to recover after. */
    private static final int STALL_DRIVE_TICKS = 90;

    /** Client ticks into a drive when a stall begins: past the settle, with the pod at speed. */
    private static final int STALL_AT_TICK = 40;

    /** A server a few ticks late: the pod coasts through it. */
    private static final int SHORT_STALL_TICKS = 3;

    /**
     * Moveless client ticks of a short stall with the server's own lateness on top of it (#1112): the tall world's
     * server ticks run long enough to add two. The glide draws all of them at full speed, and its tail covers a tick
     * more (#1408).
     */
    private static final int LAGGED_STALL_TICKS = 5;

    /** A server later than the pod coasts: the pod may stand a few ticks, but never lunges when the moves arrive. */
    private static final int LONG_STALL_TICKS = 6;

    /**
     * A connection that gets this many client ticks slower (#1112): the pod sees no move for that long, then a move a tick, each as stale
     * as the gap was long, so it has coasted past every move it gets and must go on, never turn back to the stale position.
     */
    private static final int SLOWER_TICKS = 2;

    /**
     * A server that runs {@link #SLOWER_TICKS} late for this many client ticks and then catches up: stale moves, then the rest in one
     * burst, the pattern behind CI's 0.0674533 (ADR 0082).
     */
    private static final int CATCH_UP_AFTER_TICKS = 4;

    /** Client ticks of the stall that hides a stop: the keys are released one tick into it, so the server stops while the client is blind. */
    private static final int STOP_STALL_TICKS = 4;

    private static final int STOP_RELEASE_TICK = STALL_AT_TICK - 1;

    /** The chassis that works the best engine: the fastest a pod drives. */
    private static final Chassis TOP_CHASSIS = Chassis.all().stream()
            .max(Comparator.comparingInt(Chassis::tierCap))
            .orElseThrow();

    private static final int TOP_ENGINE_TIER = Math.min(ComponentTrack.ENGINE.maxTier(), TOP_CHASSIS.tierCap());

    private static final Logger LOGGER = LoggerFactory.getLogger(PodDriveLateClientTest.class);

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            PodMovementClientTest.moveToOpenGround(context, two);
            Rig rig = PodDrives.rig(context, two, PodMovementClientTest.mountBoth(two));
            context.waitTicks(10);

            double speed = PodTuning.DEFAULT.movement().horizontalSpeed();
            PacketJitter.start();
            try {
                flat(
                        context,
                        rig,
                        speed,
                        "a short server stall",
                        true,
                        Stall.through(STALL_AT_TICK, SHORT_STALL_TICKS));
                flat(
                        context,
                        rig,
                        speed,
                        "a server that runs late and catches up",
                        true,
                        new Lag(STALL_AT_TICK, SLOWER_TICKS, OptionalInt.of(CATCH_UP_AFTER_TICKS)));
                flat(
                        context,
                        rig,
                        speed,
                        "a connection that gets slower",
                        true,
                        new Lag(STALL_AT_TICK, SLOWER_TICKS, OptionalInt.empty()));
                flat(
                        context,
                        rig,
                        speed,
                        "a lagging server stall",
                        true,
                        new Moveless(STALL_AT_TICK, LAGGED_STALL_TICKS));
                flat(context, rig, speed, "a long server stall", false, Stall.through(STALL_AT_TICK, LONG_STALL_TICKS));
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
                "PodDriveLateClientTest: engine tier {} drives at {}, sprints at {}", TOP_ENGINE_TIER, speed, sprint);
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

    /** The stall that hides a stop ({@link #STOP_STALL_TICKS}). */
    private static Stall stopStall() {
        return new Stall(STALL_AT_TICK, STOP_STALL_TICKS, OptionalInt.of(STOP_RELEASE_TICK), 0, true, false);
    }

    /** A flat drive through {@code late}, held to the steady floor when {@code steady}. */
    private static void flat(
            ClientGameTestContext context, Rig rig, double speed, String through, boolean steady, Lateness late) {
        PodDrives.drive(
                context,
                rig,
                Drive.forward("flat drive through " + through, STALL_DRIVE_TICKS, speed, steady, false, late));
    }
}
