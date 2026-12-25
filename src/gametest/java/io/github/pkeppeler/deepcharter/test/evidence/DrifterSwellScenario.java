package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.creature.DrifterVariant;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * Evidence scenario "drifter-swell" (#1212): the life of a jellyfish ({@link DrifterLife}). In order: it hangs in the
 * air; it comes at a person on foot, swells and bursts on them; seen from the side, it comes at a parked pod, swells
 * and bursts; near and far from the seat a swell is held as the noise stops; and it comes at a pod that drills, seen
 * from the seat.
 */
public class DrifterSwellScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "drifter-swell";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        DrifterLife.in(this, context, life -> {
            life.onFoot(DrifterVariant.JELLYFISH);
            PodEntity pod = life.seat();
            life.held(DrifterVariant.JELLYFISH, pod);
            life.fromTheSeat(DrifterVariant.JELLYFISH, pod);
        });
    }
}
