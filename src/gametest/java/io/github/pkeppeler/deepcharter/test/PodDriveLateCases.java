package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.test.support.PodDrives;
import io.github.pkeppeler.deepcharter.test.support.PodDrives.Rig;
import io.github.pkeppeler.deepcharter.test.support.PodDrives.Stall;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.util.OptionalInt;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** What the two late-server drive classes share: the drive's length, the stall and the drive that hides a stop. */
abstract class PodDriveLateCases implements FabricClientGameTest {
    /** Long enough for a stall in the middle of it and the pod to recover after. */
    static final int STALL_DRIVE_TICKS = 90;

    /** Client ticks into a drive when a stall begins: past the settle, with the pod at speed. */
    static final int STALL_AT_TICK = 40;

    /** A server a few ticks late: the pod coasts through it. */
    static final int SHORT_STALL_TICKS = 3;

    /**
     * Moveless client ticks of a short stall with the server's own lateness on top of it (#1112): the tall world's
     * server ticks run long enough to add two. The glide draws all of them at full speed, and its tail covers a tick
     * more (#1408).
     */
    static final int LAGGED_STALL_TICKS = 5;

    /**
     * Client ticks of the stall that hides a stop: the keys are released one tick into it, so the server stops while
     * the client is blind.
     */
    static final int STOP_STALL_TICKS = 4;

    static final int STOP_RELEASE_TICK = STALL_AT_TICK - 1;

    /** Puts both pods on open ground, ridden, and lets them settle. */
    // seats-pod: seats the pilot and the mock in a Mole each
    static Rig rig(ClientGameTestContext context, TwoPlayerServer two) {
        PodMovementClientTest.moveToOpenGround(context, two);
        Rig rig = PodDrives.rig(context, two, PodMovementClientTest.mountBoth(two));
        context.waitTicks(10);
        return rig;
    }

    /** The stall that hides a stop ({@link #STOP_STALL_TICKS}). */
    static Stall stopStall() {
        return new Stall(STALL_AT_TICK, STOP_STALL_TICKS, OptionalInt.of(STOP_RELEASE_TICK), 0, true, false);
    }
}
