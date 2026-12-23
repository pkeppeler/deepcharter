package io.github.pkeppeler.deepcharter.test;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;

/** Layer-structure trials, part 4 of 4 ({@link StaleClientLightCases}). */
public class StaleClientLightTrialsDClientTest extends StaleClientLightCases implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        runCases(context);
    }

    @Override
    void cases(ClientGameTestContext context, TestServerContext server) {
        layerTrials(context, server, 3);
    }
}
