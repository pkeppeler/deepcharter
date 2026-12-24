package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.start.Stage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * {@code /deepcharter start layer_2} by one player, with one more who joins afterwards.
 * The crew's class dives and saves.
 */
public class LaterStartLayerTwoSoloClientTest extends LaterStartCases implements FabricClientGameTest {
    public LaterStartLayerTwoSoloClientTest() {
        super(Stage.LAYER_2, 1);
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        playTheStage(context);
    }
}
