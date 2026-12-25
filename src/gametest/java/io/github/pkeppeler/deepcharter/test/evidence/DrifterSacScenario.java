package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.creature.DrifterVariant;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * Evidence scenario "drifter-sac" (#1205): the life of a spore sac ({@link DrifterLife}): it breathes; it comes at a
 * person on foot, panting, holds its breath as it swells, and bursts on them; the same seen from the side, at a
 * parked pod; and at a pod that drills, seen from the seat.
 */
public class DrifterSacScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "drifter-sac";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        DrifterLife.in(this, context, life -> {
            life.onFoot(DrifterVariant.SAC);
            life.fromTheSeat(DrifterVariant.SAC, life.seat());
        });
    }
}
