package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.PodDrives.SETTLE_TICKS;
import static io.github.pkeppeler.deepcharter.test.support.PodDrives.onClient;
import static io.github.pkeppeler.deepcharter.test.support.PodDrives.serverPosition;
import static io.github.pkeppeler.deepcharter.test.support.PodDrives.standsAt;

import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientTestWatchdog;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.PodDrives;
import io.github.pkeppeler.deepcharter.test.support.PodDrives.Rig;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.PositionAndRotation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.phys.Vec3;

/** What the two classes of what a server does to a pod share: the start, the wait for a move and the glide's target. */
abstract class PodDriveSmoothCases implements FabricClientGameTest {
    /** Client ticks a push is watched: long enough for the largest eased gap to close. */
    static final int PUSH_TICKS = 90;

    /**
     * Client ticks a push beyond the snap gap has to arrive in: it glides over {@code steps} ticks as it always did.
     */
    static final int SNAP_TICKS = 5;

    /**
     * Seconds to wait for the client to take a move: well inside {@link ClientTestWatchdog}'s limit, so a lost move
     * fails by name.
     */
    private static final int MOVE_TAKEN_SECONDS = 30;

    /** Puts both pods on open ground, ridden, and lets them settle. */
    // seats-pod: seats the pilot and the mock in a Mole each
    static Rig rig(ClientGameTestContext context, TwoPlayerServer two) {
        PodMovementClientTest.moveToOpenGround(context, two);
        Rig rig = PodDrives.rig(context, two, PodMovementClientTest.mountBoth(two));
        context.waitTicks(10);
        return rig;
    }

    /** Puts the pilot's pod back on its start and waits for the client to draw it there, still. */
    static void returnToStart(ClientGameTestContext context, Rig rig) {
        rig.two().server().runOnServer(server -> PodDrives.put(server.overworld(), rig.ownPodId(), rig.ownStart()));
        ClientWait.until(
                context,
                "the pilot's pod standing at its start",
                () -> context.computeOnClient(client -> standsAt(client, rig.ownPodId(), rig.ownStart())),
                () -> "own pod on the client " + onClient(context, rig.ownPodId()) + ", on the server "
                        + serverPosition(rig.two(), rig.ownPodId()) + ", for " + rig.ownStart());
        context.waitTicks(SETTLE_TICKS);
    }

    /**
     * Waits, for up to {@link #MOVE_TAKEN_SECONDS}, until the client takes the server's move of the pilot's pod from
     * {@code from} to {@code to}: the place it glides the pod to lies nearer {@code to}. The checks count their ticks
     * from here, not from the move, so a client that gets the move late (a slow runner) is not judged for it (#1590),
     * and one that never gets it fails by name.
     */
    static void awaitMoveTaken(ClientGameTestContext context, Rig rig, Vec3 from, Vec3 to, String what) {
        ClientWait.until(
                context,
                "the client to take " + what,
                MOVE_TAKEN_SECONDS,
                () -> context.computeOnClient(client -> {
                    Vec3 target = target(client, rig.ownPodId());
                    return target.distanceTo(to) < target.distanceTo(from);
                }),
                () -> "the client gliding the pod to "
                        + context.computeOnClient(client -> target(client, rig.ownPodId())) + ", drawing it at "
                        + onClient(context, rig.ownPodId()) + ", the server at "
                        + serverPosition(rig.two(), rig.ownPodId())
                        + ", for a move from " + from + " to " + to);
    }

    /**
     * The place the client glides the pod to: the latest move the server sent it. A glide that has ended has no target
     * and draws the pod on that move.
     */
    static Vec3 target(Minecraft client, int podId) {
        Entity pod = TestEntities.require(ClientLight.clientLevel(client), podId);
        InterpolationHandler glide =
                Objects.requireNonNull(pod.getInterpolation(), "a client pod is drawn by its glide");
        PositionAndRotation target = glide.target();
        return target == null ? pod.position() : target.position();
    }
}
