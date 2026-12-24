package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.start.Stage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * {@code /deepcharter start layer_3} by one player, with one more who joins afterwards.
 * The crew's class dives and saves.
 */
public class LaterStartLayerThreeSoloClientTest extends LaterStartCases implements FabricClientGameTest {
    public LaterStartLayerThreeSoloClientTest() {
        super(Stage.LAYER_3, 1);
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        playTheStage(context);
    }
}
