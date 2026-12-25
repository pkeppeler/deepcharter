package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.creature.DrifterVariant;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** Evidence scenario "drifter-sac" (#1205): the life of a spore sac ({@link DrifterLife}). */
public class DrifterSacScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "drifter-sac";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        DrifterLife.of(this, context, DrifterVariant.SAC);
    }
}
