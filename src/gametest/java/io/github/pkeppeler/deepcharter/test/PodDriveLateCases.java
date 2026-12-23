package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.test.support.PodDrives;
import io.github.pkeppeler.deepcharter.test.support.PodDrives.Rig;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** What the two late-server drive classes share: the drive's length, the stall and the rig. */
abstract class PodDriveLateCases implements FabricClientGameTest {
    /** Long enough for a stall in the middle of it and the pod to recover after. */
    static final int STALL_DRIVE_TICKS = 90;

    /** Client ticks into a drive when a stall begins: past the settle, with the pod at speed. */
    static final int STALL_AT_TICK = 40;

    /**
     * Moveless client ticks of a short stall with the server's own lateness on top of it (#1112): the tall world's
     * server ticks run long enough to add two. The glide draws all of them at full speed, and its tail covers a tick
     * more (#1408).
     */
    static final int LAGGED_STALL_TICKS = 5;

    /** Puts both pods on open ground, ridden, and lets them settle. */
    // seats-pod: seats the pilot and the mock in a Mole each
    static Rig rig(ClientGameTestContext context, TwoPlayerServer two) {
        PodMovementClientTest.moveToOpenGround(context, two);
        Rig rig = PodDrives.rig(context, two, PodMovementClientTest.mountBoth(two));
        context.waitTicks(10);
        return rig;
    }
}
