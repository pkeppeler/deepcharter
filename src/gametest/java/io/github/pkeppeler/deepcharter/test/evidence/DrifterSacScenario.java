package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.creature.DrifterVariant;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * Evidence scenario "drifter-sac" (#1205): the life of a spore sac ({@link DrifterLife}). In order: it breathes; it
 * comes at a person on foot, panting, holds its breath as it swells, and bursts on them; the same seen from the side,
 * at a parked pod; near and far from the seat a swell is held as the noise stops, sinks back, and it breathes again;
 * and it comes at a pod that drills, seen from the seat.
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
            PodEntity pod = life.seat();
            life.held(DrifterVariant.SAC, pod);
            life.fromTheSeat(DrifterVariant.SAC, pod);
        });
    }
}
