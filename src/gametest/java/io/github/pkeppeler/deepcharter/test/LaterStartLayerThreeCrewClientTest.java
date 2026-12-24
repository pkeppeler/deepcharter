package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.start.Stage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;

/** {@code /deepcharter start layer_3} by four players, with one more who joins afterwards. */
public class LaterStartLayerThreeCrewClientTest extends LaterStartCases implements FabricClientGameTest {
    public LaterStartLayerThreeCrewClientTest() {
        super(Stage.LAYER_3, 4);
    }
}
