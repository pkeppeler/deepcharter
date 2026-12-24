package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.start.Stage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;

/** {@code /deepcharter start layer_4} by four players, with one more who joins afterwards. */
public class LaterStartLayerFourCrewClientTest extends LaterStartCases implements FabricClientGameTest {
    public LaterStartLayerFourCrewClientTest() {
        super(Stage.LAYER_4, 4);
    }
}
