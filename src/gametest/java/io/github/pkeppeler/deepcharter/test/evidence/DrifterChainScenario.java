package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.creature.DrifterVariant;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** Evidence scenario "drifter-chain" (#1206): the life of a chain ({@link DrifterLife}). */
public class DrifterChainScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "drifter-chain";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        DrifterLife.of(this, context, DrifterVariant.CHAIN);
    }
}
