package io.github.pkeppeler.deepcharter.test.evidence;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * Evidence scenario "drowned-tour" (#2162): the design tour's layer 4 stops alone, a flooded cavern of each zone of the
 * Drowned Deep, in the tour's world and with its settle and pins, as {@link HollowsTourScenario} shoots layer 3's.
 */
public class DrownedTourScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "drowned-tour";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        new DesignTourScenario().tour(context, this, DesignTourScenario.Stops.LAYER_FOUR);
    }
}
