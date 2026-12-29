package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.creature.LimpetTuning;
import io.github.pkeppeler.deepcharter.creature.listener.ListenerTuning;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryTuning;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.ore.GasHazard;
import io.github.pkeppeler.deepcharter.pod.DampedHead;
import io.github.pkeppeler.deepcharter.pod.HardLanding;
import io.github.pkeppeler.deepcharter.pod.HotRock;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodCoolant;
import io.github.pkeppeler.deepcharter.pod.PodCoolantTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodHeatShield;
import io.github.pkeppeler.deepcharter.pod.PodHeatShieldTuning;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.pod.PodLiner;
import io.github.pkeppeler.deepcharter.pod.PodLinerTuning;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import io.github.pkeppeler.deepcharter.pod.PodPress;
import io.github.pkeppeler.deepcharter.pod.PodPressTuning;
import io.github.pkeppeler.deepcharter.pod.PodSounder;
import io.github.pkeppeler.deepcharter.pod.PodSounderTuning;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodSteeringTuning;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import java.util.Map;
import java.util.Objects;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What the rock does to one pod on one dive (#2316). How often it strikes is the survey's ({@link CaveOre.Danger}).
 * What a strike costs is the game's own sum, asked of the pod with its parts on, so a part that softens a blow counts
 * here the day it does. What the pilot makes of it is in {@link Assumption}.
 *
 * <p>The rack and the coolant run down by what is due on average: a pod whose rack pays for eight openings meets the
 * ninth bare. The pump fills the coolant for every dive, and the rack gets only what the hopper's spoil makes (#2311).
 */
public final class Hazards {
    private static final double TICKS_PER_SECOND = 20;

    /**
     * The share of a dive in which a Recovery unit could come, by zone: 20 bores in each, as {@code RecoveryDiveTest}
     * measured them. High in the layer a pod's own shaft is too short for one to have come by.
     */
    private static final Map<String, Double> RECOVERY_OPEN =
            Map.of("cinder_crust", 0.50, "arteries", 0.81, "checkpoint", 0.95);
    /** Seconds from the clamp until a pilot has the drill key down. */
    private static final double RECOVERY_ANSWER = 2;

    private final Pilot pilot;
    private final RealPods.Fit fit;
    private final PodEntity pod;
    private final HullChance hull;
    private final double racked;
    private final double ballast;
    private double bricks;
    private double quenches;
    private double quenched;
    private double paused;
    private double harm;
    private double carried;
    private double carriedFor;
    /** Seconds the drill has worked. */
    private double drilled;

    /** How many times as fast as at the top lava burns the pod where it is. */
    private double heat = 1;

    /** Blocks of spoil in the hopper's bay. */
    private double spoil;

    /** True with a hopper and a part that takes its bricks. With no such part the pilot dumps the spoil. */
    private final boolean brickMade;

    /**
     * @param racked  slag bricks at hand on leaving, of which the pod takes what its rack holds
     * @param ballast what the pod weighs more than it does
     */
    Hazards(Pilot pilot, RealPods.Fit fit, double racked, double ballast) {
        this.ballast = ballast;
        this.pilot = pilot;
        this.fit = fit;
        this.pod = fit.pod();
        this.hull = new HullChance(fit.stats().maxHull());
        // Bricks are pressed from the spoil that only a hopper keeps.
        brickMade = PodLining.hasHopper(pod)
                && Buy.USE_BRICK.stream().anyMatch(part -> PodComponents.effectiveTier(pod, part) > 0);
        this.racked = racked;
        bricks = brickMade ? Math.min(racked, room()) : 0;
        quenches = PodCoolant.capacity(pod);
        hull.hit(1, pilot.get(Assumption.HULL_LOST));
    }

    HullChance hull() {
        return hull;
    }

    /**
     * Slag bricks at hand for the next dive if the pod went home now: what is left in the rack, and what the hopper's
     * spoil makes, as far as the rack holds them. So a rack that burns more than a hopper makes runs down from dive to
     * dive, whatever its size.
     */
    double rackedAtHome() {
        if (!brickMade) {
            return racked;
        }
        return Math.min(room(), bricks + spoil / PodLiningTuning.DEFAULT.spoilPerBrick());
    }

    /** Slag bricks the pod and its pilot's pack take between them. */
    private int room() {
        return PodLining.rackSize(pod) + fit.packed();
    }

    /** What the hopper's spoil, the rack's bricks, the ballast and any dead weight weigh now. */
    double extraMass() {
        return ballast + fit.deadWeight() + storesMass();
    }

    private double storesMass() {
        PodLiningTuning lining = PodLiningTuning.DEFAULT;
        return spoil * lining.spoilMass() + bricks * lining.brickMass();
    }

    /** The pod has carried its spoil and bricks for {@code seconds} more. */
    void carry(double seconds) {
        carried += seconds * storesMass();
        carriedFor += seconds;
    }

    /** What the spoil and bricks weighed on average so far. */
    double stores() {
        return carriedFor == 0 ? storesMass() : carried / carriedFor;
    }

    /** The drill has bored {@code blocks} of waste rock: a hopper keeps them for brick while its bay has room. */
    void spoil(double blocks) {
        spoil += kept(blocks);
    }

    /**
     * A pilot with a brick press (#2508) stops for a batch once the bricks left would not pay for the next opening of
     * lava ({@link Assumption#PRESS_AT}). The pod stands still for it.
     */
    void press() {
        PodPressTuning tuning = PodPressTuning.DEFAULT;
        double takes = tuning.batch() * PodLiningTuning.DEFAULT.spoilPerBrick();
        while (brickMade
                && PodPress.fitted(pod)
                && bricks < pilot.get(Assumption.PRESS_AT) * bricksAnOpening()
                && bricks + tuning.batch() <= room()
                && spoil >= takes) {
            spoil -= takes;
            bricks += tuning.batch();
            paused += tuning.batchSeconds();
        }
    }

    /** The slag bricks that one opening of lava takes: the liner's, which meets it first, or else the shield's. */
    private double bricksAnOpening() {
        int liner = PodLiner.tier(pod);
        return liner > 0
                ? linerBricks(liner)
                : lavaHit(fit, heat, pilot.get(Assumption.LAVA_SECONDS))
                        / (PodHeatShieldTuning.DEFAULT
                                        .tier(PodHeatShield.tier(pod))
                                        .hullPerBrick()
                                * heat);
    }

    private double linerBricks(int tier) {
        return pilot.get(Assumption.LINER_BLOCKS)
                / PodLinerTuning.DEFAULT.tier(tier).cellsPerBrick();
    }

    /** What the hopper would keep of {@code blocks} more waste rock weighs. */
    double spoilMass(double blocks) {
        return kept(blocks) * PodLiningTuning.DEFAULT.spoilMass();
    }

    private double kept(double blocks) {
        return brickMade ? Math.min(blocks, PodLiningTuning.DEFAULT.spoilCapacity() - spoil) : 0;
    }

    /** Lava cells quenched so far, for the pump's bill. */
    double quenched() {
        return quenched;
    }

    /** Seconds that the drill has waited since the last call: for the sounder to bleed a pocket, and for the press. */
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

    /**
     * Limpets that a dive meets on average (#921) while the drill works {@code seconds} more, by the game's own rolls:
     * none in the first of them, then one each few seconds of drilling. Each is waited out or shed at its knock, long
     * before it cracks a seal, so it costs time and fuel ({@link #shedding}) and no hull.
     */
    double limpets(ZoneOre zone, double seconds) {
        LimpetTuning tuning = LimpetTuning.DEFAULT;
        double before = Math.max(drilled * TICKS_PER_SECOND, tuning.warmTicks());
        drilled += seconds;
        double now = Math.max(drilled * TICKS_PER_SECOND, tuning.warmTicks());
        double rolls = Math.floor(now / tuning.checkTicks()) - Math.floor(before / tuning.checkTicks());
        return rolls * zone.danger().limpetChance();
    }

    /**
     * What it costs a pilot alone to be rid of one: seconds, and litres. A radiator lets them sprint the hull hot.
     * Without one they stop the drill as it stirs and wait till it gives up, which works in every zone: air is most
     * of the layer up in the deeper ones ({@link CaveSurvey#air}).
     */
    Shedding shedding() {
        PodStats stats = fit.stats();
        double idle = stats.idleLitresPerSecond();
        int hot = PodLimpets.heatSeconds(pod);
        if (hot > 0) {
            return new Shedding(
                    hot, hot * (stats.movingLitresPerSecond() * PodSteeringTuning.DEFAULT.sprintBurn() + idle));
        }
        double quiet = LimpetTuning.DEFAULT.calmTicks() / TICKS_PER_SECOND;
        return new Shedding(quiet, quiet * idle);
    }

    record Shedding(double seconds, double litres) {}

    /** Seconds that {@code seconds} of drilling take with the pod's own head: a damped one is slower in crystal. */
    double drilling(ZoneOre zone, double seconds) {
        double slower = DampedHead.fitted(pod) ? DampedHead.SLOWER - 1 : 0;
        return seconds * (1 + slower * zone.danger().crystal().share());
    }

    /**
     * What Listeners cost a pilot alone who drills {@code seconds} with a plain head (#928): each is waited out in
     * silence from its first tone, long before it cuts, so it costs time and no hull.
     */
    Shedding listeners(ZoneOre zone, double seconds) {
        ZoneOre.Crystal crystal = zone.danger().crystal();
        double woken = seconds / 60 * (DampedHead.fitted(pod) ? crystal.damped() : crystal.woken());
        ListenerTuning tuning = ListenerTuning.DEFAULT;
        double quiet = woken * (tuning.ringing().quietTicks() + tuning.body().giveUpTicks()) / TICKS_PER_SECOND;
        return new Shedding(quiet, quiet * fit.stats().idleLitresPerSecond());
    }

    /** The share of a dive through {@code zone}, one that has visits, in which a Recovery unit could come. */
    public static double recoveryOpen(String zone) {
        return Objects.requireNonNull(RECOVERY_OPEN.get(zone), "no share was measured for the zone");
    }

    /**
     * What Recovery units cost a pilot alone in {@code seconds} of a dive (#930): each is cut off with the drill before
     * it has an ore, so it costs time. A held pod burns nothing. It leaves out the pause after each visit, so it counts
     * too many of them in a dive that is long: too much time and never too little.
     */
    double recovery(ZoneOre zone, double seconds) {
        RecoveryTuning tuning = RecoveryTuning.DEFAULT;
        Double minutes = tuning.draw().minutes().get(zone.name());
        if (minutes == null) {
            return 0;
        }
        double visits = seconds / 60 / minutes * recoveryOpen(zone.name());
        return visits * (tuning.clamp().cutTicks() / TICKS_PER_SECOND + RECOVERY_ANSWER);
    }

    /** {@code part} of a row further down, {@code depth} metres under the surface. */
    void row(ZoneOre zone, int depth, double part) {
        heat = lavaTimes(fit, depth);
        gas(part * zone.danger().gasPerRow(), depth, 1, true);
        hotRock(zone, depth, part * zone.rockShare());
        lava(part * zone.danger().lavaPerRow(), part * zone.danger().blocksPerRow());
        double sink = HardLanding.freeFallSpeed(zone.danger().fallBlocks());
        hit(
                part * zone.danger().fallsPerRow() * pilot.get(Assumption.LANDINGS_MISSED),
                HardLanding.hullDamage(fit.stats(), sink, 1f));
    }

    /** {@code part} of an ore taken off a wall, out of slabs bored sideways. */
    void ore(ZoneOre zone, int depth, double part) {
        heat = lavaTimes(fit, depth);
        int sounder = PodSounder.tier(pod);
        boolean hearsAside =
                sounder > 0 && PodSounderTuning.DEFAULT.tier(sounder).sideReach() > 0;
        gas(part * zone.danger().gasPerOre(), depth, fit.chassis().sidewaysBlastShare(), hearsAside);
        hotRock(zone, depth, part * zone.slabsPerOre());
        // Coolant that looks ahead looks past the ore too, at rock the pilot never bores.
        int coolant = PodCoolant.tier(pod);
        int past = coolant == 0
                ? 0
                : Math.max(0, PodCoolantTuning.DEFAULT.tier(coolant).slabsAhead() - 1);
        lava(
                part * zone.danger().lavaPerOre(),
                part * zone.danger().blocksPerOre() * (1 + past / Math.max(1, zone.slabsPerOre())));
    }

    /** {@code slabs} of rock bored {@code depth} metres down. There is some of the layer's own rock in every one. */
    private void hotRock(ZoneOre zone, int depth, double slabs) {
        if (!zone.danger().hotRock()) {
            return;
        }
        BlockState rock = LayerBlocks.layerGround(layerAt(depth)).defaultBlockState();
        hit(slabs, HotRock.hullPerSlab(pod, rock));
    }

    private void gas(double pockets, int depth, float share, boolean heard) {
        double met = PodSounder.tier(pod) > 0 && heard ? pockets * (1 - pilot.get(Assumption.GAS_HEARD)) : pockets;
        double blast = gasHit(fit, depth, share);
        int shield = PodHeatShield.tier(pod);
        double soaks = shield == 0
                ? 0
                : met * blast * PodHeatShieldTuning.DEFAULT.tier(shield).gasShare();
        if (soaks > 0) {
            float hullPerBrick = PodHeatShieldTuning.DEFAULT.tier(shield).hullPerBrick();
            double soaked = Math.min(soaks, bricks * hullPerBrick);
            bricks -= soaked / hullPerBrick;
            blast -= soaked / met;
        }
        hit(met, blast);
        paused += met * PodSounder.bleedPauseTicks(pod) / TICKS_PER_SECOND;
    }

    /** Hull that one pocket, {@code depth} metres down, costs the pod whose drill opens it. */
    static float gasHit(RealPods.Fit fit, int depth, float share) {
        float blast = GasHazard.damage(depth, PodComponents.radiatorRatio(fit.pod())) * share;
        return PodSounder.drilledBlast(fit.pod(), blast);
    }

    /** Hull that {@code seconds} in lava, {@code depth} metres down, cost a pod with nothing between. */
    static double lavaHit(RealPods.Fit fit, int depth, double seconds) {
        return lavaHit(fit, lavaTimes(fit, depth), seconds);
    }

    private static double lavaHit(RealPods.Fit fit, double heat, double seconds) {
        return seconds * LayerTuning.DEFAULT.lavaHullPerSecond() * heat * PodComponents.radiatorRatio(fit.pod());
    }

    private static double lavaTimes(RealPods.Fit fit, int depth) {
        return LayerTuning.DEFAULT.lavaTimes(layerAt(depth), fit.stats().maxHull());
    }

    private static int layerAt(int depth) {
        return CampaignBands.bandAt(LayerTuning.DEFAULT.seaLevel() - depth)
                .map(LayerChain.Band::layer)
                .orElseThrow(() -> new IllegalStateException("no layer is " + depth + " m down"));
    }

    /** @param blocks the lava blocks that coolant would spend on to stop {@code openings} */
    private void lava(double openings, double blocks) {
        double met = openings;
        int liner = PodLiner.tier(pod);
        if (liner > 0 && met > 0) {
            PodLinerTuning.Tier spec = PodLinerTuning.DEFAULT.tier(liner);
            double bricksEach = linerBricks(liner);
            double held = Math.min(met, bricks / bricksEach);
            bricks -= held * bricksEach;
            met -= held * Math.max(0, 1 - pilot.get(Assumption.LINER_MISSES) * spec.ringEverySlabs());
        }
        int coolant = PodCoolant.tier(pod);
        if (coolant > 0 && met > 0) {
            PodCoolantTuning.Tier spec = PodCoolantTuning.DEFAULT.tier(coolant);
            // A quench stops one block, and an opening is as many as lie there.
            double due = Math.max(met, blocks * met / openings) * PodCoolantTuning.DEFAULT.aheadCost();
            double spent = Math.min(due, quenches);
            double doused = met * spent / due;
            quenches -= spent;
            quenched += spent;
            met -= doused;
            // A rack that quenches ahead of the drill meets no lava; the others burn until the nozzles fire.
            burn(doused, spec.slabsAhead() > 0 ? 0 : spec.primeTicks() / TICKS_PER_SECOND);
        }
        burn(met, pilot.get(Assumption.LAVA_SECONDS));
    }

    /** {@code times} contacts with lava of {@code seconds} each: the shield's bricks first, then the hull. */
    private void burn(double times, double seconds) {
        double burned = lavaHit(fit, heat, seconds);
        double due = times * burned;
        if (due <= 0) {
            return;
        }
        int shield = PodHeatShield.tier(pod);
        if (shield > 0) {
            double hullPerBrick = PodHeatShieldTuning.DEFAULT.tier(shield).hullPerBrick() * heat;
            double soaked = Math.min(due, bricks * hullPerBrick);
            bricks -= soaked / hullPerBrick;
            hit(times * (1 - soaked / due), burned);
            return;
        }
        hit(times, burned);
    }
}
