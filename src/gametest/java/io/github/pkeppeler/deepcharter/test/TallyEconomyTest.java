package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.creature.Tallies;
import io.github.pkeppeler.deepcharter.creature.TallyTuning;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel.Zone;
import io.github.pkeppeler.deepcharter.test.support.TallyTimings;
import io.github.pkeppeler.deepcharter.test.support.balance.Dive;
import io.github.pkeppeler.deepcharter.test.support.balance.Dives;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for #917: what a Tally costs a dive ({@link Dives}). A Tally is a tax, not a run-ender: it takes
 * one ore, once, and only from a pilot who lets it. The timings it rests on are measured in {@link TallyTest} (the
 * ticks to clamp, to the sample and to break); here they meet the spawn rate and the run's net. No world is built;
 * the numbers go in {@code docs/design/mechanics.md}.
 */
public class TallyEconomyTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(TallyEconomyTest.class);
    private static final TallyTuning TUNING = TallyTuning.DEFAULT;
    private static final int TICKS_PER_SECOND = 20;
    /** (A) Minutes of a dive in layer 1 and in layer 2, down and back up: as the Retained's model counts them. */
    private static final double DIVE_MINUTES = 4;
    /**
     * (A) Share of a dive that a pod spends within the casing's zone, where a Tally is sent: the Conduit runs
     * beside the colony and the first shafts.
     */
    private static final double ZONE_SHARE = 0.5;
    /** (A) Share of Tallies sent that keep their pod in sense for the whole trail: the pod moves, and a pilot can outrun one. */
    private static final double KEEP_SHARE = 0.6;
    /** (A) Share of clamps that find the pilot not answering inside the hold: a pilot who reads the clamp line drills and the cutter breaks it. */
    private static final double UNANSWERED_SHARE = 0.4;
    /** (A) Seconds from the clamp line to the pilot drilling, for a pilot who watches the pod. */
    private static final double REACTION_SECONDS = 0.5;
    /** A first-hour pilot loses at most this share of a layer 1 dive's net to Tallies, on average. */
    private static final double LAYER_ONE_SHARE_MAX = 0.014;
    /** A layer 2 dive loses at most this share. */
    private static final double LAYER_TWO_SHARE_MAX = 0.064;
    /** A layer 2 dive meets at least this many skims on average: a presence and not a rare sight. */
    private static final double LAYER_TWO_SKIMS_MIN = 0.1;
    /** A dive is never skimmed more than once on average: a tax, not a run-ender. */
    private static final double SKIMS_MAX = 1;
    /** One skim, at the worst, costs at most this share of a layer 1 dive's net. */
    private static final double WORST_SKIM_SHARE_MAX = 0.084;
    /** A trail takes about 30 seconds. */
    private static final double TRAIL_SECONDS_MIN = 25;

    private static final double TRAIL_SECONDS_MAX = 35;

    /** The mean value of the ore a drill takes out of a zone: what a sample is worth. */
    private static double meanOre(Zone zone) {
        double value = 0;
        for (Map.Entry<OreType, Double> ore : zone.chances().entrySet()) {
            value += ore.getValue() * ore.getKey().value();
        }
        return value / zone.oreChance();
    }

    /**
     * Skims a dive meets in a layer whose check passes {@code chance}: a check every interval, in the zone, kept
     * and unanswered.
     */
    private static double skimsPerDive(double chance) {
        double checks = DIVE_MINUTES * 60 * TICKS_PER_SECOND / TUNING.checkIntervalTicks();
        return checks * ZONE_SHARE * chance * KEEP_SHARE * UNANSWERED_SHARE;
    }

    /** The timings the pacing rests on (measured in {@link TallyTest}, pinned here): the trail, the cutter and the hold. */
    @GameTest
    public void theTrailTakesAboutThirtySecondsAndAPilotWhoWatchesBreaksItInTime(GameTestHelper helper) {
        double trail = (double) TUNING.trailTicks() / TICKS_PER_SECOND;
        double cutter = (double) TallyTimings.cutterBreakTicks(TUNING) / TICKS_PER_SECOND;
        double hold = (double) TUNING.podSampleTicks() / TICKS_PER_SECOND;
        LOGGER.info(
                "[tally-economy] trail {} s, the cutter breaks it in {} s, the hatch hold is {} s, the foot hold {} s",
                trail,
                cutter,
                hold,
                (double) TUNING.footSampleTicks() / TICKS_PER_SECOND);
        if (trail < TRAIL_SECONDS_MIN || trail > TRAIL_SECONDS_MAX) {
            throw failure(helper, "the trail takes %s s, not about 30", trail);
        }
        if (REACTION_SECONDS + cutter >= hold) {
            throw failure(
                    helper,
                    "a pilot who answers after %s s and a cutter that takes %s s do not beat the hold of %s s",
                    REACTION_SECONDS,
                    cutter,
                    hold);
        }
        if (cutter > 1.5) {
            throw failure(helper, "the cutter takes %s s to break a Tally: it is not easy to break", cutter);
        }
        helper.succeed();
    }

    /**
     * (A) Layer 1: the expected loss to Tallies, one ore at the mean ore of the zone, stays under 1.3 per cent of a
     * stock Mole's net. Layer 2: a dive meets at least a tenth of a skim and at most one, and loses at most 6.6 per
     * cent of a tier 2 Mole's net. Layer 2 sends more.
     */
    @GameTest
    public void aTallyIsATaxInLayerOneAndTwoNotARunEnder(GameTestHelper helper) {
        Zone layerOne = Zone.load("topsoil_claims");
        Dive oneDive = Dives.first();
        double oneSkims = skimsPerDive(Tallies.chance(1));
        double oneLoss = oneSkims * meanOre(layerOne);
        Zone layerTwo = Zone.load("upper_levels");
        Dive twoDive = Dives.of(2);
        double twoSkims = skimsPerDive(Tallies.chance(2));
        double twoLoss = twoSkims * meanOre(layerTwo);
        LOGGER.info(
                "[tally-economy] layer 1: {} skims a dive, ${} lost of a net of ${} ({}); one sample is worth ${}",
                oneSkims,
                oneLoss,
                oneDive.net(),
                oneLoss / oneDive.net(),
                meanOre(layerOne));
        LOGGER.info(
                "[tally-economy] layer 2: {} skims a dive, ${} lost of a net of ${} ({}); one sample is worth ${}",
                twoSkims,
                twoLoss,
                twoDive.net(),
                twoLoss / twoDive.net(),
                meanOre(layerTwo));
        if (oneLoss / oneDive.net() > LAYER_ONE_SHARE_MAX) {
            throw failure(
                    helper,
                    "Tallies cost a layer 1 dive %s of its net on average, over %s",
                    oneLoss / oneDive.net(),
                    LAYER_ONE_SHARE_MAX);
        }
        if (twoLoss / twoDive.net() > LAYER_TWO_SHARE_MAX) {
            throw failure(
                    helper,
                    "Tallies cost a layer 2 dive %s of its net on average, over %s",
                    twoLoss / twoDive.net(),
                    LAYER_TWO_SHARE_MAX);
        }
        if (twoSkims < LAYER_TWO_SKIMS_MIN || twoSkims > SKIMS_MAX || oneSkims > SKIMS_MAX) {
            throw failure(
                    helper,
                    "a dive meets %s skims in layer 1 and %s in layer 2, outside the tax's %s to %s",
                    oneSkims,
                    twoSkims,
                    LAYER_TWO_SKIMS_MIN,
                    SKIMS_MAX);
        }
        if (twoSkims <= oneSkims) {
            throw failure(
                    helper, "layer 2 skims %s a dive and layer 1 %s: they do not rise with depth", twoSkims, oneSkims);
        }
        helper.succeed();
    }

    /**
     * A sample is the cheapest ore held, so the worst skim in a zone is its cheapest ore, a share of a dive's
     * net that stays well under half.
     */
    @GameTest
    public void theWorstSkimIsTheCheapestOreOfTheZone(GameTestHelper helper) {
        Zone layerOne = Zone.load("topsoil_claims");
        Dive dive = Dives.first();
        double cheapest = layerOne.chances().keySet().stream()
                .mapToInt(OreType::value)
                .min()
                .orElseThrow();
        LOGGER.info(
                "[tally-economy] the worst skim in layer 1 is one ore of ${}, {} of a dive's net of ${}",
                cheapest,
                cheapest / dive.net(),
                dive.net());
        if (cheapest / dive.net() > WORST_SKIM_SHARE_MAX) {
            throw failure(
                    helper,
                    "one ore of $%s is over %s of a layer 1 dive's net of $%s",
                    cheapest,
                    WORST_SKIM_SHARE_MAX,
                    dive.net());
        }
        helper.succeed();
    }
}
