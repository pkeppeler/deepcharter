package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;

/**
 * Whether a pod is ready for a layer (#2316): a normal dive there comes home with a good haul, with tank to spare and
 * with a small chance of a wreck. How good, how much and how small are in {@link Assumption}. A normal dive is the
 * average over the whole layer: its first zone alone is mostly open cave and would wave a stock Mole through.
 *
 * @param haul  what a dive brings in after costs, as a share of what the layer's own pod does with its best main parts
 *              and nothing to hurt it
 * @param spare the share of the tank left on landing
 * @param wreck the chance of a wreck
 */
record Ready(double haul, double spare, double wreck) {
    static Ready forLayer(RealPods.Fit fit, Digging.Ground ground) {
        Digging.Work work = Digging.wholeLayer(fit, ground);
        Digging.Work best = Digging.wholeLayer(Dives.bestPod(ground.layer()), ground.withoutDanger());
        return new Ready(work.dollarsADive() / best.dollarsADive(), work.spare(), work.wrecked());
    }

    boolean is(Pilot pilot) {
        return haul >= pilot.get(Assumption.READY_HAUL)
                && spare >= pilot.get(Assumption.READY_TANK)
                && wreck <= pilot.get(Assumption.READY_WRECK);
    }

    /** (A) The least step that a pilot saves for, as a share of what the layer asks: the user's least for a payoff. */
    private static final double WORTHWHILE = 0.05;

    /** True when a figure that {@code was} short is enough now, or a worthwhile step closer. */
    boolean mends(Ready was, Pilot pilot) {
        return mends(was.haul, haul, pilot.get(Assumption.READY_HAUL))
                || mends(was.spare, spare, pilot.get(Assumption.READY_TANK))
                || mends(-was.wreck, -wreck, -pilot.get(Assumption.READY_WRECK));
    }

    private static boolean mends(double was, double is, double asked) {
        return was < asked && (is >= asked || is - was >= WORTHWHILE * Math.abs(asked));
    }

    /** A layer asks for its own chassis, whatever parts are on a smaller one. */
    static boolean chassisFits(Chassis chassis, int layer) {
        return layer <= CampaignBands.lastLayer()
                && chassis.tierCap() >= CaveSurvey.podOf(layer).tierCap();
    }
}
