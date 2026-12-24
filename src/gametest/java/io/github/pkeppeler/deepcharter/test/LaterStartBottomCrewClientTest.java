package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.start.Stage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;

/** {@code /deepcharter start layer_4_bottom} by four players, with one more who joins afterwards. */
public class LaterStartBottomCrewClientTest extends LaterStartCases implements FabricClientGameTest {
    public LaterStartBottomCrewClientTest() {
        super(Stage.LAYER_4_BOTTOM, 4);
    }
}
