package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.start.Stage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;

/**
 * {@code /deepcharter start layer_4_bottom} by one player, with one more who joins afterwards.
 * The crew's class dives and saves.
 */
public class LaterStartBottomSoloClientTest extends LaterStartCases implements FabricClientGameTest {
    public LaterStartBottomSoloClientTest() {
        super(Stage.LAYER_4_BOTTOM, 1);
    }
}
