package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.start.Stage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;

/** {@code /deepcharter start layer_4} by one player, with one more who joins afterwards. */
public class LaterStartLayerFourSoloClientTest extends LaterStartCases implements FabricClientGameTest {
    public LaterStartLayerFourSoloClientTest() {
        super(Stage.LAYER_4, 1);
    }
}
