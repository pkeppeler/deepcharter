package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.start.Stage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** {@code /deepcharter start layer_2} by four players, with one more who joins afterwards. */
public class LaterStartLayerTwoCrewClientTest extends LaterStartCases implements FabricClientGameTest {
    public LaterStartLayerTwoCrewClientTest() {
        super(Stage.LAYER_2, 4);
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        playTheStage(context);
    }
}
