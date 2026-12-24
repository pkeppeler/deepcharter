package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.start.Stage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** {@code /deepcharter start wreck_found} by four players, with one more who joins afterwards. */
public class LaterStartWreckCrewClientTest extends LaterStartCases implements FabricClientGameTest {
    public LaterStartWreckCrewClientTest() {
        super(Stage.WRECK_FOUND, 4);
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        playTheStage(context);
    }
}
