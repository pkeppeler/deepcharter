package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * Client GameTest on a real dedicated server: a pilot in a Mole in layer 1, beside the mock's, reads the
 * scanner HUD with the pod lifted clear of the signal decay. The crossing into layer 2 from the same start
 * is {@link TwoPlayerClientTest}'s.
 */
public class TwoPlayerScannerClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            TwoPlayerClientTest.readScannerInLayerOne(context, two);
        }
    }
}
