package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.ore.GasHazard;
import io.github.pkeppeler.deepcharter.pod.HardLanding;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodCoolant;
import io.github.pkeppeler.deepcharter.pod.PodCoolantTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodHeatShield;
import io.github.pkeppeler.deepcharter.pod.PodHeatShieldTuning;
import io.github.pkeppeler.deepcharter.pod.PodLiner;
import io.github.pkeppeler.deepcharter.pod.PodLinerTuning;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.pod.PodSounder;
import io.github.pkeppeler.deepcharter.pod.PodSounderTuning;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;

/**
 * What the rock does to one pod on one dive (#2316). How often it strikes is the survey's ({@link CaveOre.Danger}).
 * What a strike costs is the game's own sum, asked of the pod with its parts on, so a part that softens a blow counts
 * here the day it does. What the pilot makes of it is in {@link Assumption}.
 *
 * <p>The rack and the coolant run down by what is due on average: a pod whose rack pays for eight openings meets the
 * ninth bare.
 */
final class Hazards {
    /**
     * (A) Bricks a liner lays for each opening of lava, and the openings that get past it for each slab between two of
     * its rings. From the bore bot (docs/design/mechanics.md, "The heat shield vs. the ladder"): 14 bricks and 0.24
     * contacts in a bore that opens lava about six times, with a ring every 3 slabs.
     */
    static final double LINER_BRICKS = 2.5;

    static final double LINER_MISS_PER_SLAB = 0.0135;

    private static final double TICKS_PER_SECOND = 20;

    private final Pilot pilot;
    private final RealPods.Fit fit;
    private final PodEntity pod;
    private final HullChance hull;
    private double bricks;
    private double quenches;
    private double quenched;
    private double paused;
    private double harm;

    Hazards(Pilot pilot, RealPods.Fit fit) {
        this.pilot = pilot;
        this.fit = fit;
        this.pod = fit.pod();
        this.hull = new HullChance(fit.stats().maxHull());
        // Bricks are pressed from the spoil that only a hopper keeps.
        boolean hopper = PodComponents.effectiveTier(pod, ComponentTrack.SPOIL_HOPPER) > 0;
        bricks = hopper ? PodLiningTuning.DEFAULT.brickCapacity() : 0;
        quenches = PodCoolant.capacity(pod);
        hull.hit(1, pilot.get(Assumption.HULL_LOST));
    }

    HullChance hull() {
        return hull;
    }

    /** Lava cells quenched so far, for the pump's bill. */
    double quenched() {
        return quenched;
    }

    /** Seconds that the drill has waited since the last call, for the sounder to bleed a pocket. */
    double takePause() {
        double seconds = paused;
        paused = 0;
        return seconds;
    }

    /** Hull that gas, lava and falls take on average from a dive that nothing cuts short. */
    double harm() {
        return harm;
    }

    private void hit(double times, double points) {
        harm += times * points;
        hull.hit(times, points);
    }

    /** One row further down, {@code depth} metres under the surface. */
    void row(ZoneOre zone, int depth) {
        gas(zone.danger().gasPerRow(), depth, 1, true);
        lava(zone.danger().lavaPerRow());
        double sink = HardLanding.freeFallSpeed(zone.danger().fallBlocks());
        hit(
                zone.danger().fallsPerRow() * pilot.get(Assumption.LANDINGS_MISSED),
                HardLanding.hullDamage(fit.stats(), sink, 1f));
    }

    /** One ore taken off a wall, out of a slab bored sideways. */
    void ore(ZoneOre zone, int depth) {
        int sounder = PodSounder.tier(pod);
        boolean hearsAside =
                sounder > 0 && PodSounderTuning.DEFAULT.tier(sounder).sideReach() > 0;
        gas(zone.danger().gasPerOre(), depth, fit.chassis().sidewaysBlastShare(), hearsAside);
        lava(zone.danger().lavaPerOre());
    }

    private void gas(double pockets, int depth, float share, boolean heard) {
        double met = PodSounder.tier(pod) > 0 && heard ? pockets * (1 - pilot.get(Assumption.GAS_HEARD)) : pockets;
        hit(met, gasHit(fit, depth, share));
        paused += met * PodSounder.bleedPauseTicks(pod) / TICKS_PER_SECOND;
    }

    /** Hull that one pocket, {@code depth} metres down, costs the pod whose drill opens it. */
    static float gasHit(RealPods.Fit fit, int depth, float share) {
        float blast = GasHazard.damage(depth, PodComponents.radiatorRatio(fit.pod())) * share;
        return PodSounder.drilledBlast(fit.pod(), blast);
    }

    /** Hull that {@code seconds} in lava cost a pod with nothing between. */
    static double lavaHit(RealPods.Fit fit, double seconds) {
        return seconds * LayerTuning.DEFAULT.lavaHullPerSecond() * PodComponents.radiatorRatio(fit.pod());
    }

    private void lava(double openings) {
        double met = openings;
        int liner = PodLiner.tier(pod);
        if (liner > 0) {
            double held = Math.min(met, bricks / LINER_BRICKS);
            bricks -= held * LINER_BRICKS;
            met -= held
                    * Math.max(
                            0,
                            1
                                    - LINER_MISS_PER_SLAB
                                            * PodLinerTuning.DEFAULT.tier(liner).ringEverySlabs());
        }
        int coolant = PodCoolant.tier(pod);
        if (coolant > 0) {
            PodCoolantTuning.Tier spec = PodCoolantTuning.DEFAULT.tier(coolant);
            double doused = Math.min(met, quenches);
            quenches -= doused;
            quenched += doused;
            met -= doused;
            // A rack that quenches ahead of the drill meets no lava; the others burn until the nozzles fire.
            burn(doused, spec.slabsAhead() > 0 ? 0 : spec.primeTicks() / TICKS_PER_SECOND);
        }
        burn(met, pilot.get(Assumption.LAVA_SECONDS));
    }

    /** {@code times} contacts with lava of {@code seconds} each: the shield's bricks first, then the hull. */
    private void burn(double times, double seconds) {
        double burned = lavaHit(fit, seconds);
        double due = times * burned;
        if (due <= 0) {
            return;
        }
        int shield = PodHeatShield.tier(pod);
        if (shield > 0) {
            float hullPerBrick = PodHeatShieldTuning.DEFAULT.tier(shield).hullPerBrick();
            double soaked = Math.min(due, bricks * hullPerBrick);
            bricks -= soaked / hullPerBrick;
            hit(times * (1 - soaked / due), burned);
            return;
        }
        hit(times, burned);
    }
}
