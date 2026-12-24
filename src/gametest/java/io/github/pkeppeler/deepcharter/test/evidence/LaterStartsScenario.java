package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.start.Stage;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** The later starts down to layer 3 (#2345). */
public class LaterStartsScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "later-starts";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        new LaterStartStills(this).record(context, Stage.LAYER_2, Stage.WRECK_FOUND, Stage.LAYER_3);
    }
}
