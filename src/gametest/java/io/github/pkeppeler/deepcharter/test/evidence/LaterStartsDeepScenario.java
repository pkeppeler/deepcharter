package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.start.Stage;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** The later starts in layers 4 and 5 (#2345, #2624). */
public class LaterStartsDeepScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "later-starts-deep";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        new LaterStartStills(this).record(context, Stage.LAYER_4, Stage.LAYER_4_BOTTOM, Stage.LAYER_5);
    }
}
