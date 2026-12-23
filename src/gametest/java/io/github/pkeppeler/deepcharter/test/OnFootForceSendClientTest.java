package io.github.pkeppeler.deepcharter.test;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.core.registries.BuiltInRegistries;

/**
 * Client GameTest for #1317 ({@link OnFootForceSendCases}): a real client dropped onto each of our blocks, standing and
 * walking on them, makes vanilla's server log no force-send line.
 *
 * <p>Jumping is left out: vanilla's check is a false alarm on a jump's take-off and landing, with none of our blocks
 * near. So is a lagging server, which makes the line on plain stone too (#1343): the render distance is small, so the
 * server generates nothing far off, and the player is counted only once the client holds every chunk in view and the
 * server is calm. Each step records the server's slowest tick, so a red run tells lag from a block disagreement.
 */
public class OnFootForceSendClientTest extends OnFootForceSendCases implements FabricClientGameTest {
    private static final int STAND_TICKS = 60;
    /** Past one of vanilla's 200-tick windows between lines. */
    private static final int LONG_STAND_TICKS = 220;

    private static final int LAPS = 4;
    private static final int LAP_TICKS = 15;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        runCheck(context);
    }

    @Override
    void measure(ClientGameTestContext context, TestServerContext server, int floor, Steps steps) {
        for (Patch patch : PATCHES) {
            dropOnto(context, server, floor, patch);
            context.waitTicks(STAND_TICKS); // tick-wait: standing on the block, with the position reminders
            steps.end(BuiltInRegistries.BLOCK.getKey(patch.block()).getPath());
        }
        dropOnto(context, server, floor, PATCHES.getLast());
        context.waitTicks(LONG_STAND_TICKS); // tick-wait: a cooldown window of standing
        steps.end("long stand");
        for (int lap = 0; lap < LAPS; lap++) {
            context.getInput().holdKeyFor(options -> options.keyUp, LAP_TICKS);
            context.getInput().holdKeyFor(options -> options.keyLeft, LAP_TICKS);
            context.getInput().holdKeyFor(options -> options.keyDown, LAP_TICKS);
            context.getInput().holdKeyFor(options -> options.keyRight, LAP_TICKS);
        }
        steps.end("laps");
    }
}
