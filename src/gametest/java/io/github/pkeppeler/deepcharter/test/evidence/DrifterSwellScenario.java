package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.creature.DrifterVariant;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** Evidence scenario "drifter-swell" (#1212): the life of a jellyfish ({@link DrifterLife}). */
public class DrifterSwellScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "drifter-swell";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        DrifterLife.of(this, context, DrifterVariant.JELLYFISH);
    }
}
