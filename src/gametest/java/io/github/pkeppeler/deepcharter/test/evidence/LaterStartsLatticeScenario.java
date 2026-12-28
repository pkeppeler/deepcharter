package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.start.Stage;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** The later start right before layer 5 (#2624). */
public class LaterStartsLatticeScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "later-starts-lattice";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        new LaterStartStills(this).record(context, Stage.LAYER_5);
    }
}
