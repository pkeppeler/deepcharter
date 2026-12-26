package io.github.pkeppeler.deepcharter.test.evidence;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * Evidence scenario "lattice-tour" (#2563): the design tour's layer 5 stops alone, a cavern of each zone of the Lattice, in
 * the tour's world and with its settle and pins, as {@link HollowsTourScenario} shoots layer 3's.
 */
public class LatticeTourScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "lattice-tour";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        new DesignTourScenario().tour(context, this, DesignTourScenario.Stops.LAYER_FIVE);
    }
}
