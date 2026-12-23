package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostRates;
import io.github.pkeppeler.deepcharter.outpost.OutpostTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HardLanding;
import io.github.pkeppeler.deepcharter.pod.PartAxis;
import io.github.pkeppeler.deepcharter.pod.PodBrace;
import io.github.pkeppeler.deepcharter.pod.PodBraceTuning;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodCoolantTuning;
import io.github.pkeppeler.deepcharter.pod.PodDrill;
import io.github.pkeppeler.deepcharter.pod.PodRockBiteTuning;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.suit.SuitTrack;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel.Run;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel.Zone;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for #201: the early purchases cost a number of early runs that a new charter will accept. The income comes
 * from {@link EarlyRunModel}, which works it out from the ore tables and the pod's stats. No world is built.
 *
 * <p>Each purchase is counted from an empty account, with no purchase before it. The bounds are the issue's: a tier 1 part after
 * one or two early runs, the Prospector restore near the end of onboarding.
 */
public class EconomyAffordabilityTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(EconomyAffordabilityTest.class);

    /** The thermal scanner tier, tier 2, is bought with this many layer 2 runs at most. */
    private static final int EARLY_BUY_RUNS = 2;
    /** The liner's tier 2 and the seep sounder's, in runs of a Mole with tier 2 parts in layer 2, at most. */
    private static final int LINER_TIER_TWO_RUNS = 4;

    private static final int SOUNDER_TIER_TWO_RUNS = 4;
    /** The console's tiers 2 and 3 (#502) are layer 2 buys, in runs of a Mole with tier 2 parts at most. */
    private static final int CONSOLE_TIER_TWO_RUNS = 2;

    private static final int CONSOLE_TIER_THREE_RUNS = 4;
    /**
     * The heat shield's tier 2 (#712), the best a Mole takes, in runs of a Mole with tier 2 parts in layer 2 at most; its tier 3, a Prospector's, in runs of a
     * Prospector with tier 3 parts in layer 2 at most.
     */
    private static final int HEAT_SHIELD_TIER_TWO_RUNS = 4;

    private static final int HEAT_SHIELD_TIER_THREE_RUNS = 2;
    /**
     * The radiator matters from layer 3 on, and its tier 2 costs what the others' tier 3 does: this many layer 2 runs
     * of a Mole with tier 2 parts, at most.
     */
    private static final int RADIATOR_RUNS = 5;
    /**
     * The Prospector restore takes this many runs of a Mole with tier 2 parts in layer 2, at least and at most. The
     * user's $2,500 (#1679) is 5.5 runs of $452, at the top of the band: the restore is the onboarding's last and
     * dearest buy.
     */
    private static final int RESTORE_RUNS_MIN = 3;

    private static final int RESTORE_RUNS_MAX = 6;
    /**
     * Cicatrium is the dearest ore (#1445, user decision). What a layer 2 run finds of it in the deepest zone, sold, is
     * at most this share of the run's other income (38% at $2,500, so a seller reaches that zone's bands up to a
     * quarter sooner, accepted as the windfall's intent). Half is room for a retune and still a stop for a price that
     * makes the rare find the reason to dig (mechanics.md, Ore prices and their order).
     */
    private static final double CICATRIUM_SALE_SHARE = 0.5;
    /**
     * A straight layer 1 shaft, paid in blasting charges, costs this many stock layer 1 runs at most: two at #509, three since the explosives became a
     * deliberate spend (#1458).
     */
    private static final int STRAIGHT_SHAFT_RUNS = 3;
    /**
     * Each repair station item against the run of the layer where it starts to matter (the transmitter, a layer 3 item, is measured in
     * layer 2 runs), as a band of that run's net. See {@link Consumable} for the scale.
     */
    private record Target(boolean layerTwo, double minRuns, double maxRuns) {}

    private static final Map<Consumable, Target> ITEM_TARGETS = Map.ofEntries(
            Map.entry(Consumable.RESERVE_FUEL_TANK, new Target(false, 0.25, 1)),
            Map.entry(Consumable.DYNAMITE, new Target(false, 0.25, 1)),
            Map.entry(Consumable.QUANTUM_TELEPORTER, new Target(true, 1.5, 2)),
            Map.entry(Consumable.PLASTIC_EXPLOSIVES, new Target(true, 0.25, 1)),
            Map.entry(Consumable.BLASTING_CHARGE, new Target(false, 0.25, 1)),
            // A layer 2 and 3 tool (#526), so a layer 2 run's band since #1458 raised it past a layer 1 run.
            Map.entry(Consumable.SHAPED_CHARGE, new Target(true, 0.25, 1)),
            Map.entry(Consumable.HULL_NANOBOTS, new Target(true, 0.25, 1)),
            // The stronger nanobots (#1671): MK 2 for the deep layer 2 and layer 3 hulls, one to two Mole layer 2 runs;
            // MK 3 for the Prospector era's big hulls, measured in Mole layer 2 runs as the transmitter is, under one
            // Prospector run (theNanobotTiersCostLessAHullPointOnTheHullsTheyServe).
            Map.entry(Consumable.HULL_NANOBOTS_MK2, new Target(true, 1, 2)),
            Map.entry(Consumable.HULL_NANOBOTS_MK3, new Target(true, 2.5, 3.5)),
            Map.entry(Consumable.MATTER_TRANSMITTER, new Target(true, 3.5, 4)),
            // The thrown kit (#985) is a round, not a tool: a flare a tenth of a layer 1 run, a decoy a fifth, a charge
            // under half.
            Map.entry(Consumable.THROWN_FLARE, new Target(false, 0.05, 0.15)),
            Map.entry(Consumable.THROWN_DECOY, new Target(false, 0.15, 0.30)),
            Map.entry(Consumable.THROWN_CHARGE, new Target(false, 0.35, 0.55)),
            Map.entry(Consumable.TETHER, new Target(false, 0.25, 1)),
            Map.entry(Consumable.TOW_CABLE, new Target(false, 0.25, 1)),
            // On foot (#987): the driver is about two fifths of a layer 2 run, a pack of bolts a twentieth.
            Map.entry(Consumable.BOLT_DRIVER, new Target(true, 0.25, 1)),
            Map.entry(Consumable.BOLT, new Target(true, 0.02, 0.25)),
            // A layer 3 item (#1194), about a third of a Mole layer 2 run: a minute of suit that a trip below layer
            // 2 buys.
            Map.entry(Consumable.AIR_CANISTER, new Target(true, 0.25, 0.5)),
            // The hand tool ladder below layer 1 (#1647, ADR 0131): very dear, so the Mole stays the way down. The hand
            // drill is about 5.5 Mole layer 2 runs, the rock drill about 28.
            Map.entry(Consumable.HAND_DRILL, new Target(true, 4.5, 7)),
            Map.entry(Consumable.ROCK_DRILL, new Target(true, 22, 34)));

    private static Run stockRunInLayerOne() {
        return EarlyRunModel.run(Zone.load("topsoil_claims"), PodStats.base(), 0);
    }

    private static Run upgradedRunInLayerTwo() {
        return upgradedRunInLayerTwo(0f);
    }

    private static Run upgradedRunInLayerTwo(float extraMass) {
        return EarlyRunModel.layerTwoRun(Zone.load("upper_levels"), EarlyRunModel.mole(2, 2, 2), extraMass);
    }

    /** The tier 1 parts a stock Mole's run pays for in layer 1: the next purchase after the scanner is one of them. */
    private static final List<ComponentTrack> NEXT_BUYS = List.of(
            ComponentTrack.DRILL,
            ComponentTrack.HULL,
            ComponentTrack.ENGINE,
            ComponentTrack.FUEL_TANK,
            ComponentTrack.CARGO_BAY,
            ComponentTrack.LIGHTS);

    /** #2195: the handbook says any four ores pay for the first scanner, so four of the cheapest must. */
    @GameTest
    public void anyFourOresPayForTheScanner(GameTestHelper helper) {
        long cheapest = Arrays.stream(OreType.values())
                .mapToLong(OutpostRates::colonyOrePrice)
                .min()
                .orElseThrow();
        long scanner = UpgradeTuning.DEFAULT.price(ComponentTrack.SCANNER, 1);
        if (scanner > 4 * cheapest) {
            throw failure(helper, "the scanner costs $%d, more than four ores of $%d", scanner, cheapest);
        }
        helper.succeed();
    }

    /**
     * #2195: the first haul of a stock Mole in layer 1 covers the scanner, and two more hauls with what is left cover
     * any of the next tier 1 parts. {@code UpgradeTerminalTest} buys them at the terminal with this money.
     */
    @GameTest
    public void theFirstHaulBuysAScannerAndTwoMoreTheNextPart(GameTestHelper helper) {
        Run first = stockRunInLayerOne();
        long haul = (long) Math.floor(first.net());
        long scanner = UpgradeTuning.DEFAULT.price(ComponentTrack.SCANNER, 1);
        LOGGER.info(
                "[economy] stock Mole, layer 1 topsoil: {}; {} s; the scanner is ${} of ${}",
                first,
                Math.round(EarlyRunModel.runSeconds(Zone.load("topsoil_claims"), PodStats.base(), 0, first)),
                scanner,
                haul);
        if (scanner > haul) {
            throw failure(helper, "the scanner costs $%d, more than a first haul of $%d", scanner, haul);
        }
        for (ComponentTrack track : NEXT_BUYS) {
            long price = UpgradeTuning.DEFAULT.price(track, 1);
            if (price > haul - scanner + 2 * haul) {
                throw failure(helper, "tier 1 %s costs $%d, over two more hauls of $%d", track.id(), price, haul);
            }
        }
        helper.succeed();
    }

    /**
     * The spoil hopper (#313) is the first lava counterplay. It carries a full bay and rack, which cut lift (W2): the climb and the Prospector's layer 2 runs
     * must come out as they do without it.
     */
    @GameTest
    public void aFullHopperBayDoesNotSlowTheClimb(GameTestHelper helper) {
        float mass = EarlyRunModel.hopperMass();
        PodStats stock = PodStats.base();
        Run run = EarlyRunModel.run(Zone.load("topsoil_claims"), stock, 0, mass);
        LOGGER.info(
                "[economy] spoil hopper: a layer 1 run with a full bay is {}; a full bay and rack weigh {} of {} engine power",
                run,
                mass,
                stock.enginePower());
        if (EarlyRunModel.climbSpeed(stock, mass) != stock.maxClimbSpeed()) {
            throw failure(
                    helper,
                    "a full bay and rack of mass %.1f slow the climb to %.3f from the rotor's %.3f",
                    mass,
                    EarlyRunModel.climbSpeed(stock, mass),
                    stock.maxClimbSpeed());
        }
        int restoreRuns = upgradedRunInLayerTwo(mass)
                .toAfford(HangarTuning.DEFAULT.restoreCost(Chassis.PROSPECTOR).money());
        if (restoreRuns != PROSPECTOR_RUNS) {
            throw failure(
                    helper,
                    "with a full bay and rack the Prospector restore takes %d layer 2 runs, expected %d",
                    restoreRuns,
                    PROSPECTOR_RUNS);
        }
        helper.succeed();
    }

    /**
     * The liner (#339) is the lava ladder's second rung and is bought in layer 2: a run there pays for tier 2 in at
     * most {@value #LINER_TIER_TWO_RUNS} runs. The run is a hopper pod's (the liner lines from its rack, which the
     * hopper fills) with the liner's drill penalty, so a dearer liner is a slower income.
     */
    @GameTest
    public void theLinerTierTwoIsAffordableAfterItsLayerTwoRuns(GameTestHelper helper) {
        Run run = EarlyRunModel.layerTwoRun(
                Zone.load("upper_levels"),
                EarlyRunModel.withLiner(EarlyRunModel.mole(2, 2, 2), 2),
                EarlyRunModel.hopperMass());
        long price = UpgradeTuning.DEFAULT.price(ComponentTrack.LINER, 2);
        LOGGER.info("[economy] liner tier 2 ${}: {} layer 2 runs of {}", price, run.toAfford(price), run);
        if (run.toAfford(price) > LINER_TIER_TWO_RUNS) {
            throw failure(
                    helper,
                    "liner tier 2 costs $%d, which is %d layer 2 runs of $%.0f; at most %d are allowed",
                    price,
                    run.toAfford(price),
                    run.net(),
                    LINER_TIER_TWO_RUNS);
        }
        helper.succeed();
    }

    /**
     * The heat shield (#712) is the lava ladder's rung 3 and is bought in layer 2 or below: tier 2 ($1,250, the best a
     * Mole takes) in at most {@value #HEAT_SHIELD_TIER_TWO_RUNS} runs of a Mole with tier 2 parts, tier 3 ($2,500, a
     * Prospector's) in at most {@value #HEAT_SHIELD_TIER_THREE_RUNS} layer 2 runs of a Prospector with tier 3 parts.
     */
    @GameTest
    public void theHeatShieldTiersTwoAndThreeAreAffordableAfterTheirLayerTwoRuns(GameTestHelper helper) {
        Run mole = upgradedRunInLayerTwo();
        Run prospector = EarlyRunModel.run(
                Chassis.PROSPECTOR,
                Zone.load("upper_levels"),
                EarlyRunModel.mole(3, 3, 3),
                EarlyRunModel.layerOneBlocks(),
                0f);
        long tierTwo = UpgradeTuning.DEFAULT.price(ComponentTrack.HEAT_SHIELD, 2);
        long tierThree = UpgradeTuning.DEFAULT.price(ComponentTrack.HEAT_SHIELD, 3);
        LOGGER.info(
                "[economy] heat shield tier 2 ${}: {} Mole layer 2 runs of {}; tier 3 ${}: {} Prospector layer 2 runs of {}",
                tierTwo,
                mole.toAfford(tierTwo),
                mole,
                tierThree,
                prospector.toAfford(tierThree),
                prospector);
        if (tierTwo != 1250L || tierThree != 2500L) {
            throw failure(
                    helper,
                    "the heat shield's tiers 2 and 3 cost $1250 and $2500, found $%d and $%d",
                    tierTwo,
                    tierThree);
        }
        if (mole.toAfford(tierTwo) > HEAT_SHIELD_TIER_TWO_RUNS) {
            throw failure(
                    helper,
                    "heat shield tier 2 costs $%d, which is %d Mole layer 2 runs of $%.0f; at most %d are allowed",
                    tierTwo,
                    mole.toAfford(tierTwo),
                    mole.net(),
                    HEAT_SHIELD_TIER_TWO_RUNS);
        }
        if (prospector.toAfford(tierThree) > HEAT_SHIELD_TIER_THREE_RUNS) {
            throw failure(
                    helper,
                    "heat shield tier 3 costs $%d, which is %d Prospector layer 2 runs of $%.0f; at most %d are allowed",
                    tierThree,
                    prospector.toAfford(tierThree),
                    prospector.net(),
                    HEAT_SHIELD_TIER_THREE_RUNS);
        }
        helper.succeed();
    }

    /**
     * The passive listener (#1028) is a layer 3 buy, and the navigator's, so it is priced against the run of the pod
     * that has the seat: at least this many layer 2 runs of a Prospector with tier 3 parts, so it is a layer 3 price
     * and not a layer 1 one, and at most the other, so the counterplay to Drifters, Listeners and the Hush is bought on
     * reaching layer 3, not saved for.
     */
    private static final double LISTENER_RUNS_MIN = 1.0;

    private static final double LISTENER_RUNS_MAX = 2.0;

    @GameTest
    public void thePassiveListenerCostsALayerThreePriceInProspectorRuns(GameTestHelper helper) {
        Run prospector = EarlyRunModel.run(
                Chassis.PROSPECTOR,
                Zone.load("upper_levels"),
                EarlyRunModel.mole(3, 3, 3),
                EarlyRunModel.layerOneBlocks(),
                0f);
        long price = UpgradeTuning.DEFAULT.price(ComponentTrack.LISTENER, 1);
        double runs = price / prospector.net();
        LOGGER.info(
                "[economy] passive listener ${}: {} Prospector layer 2 runs of ${}",
                price,
                String.format("%.2f", runs),
                Math.round(prospector.net()));
        if (runs < LISTENER_RUNS_MIN || runs > LISTENER_RUNS_MAX) {
            throw failure(
                    helper,
                    "the passive listener costs $%d, %.2f Prospector layer 2 runs of $%.0f; the band is %.1f to %.1f",
                    price,
                    runs,
                    prospector.net(),
                    LISTENER_RUNS_MIN,
                    LISTENER_RUNS_MAX);
        }
        helper.succeed();
    }

    /**
     * The return gauge (#1275, ADR 0199) is a layer 2 buy, where the climb home first takes a real share of a tank:
     * tier 1 in this band of layer 2 runs of a Mole with tier 2 parts, so it is not a layer 1 price and not one saved
     * for, and tier 2, the chime, in at most {@value #RETURN_GAUGE_TIER_TWO_RUNS} more.
     */
    private static final double RETURN_GAUGE_RUNS_MIN = 0.5;

    private static final double RETURN_GAUGE_RUNS_MAX = 2.0;
    private static final int RETURN_GAUGE_TIER_TWO_RUNS = 4;

    @GameTest
    public void theReturnGaugeCostsALayerTwoPriceInMoleRuns(GameTestHelper helper) {
        Run mole = upgradedRunInLayerTwo();
        long tierOne = UpgradeTuning.DEFAULT.price(ComponentTrack.RETURN_GAUGE, 1);
        long tierTwo = UpgradeTuning.DEFAULT.priceOver(ComponentTrack.RETURN_GAUGE, 2, 1);
        double runs = tierOne / mole.net();
        LOGGER.info(
                "[economy] return gauge ${}: {} Mole layer 2 runs of ${}; tier 2 over it ${}: {} runs",
                tierOne,
                String.format("%.2f", runs),
                Math.round(mole.net()),
                tierTwo,
                mole.toAfford(tierTwo));
        if (runs < RETURN_GAUGE_RUNS_MIN || runs > RETURN_GAUGE_RUNS_MAX) {
            throw failure(
                    helper,
                    "the return gauge costs $%d, %.2f Mole layer 2 runs of $%.0f; the band is %.1f to %.1f",
                    tierOne,
                    runs,
                    mole.net(),
                    RETURN_GAUGE_RUNS_MIN,
                    RETURN_GAUGE_RUNS_MAX);
        }
        if (mole.toAfford(tierTwo) > RETURN_GAUGE_TIER_TWO_RUNS) {
            throw failure(
                    helper,
                    "the return gauge's tier 2 costs $%d over tier 1, %d Mole layer 2 runs; at most %d are allowed",
                    tierTwo,
                    mole.toAfford(tierTwo),
                    RETURN_GAUGE_TIER_TWO_RUNS);
        }
        helper.succeed();
    }

    /** Map memory (#2264) is bought in layer 1: in at most this many runs of a stock Mole there. */
    private static final int MAP_MEMORY_RUNS = 3;

    /**
     * The view from above and the outlines are bought in layer 2: each in at most this many runs of a Mole with tier 2
     * parts.
     */
    private static final int MAP_PART_RUNS = 3;

    @GameTest
    public void theMapPartsAreBoughtInTheFirstTwoLayers(GameTestHelper helper) {
        Run first = stockRunInLayerOne();
        Run second = upgradedRunInLayerTwo();
        int memory = first.toAfford(UpgradeTuning.DEFAULT.price(ComponentTrack.MAP_MEMORY, 1));
        int above = second.toAfford(UpgradeTuning.DEFAULT.price(ComponentTrack.MAP_ABOVE, 1));
        int outlines = second.toAfford(UpgradeTuning.DEFAULT.price(ComponentTrack.MAP_OUTLINES, 1));
        LOGGER.info(
                "[economy] map memory: {} stock layer 1 runs of ${}; from above: {} and outlines: {} layer 2 runs of ${}",
                memory,
                Math.round(first.net()),
                above,
                outlines,
                Math.round(second.net()));
        if (memory > MAP_MEMORY_RUNS || above > MAP_PART_RUNS || outlines > MAP_PART_RUNS) {
            throw failure(helper, "the map parts take %d, %d and %d runs", memory, above, outlines);
        }
        helper.succeed();
    }

    /** The suit tracks' tiers 1 and 2 are bought in at most this many layer 2 runs of a Mole with tier 2 parts, as the runs that fund them. */
    private static final int SUIT_TIER_ONE_RUNS = 2;

    private static final int SUIT_TIER_TWO_RUNS = 4;
    /** Tier 3 of heat and pressure is a Prospector's buy in at most this many layer 2 runs, and the air track's, which also raises capacity, in one more. */
    private static final int SUIT_TIER_THREE_RUNS = 2;

    private static final int SUIT_AIR_TIER_THREE_RUNS = 3;

    /**
     * The suit tracks (#1064, A) matter from layer 3 down and are bought in layer 2 or below, so they are banded against the layer 2 runs
     * that fund them: tier 1 in at most {@value #SUIT_TIER_ONE_RUNS} runs of a Mole with tier 2 parts, tier 2 in at most
     * {@value #SUIT_TIER_TWO_RUNS}, tier 3 in at most {@value #SUIT_TIER_THREE_RUNS} runs of a Prospector with tier 3 parts
     * ({@value #SUIT_AIR_TIER_THREE_RUNS} for the air track). The prices are written out so that the code cannot move them.
     */
    @GameTest
    public void theSuitTracksAreAffordableForTheDepthTheyAnswer(GameTestHelper helper) {
        Run mole = upgradedRunInLayerTwo();
        Run prospector = EarlyRunModel.run(
                Chassis.PROSPECTOR,
                Zone.load("upper_levels"),
                EarlyRunModel.mole(3, 3, 3),
                EarlyRunModel.layerOneBlocks(),
                0f);
        long[][] prices = {{450, 1_100, 2_500}, {450, 1_100, 2_500}, {550, 1_400, 3_000}};
        for (SuitTrack track : SuitTrack.values()) {
            for (int tier = 1; tier <= track.maxTier(); tier++) {
                long price = track.price(tier);
                Run funder = tier == 3 ? prospector : mole;
                int runs = funder.toAfford(price);
                int allowed = tier == 1
                        ? SUIT_TIER_ONE_RUNS
                        : tier == 2
                                ? SUIT_TIER_TWO_RUNS
                                : track == SuitTrack.AIR ? SUIT_AIR_TIER_THREE_RUNS : SUIT_TIER_THREE_RUNS;
                LOGGER.info(
                        "[economy] suit {} tier {} ${}: {} {} layer 2 runs of {}",
                        track,
                        tier,
                        price,
                        runs,
                        tier == 3 ? "Prospector" : "Mole",
                        funder);
                if (price != prices[track.ordinal()][tier - 1]) {
                    throw failure(
                            helper,
                            "suit %s tier %d costs $%d, expected $%d",
                            track,
                            tier,
                            price,
                            prices[track.ordinal()][tier - 1]);
                }
                if (runs > allowed) {
                    throw failure(
                            helper,
                            "suit %s tier %d costs $%d, which is %d %s layer 2 runs of $%.0f; at most %d are allowed",
                            track,
                            tier,
                            price,
                            runs,
                            tier == 3 ? "Prospector" : "Mole",
                            funder.net(),
                            allowed);
                }
            }
        }
        helper.succeed();
    }

    /** A track's tiers climb in price: each tier costs more than the one below it, so the order they are bought in is the order they are priced in. */
    @GameTest
    public void everySuitTierCostsMoreThanTheOneBelow(GameTestHelper helper) {
        for (SuitTrack track : SuitTrack.values()) {
            for (int tier = 2; tier <= track.maxTier(); tier++) {
                if (track.price(tier) <= track.price(tier - 1)) {
                    throw failure(
                            helper,
                            "suit %s tier %d costs $%d, not more than tier %d's $%d",
                            track,
                            tier,
                            track.price(tier),
                            tier - 1,
                            track.price(tier - 1));
                }
            }
        }
        helper.succeed();
    }

    /**
     * The console (#502) answers the signal decay at the foot of layer 1. Its tiers 2 and 3 are layer 2 buys:
     * {@value #CONSOLE_TIER_TWO_RUNS} and {@value #CONSOLE_TIER_THREE_RUNS} runs of a Mole with tier 2 parts at most. Tier 3 is a Prospector's (a Mole takes tier 2), so the immune console is not a Mole's first buy.
     */
    @GameTest
    public void theConsoleTiersTwoAndThreeAreAffordableAfterTheirLayerTwoRuns(GameTestHelper helper) {
        Run layerTwo = upgradedRunInLayerTwo();
        int[] allowed = {CONSOLE_TIER_TWO_RUNS, CONSOLE_TIER_THREE_RUNS};
        for (int tier = 2; tier <= ComponentTrack.CONSOLE.maxTier(); tier++) {
            long price = UpgradeTuning.DEFAULT.price(ComponentTrack.CONSOLE, tier);
            int runs = layerTwo.toAfford(price);
            LOGGER.info(
                    "[economy] console tier {} ${}: {} layer 2 runs of ${}",
                    tier,
                    price,
                    runs,
                    Math.round(layerTwo.net()));
            if (runs > allowed[tier - 2]) {
                throw failure(
                        helper,
                        "console tier %d costs $%d, which is %d runs; at most %d are allowed",
                        tier,
                        price,
                        runs,
                        allowed[tier - 2]);
            }
        }
        if (allowed.length != ComponentTrack.CONSOLE.maxTier() - 1) {
            throw failure(
                    helper,
                    "the test has bands for %d console tiers, the track has %d bought tiers",
                    allowed.length,
                    ComponentTrack.CONSOLE.maxTier() - 1);
        }
        helper.succeed();
    }

    /**
     * A lined run that reaches layer 2 nets more than an unlined layer 1 run (#363): the liner's drill penalty and the hopper's mass must not
     * sink a layer 2 run below the layer 1 run that a charter does without them. Slag brick costs no money, so there is no brick bill to take off.
     */
    @GameTest
    public void aLinedRunToLayerTwoNetsMoreThanAnUnlinedLayerOneRun(GameTestHelper helper) {
        Run layerOne = stockRunInLayerOne();
        Run lined = EarlyRunModel.layerTwoRun(
                Zone.load("upper_levels"),
                EarlyRunModel.withLiner(EarlyRunModel.mole(2, 2, 2), 2),
                EarlyRunModel.hopperMass());
        LOGGER.info(
                "[economy] lined layer 2 run {}; an unlined layer 1 run nets ${}", lined, Math.round(layerOne.net()));
        if (lined.net() <= layerOne.net()) {
            throw failure(
                    helper,
                    "a lined run to layer 2 nets $%.0f, no more than the $%.0f of an unlined layer 1 run",
                    lined.net(),
                    layerOne.net());
        }
        helper.succeed();
    }

    /**
     * The breach brace (#378) burns ore for hull, and never at a dearer rate than Hull Nanobots charge for the same hull: its cap is the nanobots' price a hull times
     * the hull of one patch. The cheapest ore is a discount inside that, and an ore above the cap is refused (PodBraceTest pins the refusal on a pod).
     */
    @GameTest
    public void theBraceNeverCostsMoreAHullThanNanobotsAndTheCheapestOreIsADiscount(GameTestHelper helper) {
        float hullPerOre = PodBraceTuning.DEFAULT.hullPerOre();
        float nanobotsPerHull = (float) Consumable.HULL_NANOBOTS.price() / RepairTuning.DEFAULT.nanobotHp();
        int cheapest =
                Arrays.stream(OreType.values()).mapToInt(OreType::value).min().orElseThrow();
        LOGGER.info(
                "[economy] brace: cheapest ore ${} for {} hull is ${} a hull; nanobots ${} a hull; the cap is ${} an ore",
                cheapest,
                hullPerOre,
                cheapest / hullPerOre,
                nanobotsPerHull,
                PodBrace.oreValueCap());
        if (!(cheapest / hullPerOre > 0f && cheapest / hullPerOre < nanobotsPerHull)) {
            throw failure(
                    helper,
                    "the cheapest ore patches at $%.2f a hull, which must be under the nanobots' $%.2f",
                    cheapest / hullPerOre,
                    nanobotsPerHull);
        }
        if (Math.abs(PodBrace.oreValueCap() / hullPerOre - nanobotsPerHull) > 0.001f) {
            throw failure(
                    helper,
                    "the cap is the nanobots' rate: $%.2f an ore for %s hull, not $%.2f a hull",
                    PodBrace.oreValueCap(),
                    hullPerOre,
                    nanobotsPerHull);
        }
        for (OreType ore : OreType.values()) {
            boolean allowed = ore.value() <= PodBrace.oreValueCap();
            if (allowed != (ore.value() / hullPerOre <= nanobotsPerHull)) {
                throw failure(
                        helper,
                        "%s at $%d is %s by the cap but costs $%.2f a hull against the nanobots' $%.2f",
                        ore,
                        ore.value(),
                        allowed ? "allowed" : "refused",
                        ore.value() / hullPerOre,
                        nanobotsPerHull);
            }
        }
        helper.succeed();
    }

    /**
     * The seep sounder (#373) is the gas ladder's second rung and is bought in layer 2: a run there pays for tier 2 in
     * at most {@value #SOUNDER_TIER_TWO_RUNS} runs. The run is a Mole's with tier 2 parts and the sounder's drill
     * penalty, so a dearer sounder is a slower income.
     */
    @GameTest
    public void theSounderTierTwoIsAffordableAfterItsLayerTwoRuns(GameTestHelper helper) {
        Run run = EarlyRunModel.layerTwoRun(
                Zone.load("upper_levels"), EarlyRunModel.withSounder(EarlyRunModel.mole(2, 2, 2), 2));
        long price = UpgradeTuning.DEFAULT.price(ComponentTrack.SOUNDER, 2);
        LOGGER.info("[economy] sounder tier 2 ${}: {} layer 2 runs of {}", price, run.toAfford(price), run);
        if (run.toAfford(price) > SOUNDER_TIER_TWO_RUNS) {
            throw failure(
                    helper,
                    "sounder tier 2 costs $%d, which is %d layer 2 runs of $%.0f; at most %d are allowed",
                    price,
                    run.toAfford(price),
                    run.net(),
                    SOUNDER_TIER_TWO_RUNS);
        }
        helper.succeed();
    }

    /** The radiator's first purchase is its tier 2 (#536), a layer 2 buy: a run there, with tier 2 parts, pays for it in {@value #RADIATOR_RUNS} runs at most. */
    @GameTest
    public void theRadiatorsFirstPurchaseIsAffordableInAFewLayerTwoRuns(GameTestHelper helper) {
        Run run = upgradedRunInLayerTwo();
        long price = UpgradeTuning.DEFAULT.price(ComponentTrack.RADIATOR, 2);
        int runs = run.toAfford(price);
        LOGGER.info("[economy] radiator tier 2 ${}: {} layer 2 runs of {}", price, runs, run);
        if (runs > RADIATOR_RUNS) {
            throw failure(
                    helper,
                    "the radiator's tier 2 costs $%d, which is %d layer 2 runs of $%.0f; at most %d are allowed",
                    price,
                    runs,
                    run.net(),
                    RADIATOR_RUNS);
        }
        helper.succeed();
    }

    /**
     * The thermal tier (#300) is the scanner's tier 2, which the standard ladder prices with the other tier 2 parts. A tier 2 part is a
     * layer 2 buy: a run there, with tier 2 parts, pays for it in two runs at most.
     */
    @GameTest
    public void theThermalScannerTierIsAffordableAfterOneOrTwoLayerTwoRuns(GameTestHelper helper) {
        Run run = upgradedRunInLayerTwo();
        int tier = ScannerTuning.DEFAULT.lavaTier();
        long price = UpgradeTuning.DEFAULT.price(ComponentTrack.SCANNER, tier);
        int runs = run.toAfford(price);
        LOGGER.info("[economy] thermal scanner, tier {} ${}: {} layer 2 runs of {}", tier, price, runs, run);
        if (runs > EARLY_BUY_RUNS) {
            throw failure(
                    helper,
                    "the thermal scanner (tier %d) costs $%d, which is %d layer 2 runs of $%.0f; at most %d are allowed",
                    tier,
                    price,
                    runs,
                    run.net(),
                    EARLY_BUY_RUNS);
        }
        helper.succeed();
    }

    /** A coolant canister (#1666) costs this share of a stock layer 1 run, at least and at most: a round. */
    private static final double CANISTER_RUNS_MIN = 0.15;

    private static final double CANISTER_RUNS_MAX = 0.35;
    /** A full tier 2 rack, the best a Mole takes, costs at most this share of a Mole layer 2 run, refilled each run. */
    private static final double MOLE_RACK_RUNS_MAX = 0.35;
    /** Coolant tier 3, a Prospector's, is paid for in at most this many Prospector layer 2 runs with tier 3 parts. */
    private static final int COOLANT_TIER_THREE_RUNS = 1;

    /**
     * The coolant system (#1666) answers the lava of Deep Claim and layer 2. Tier 2, the best a Mole takes, is a tier 2
     * part on the standard ladder, paid in at most {@value #EARLY_BUY_RUNS} Mole layer 2 runs; tier 3 in at most
     * {@value #COOLANT_TIER_THREE_RUNS} Prospector run. A canister is a round bought each run at the pump: a share of a
     * stock layer 1 run, and a full Mole rack a share of a layer 2 run, so lava defence never eats the run it protects.
     */
    @GameTest
    public void theCoolantTiersAndCanistersAreAffordableForTheLavaTheyAnswer(GameTestHelper helper) {
        Run layerOne = stockRunInLayerOne();
        Run mole = upgradedRunInLayerTwo();
        Run prospector = EarlyRunModel.run(
                Chassis.PROSPECTOR,
                Zone.load("upper_levels"),
                EarlyRunModel.mole(3, 3, 3),
                EarlyRunModel.layerOneBlocks(),
                0f);
        long tierTwo = UpgradeTuning.DEFAULT.price(ComponentTrack.COOLANT, 2);
        long tierThree = UpgradeTuning.DEFAULT.price(ComponentTrack.COOLANT, 3);
        long canister = PodCoolantTuning.DEFAULT.canisterPrice();
        long moleRack = canister * PodCoolantTuning.DEFAULT.tier(2).canisters();
        double canisterRuns = canister / layerOne.net();
        double rackRuns = moleRack / mole.net();
        LOGGER.info(
                "[economy] coolant tier 2 ${}: {} Mole layer 2 runs of {}; tier 3 ${}: {} Prospector runs of {};"
                        + " canister ${}: {} stock layer 1 runs of {}; Mole rack ${}: {} layer 2 runs",
                tierTwo,
                mole.toAfford(tierTwo),
                mole,
                tierThree,
                prospector.toAfford(tierThree),
                prospector,
                canister,
                canisterRuns,
                layerOne,
                moleRack,
                rackRuns);
        if (mole.toAfford(tierTwo) > EARLY_BUY_RUNS || prospector.toAfford(tierThree) > COOLANT_TIER_THREE_RUNS) {
            throw failure(
                    helper,
                    "coolant tier 2 $%d is %d Mole layer 2 runs (at most %d), tier 3 $%d is %d Prospector runs (at most %d)",
                    tierTwo,
                    mole.toAfford(tierTwo),
                    EARLY_BUY_RUNS,
                    tierThree,
                    prospector.toAfford(tierThree),
                    COOLANT_TIER_THREE_RUNS);
        }
        if (canisterRuns < CANISTER_RUNS_MIN || canisterRuns > CANISTER_RUNS_MAX || rackRuns > MOLE_RACK_RUNS_MAX) {
            throw failure(
                    helper,
                    "a canister $%d is %.2f stock layer 1 runs (%.2f to %.2f) and a Mole rack $%d %.2f layer 2 runs (at"
                            + " most %.2f)",
                    canister,
                    canisterRuns,
                    CANISTER_RUNS_MIN,
                    CANISTER_RUNS_MAX,
                    moleRack,
                    rackRuns,
                    MOLE_RACK_RUNS_MAX);
        }
        helper.succeed();
    }

    /**
     * Tank refills that a one-way bore of all of layer 1 takes, for a Mole whose tank is of tier 0 to 6, in the deepest
     * zone (it changes drill time per slab through the ore's hardness, so it is the dearest). Literals: a change to the
     * tank ladder, the burn rates (#963 cut them to about a seventh and #1596 raised them by 1 / 0.7, so a bore is 29 L
     * and the tank ladder of 10, 13, 17, 22, 30, 45 and 65 L buys it in 3 refills or fewer), the drill or layer 1's
     * height moves them.
     */
    private static final int[] BORE_TANKS_BY_TANK_TIER = {3, 3, 2, 2, 1, 1, 1};

    private static final int BORE_LITRES = 29;
    /** Litres (in tenths) of a braked drive down layer 1's 192 blocks at 0.6 blocks per tick: 16 s, the rotor on half of it. */
    private static final int DRIVE_DOWN_DECILITRES = 4;
    /** The terminal sink speed of a pod in blocks per tick: gravity 0.08 times drag 0.98 over the 0.02 the drag removes. */
    private static final double FREE_FALL_TERMINAL_SINK = 3.92;

    private static final int PROSPECTOR_RUNS = 6;

    @GameTest
    public void aOneWayBoreOfLayerOneTakesTheTanksThatTheLadderGives(GameTestHelper helper) {
        Zone zone = Zone.load("deep_claim");
        double litres = EarlyRunModel.boreLitres(zone, PodStats.base(), EarlyRunModel.layerOneBlocks());
        LOGGER.info("[fuel] one-way bore of layer 1: {} L", litres);
        if (BORE_TANKS_BY_TANK_TIER.length != ComponentTrack.FUEL_TANK.maxTier() + 1) {
            throw failure(
                    helper,
                    "the test pins %d tank tiers, the track has %d",
                    BORE_TANKS_BY_TANK_TIER.length,
                    ComponentTrack.FUEL_TANK.maxTier() + 1);
        }
        if (Math.round(litres) != BORE_LITRES) {
            throw failure(helper, "a one-way bore of layer 1 burns %.1f L, expected %d", litres, BORE_LITRES);
        }
        for (int tier = 0; tier < BORE_TANKS_BY_TANK_TIER.length; tier++) {
            // The refill counts are mostly 1 now that a tank is minutes of play (#963), so they pin little: each tier's
            // price must also buy a bigger tank.
            if (tier > 0
                    && !(EarlyRunModel.mole(0, tier, 0).tankLitres()
                            > EarlyRunModel.mole(0, tier - 1, 0).tankLitres())) {
                throw failure(helper, "tank tier %d must hold more than tier %d", tier, tier - 1);
            }
            int tanks = (int) Math.ceil(litres / EarlyRunModel.mole(0, tier, 0).tankLitres());
            LOGGER.info("[fuel] tank tier {}: {} tanks", tier, tanks);
            if (tanks != BORE_TANKS_BY_TANK_TIER[tier]) {
                throw failure(
                        helper,
                        "a tier %d tank needs %d refills for the bore, expected %d",
                        tier,
                        tanks,
                        BORE_TANKS_BY_TANK_TIER[tier]);
            }
        }
        helper.succeed();
    }

    @GameTest
    public void aStockMoleDrivesDownItsOwnShaftBrakedButCannotFallDownIt(GameTestHelper helper) {
        PodStats stock = PodStats.base();
        double litres = EarlyRunModel.driveDownLitres(stock, EarlyRunModel.layerOneBlocks());
        LOGGER.info("[fuel] a braked drive down layer 1's shaft burns {} L of a {} L tank", litres, stock.tankLitres());
        if (Math.round(litres * 10) != DRIVE_DOWN_DECILITRES) {
            throw failure(
                    helper,
                    "a braked drive down the shaft burns %.2f L, expected %.1f",
                    litres,
                    DRIVE_DOWN_DECILITRES / 10.0);
        }
        if (EarlyRunModel.DRIVE_DOWN_SINK > stock.hardLandingSpeed()
                || HardLanding.hullDamage(stock, FREE_FALL_TERMINAL_SINK, 1f) < stock.maxHull()) {
            throw failure(
                    helper,
                    "a braked drive at %s should land softly and a free fall at %s should wreck a stock hull",
                    EarlyRunModel.DRIVE_DOWN_SINK,
                    FREE_FALL_TERMINAL_SINK);
        }
        helper.succeed();
    }

    /** The slabs and the net dollars of a Mole with tier 2 parts in `upper_levels`, from the outpost (#320) and, as before, from the surface. Literals: a change to the fuel, the drill, the ore or the outpost's terms moves them. */
    private static final int OUTPOST_RUN_SLABS = 48;

    private static final int OUTPOST_RUN_NET = 452;
    private static final int SURFACE_START_RUN_SLABS = 31;
    private static final int SURFACE_START_RUN_NET = 368;
    /** What the outpost's prices take from a layer 2 run, as a share of what the same run nets at the colony's prices, at least and at most. */
    private static final double OUTPOST_TERMS_SHARE_MIN = 0.15;

    private static final double OUTPOST_TERMS_SHARE_MAX = 0.35;

    /**
     * A layer 2 run starts at the outpost on the layer 1 floor (#320): the pod is at the bottom of the shaft with a full tank and climbs only the slabs it
     * bored, so it bores deeper on the same tank than a run that starts at the surface and climbs the whole shaft back. The outpost's prices (dearer fuel,
     * a smaller share of the ore) take a fifth to a third of the run, so the colony still pays more for the same ore, and the run still nets more than
     * the one that starts at the surface, so the outpost is worth building.
     */
    @GameTest
    public void aLayerTwoRunStartsAtTheOutpostWithAFullTankAndNetsMoreThanOneFromTheSurface(GameTestHelper helper) {
        Zone zone = Zone.load("upper_levels");
        PodStats stats = EarlyRunModel.mole(2, 2, 2);
        Run outpost = EarlyRunModel.layerTwoRun(zone, stats);
        Run surface = EarlyRunModel.run(zone, stats, EarlyRunModel.layerOneBlocks());
        double colonyNet = outpost.gross() * 100 / OutpostTuning.DEFAULT.sellPercent()
                - outpost.litres() * FuelTuning.DEFAULT.pricePerLitre();
        double share = 1 - outpost.net() / colonyNet;
        LOGGER.info(
                "[economy] layer 2 run from the outpost {}; from the surface {}; the outpost's prices take {} of the colony-priced net ${}",
                outpost,
                surface,
                share,
                Math.round(colonyNet));
        if (outpost.slabs() != OUTPOST_RUN_SLABS || Math.round(outpost.net()) != OUTPOST_RUN_NET) {
            throw failure(
                    helper,
                    "a layer 2 run from the outpost bores %d slabs and nets $%.0f, expected %d and $%d",
                    outpost.slabs(),
                    outpost.net(),
                    OUTPOST_RUN_SLABS,
                    OUTPOST_RUN_NET);
        }
        if (surface.slabs() != SURFACE_START_RUN_SLABS || Math.round(surface.net()) != SURFACE_START_RUN_NET) {
            throw failure(
                    helper,
                    "a layer 2 run from the surface bores %d slabs and nets $%.0f, expected %d and $%d",
                    surface.slabs(),
                    surface.net(),
                    SURFACE_START_RUN_SLABS,
                    SURFACE_START_RUN_NET);
        }
        if (outpost.litres() > stats.tankLitres()) {
            throw failure(
                    helper,
                    "a layer 2 run from the outpost burns %.1f L of a %.1f L tank: it has no pump underground",
                    outpost.litres(),
                    stats.tankLitres());
        }
        if (outpost.net() <= surface.net()) {
            throw failure(
                    helper,
                    "a run from the outpost nets $%.0f, no more than the $%.0f of one from the surface",
                    outpost.net(),
                    surface.net());
        }
        if (share < OUTPOST_TERMS_SHARE_MIN || share > OUTPOST_TERMS_SHARE_MAX) {
            throw failure(
                    helper,
                    "the outpost's prices take %.2f of the run's colony-priced net, outside %.2f to %.2f",
                    share,
                    OUTPOST_TERMS_SHARE_MIN,
                    OUTPOST_TERMS_SHARE_MAX);
        }
        helper.succeed();
    }

    /** The ore in the outpost kit's recipe (four Bronzium, two Ironium) is worth less than one layer 2 run, so a charter builds its outpost on the first one. */
    @GameTest
    public void theOutpostKitsOreCostsLessThanOneLayerTwoRun(GameTestHelper helper) {
        long ore = 4L * OreType.BRONZIUM.value() + 2L * OreType.IRONIUM.value();
        double run = upgradedRunInLayerTwo().net();
        LOGGER.info("[economy] outpost kit: ${} of ore against a layer 2 run of ${}", ore, Math.round(run));
        if (ore > run) {
            throw failure(helper, "the outpost kit's ore is worth $%d, more than a layer 2 run of $%.0f", ore, run);
        }
        helper.succeed();
    }

    /** The layer 2 runs start at the charter's outpost at the bottom of layer 1's shaft (#320), with a full tank; the Prospector takes this many of them, as it did from the surface. */
    @GameTest
    public void theProspectorRestoreTakesTheLayerTwoRunsThePlanSays(GameTestHelper helper) {
        int runs = upgradedRunInLayerTwo()
                .toAfford(HangarTuning.DEFAULT.restoreCost(Chassis.PROSPECTOR).money());
        if (runs != PROSPECTOR_RUNS) {
            throw failure(helper, "the Prospector restore takes %d layer 2 runs, expected %d", runs, PROSPECTOR_RUNS);
        }
        helper.succeed();
    }

    /**
     * Each tier costs at least twice the one below. Two tracks miss it from tier 1 to 2, and are only asked to cost
     * more: tier 1 is what it cost before it was crafted (#2195), and the heat shield's $750 to $1,250 and the coolant
     * system's $400 to $500 were set when tier 1 was not sold.
     */
    @GameTest
    public void everyTierCostsMoreThanTheOneBelow(GameTestHelper helper) {
        for (ComponentTrack track : ComponentTrack.values()) {
            for (int tier = 2; tier <= track.maxTier(); tier++) {
                long below = UpgradeTuning.DEFAULT.price(track, tier - 1);
                long price = UpgradeTuning.DEFAULT.price(track, tier);
                boolean closeStep =
                        tier == 2 && (track == ComponentTrack.HEAT_SHIELD || track == ComponentTrack.COOLANT);
                if (closeStep ? price <= below : price < 2 * below) {
                    throw failure(
                            helper,
                            "%s tier %d costs $%d, not enough over the $%d of tier %d",
                            track.id(),
                            tier,
                            price,
                            below,
                            tier - 1);
                }
            }
        }
        helper.succeed();
    }

    @GameTest
    public void theProspectorRestoreLandsNearTheEndOfOnboarding(GameTestHelper helper) {
        Run run = upgradedRunInLayerTwo();
        long money = HangarTuning.DEFAULT.restoreCost(Chassis.PROSPECTOR).money();
        int runs = run.toAfford(money);
        LOGGER.info(
                "[economy] Mole with tier 2 drill, tank and bay, layer 2 upper levels: {}; Prospector restore ${}: {} runs",
                run,
                money,
                runs);
        if (runs < RESTORE_RUNS_MIN || runs > RESTORE_RUNS_MAX) {
            throw failure(
                    helper,
                    "the Prospector restore costs $%d, which is %d runs of $%.0f; %d to %d are allowed",
                    money,
                    runs,
                    run.net(),
                    RESTORE_RUNS_MIN,
                    RESTORE_RUNS_MAX);
        }
        helper.succeed();
    }

    /**
     * #1679: the Prospector restore takes Einsteinium, not Cicatrium, and no advance. A Mole crew mines too little of
     * it in layer 2 (Prospector's Run is the only zone that holds it), so each wreck site's locker holds the restore's
     * Einsteinium (LootTableDropsTest). This pins the price and logs the ore's pace beside the money's.
     */
    @GameTest
    public void theProspectorRestoreTakesOneEinsteiniumAndNoCicatrium(GameTestHelper helper) {
        HangarTuning.RestoreCost cost = HangarTuning.DEFAULT.restoreCost(Chassis.PROSPECTOR);
        HangarTuning.Catalyst catalyst =
                cost.catalyst().orElseThrow(() -> failure(helper, "the Prospector restore takes no catalyst"));
        Zone deepest = Zone.load("prospectors_run");
        Run run = EarlyRunModel.layerTwoRun(deepest, EarlyRunModel.mole(2, 2, 2));
        double perRun = run.ores() * deepest.chances().getOrDefault(OreType.EINSTEINIUM, 0.0) / deepest.oreChance();
        LOGGER.info(
                "[economy] Prospector restore: ${} ({} runs) and {} {}; from the ore alone, at {} per run in prospectors_run, {} runs",
                cost.money(),
                upgradedRunInLayerTwo().toAfford(cost.money()),
                catalyst.count(),
                catalyst.ore().itemId(),
                perRun,
                Math.ceil(catalyst.count() / perRun));
        // The repair station sells more (CatalystShop): above the ore's sale value, so selling the locker's Einsteinium
        // and buying it back loses money.
        if (catalyst.price() <= catalyst.ore().value()) {
            throw failure(
                    helper,
                    "the station sells %s for $%d, not above its $%d sale value",
                    catalyst.ore().itemId(),
                    catalyst.price(),
                    catalyst.ore().value());
        }
        if (catalyst.ore() != OreType.EINSTEINIUM || catalyst.count() != 1 || cost.money() != 2_500) {
            throw failure(
                    helper,
                    "the Prospector restore costs $%d and %d %s, the user set $2,500 and 1 Einsteinium",
                    cost.money(),
                    catalyst.count(),
                    catalyst.ore().itemId());
        }
        helper.succeed();
    }

    /**
     * #1445: Cicatrium sells for more than any other ore of the layers above layer 3 (#1685 put dearer ores in layer
     * 3), and one find is worth at least the Prospector restore's money, so a crew that digs one up has a windfall to
     * spend; but it is rare enough that its expected sale stays a minor share of a run's income.
     */
    @GameTest
    public void cicatriumIsLayerTwosDearestOreAndStillNotAnIncomeStream(GameTestHelper helper) {
        Zone deepest = Zone.load("prospectors_run");
        Run run = EarlyRunModel.layerTwoRun(deepest, EarlyRunModel.mole(2, 2, 2));
        double sold = run.cicatrium() * OreType.CICATRIUM.value();
        LOGGER.info(
                "[economy] a layer 2 run in prospectors_run: {} Cicatrium, ${} if sold, against ${} of other ore;"
                        + " one find is worth {} such runs",
                run.cicatrium(),
                Math.round(sold),
                Math.round(run.net()),
                OreType.CICATRIUM.value() / run.net());
        for (OreType ore : EarlyRunModel.oresOfLayers(2)) {
            if (ore != OreType.CICATRIUM && ore.value() >= OreType.CICATRIUM.value()) {
                throw failure(
                        helper,
                        "%s, a layer 1 or 2 ore, sells for $%d, at or above Cicatrium's $%d: the user made Cicatrium the"
                                + " dearest ore above layer 3",
                        ore.itemId(),
                        ore.value(),
                        OreType.CICATRIUM.value());
            }
        }
        long restore = HangarTuning.DEFAULT.restoreCost(Chassis.PROSPECTOR).money();
        if (OreType.CICATRIUM.value() < restore) {
            throw failure(
                    helper,
                    "Cicatrium sells for $%d, under the Prospector restore's $%d: one find should pay for it",
                    OreType.CICATRIUM.value(),
                    restore);
        }
        if (sold > CICATRIUM_SALE_SHARE * run.net()) {
            throw failure(
                    helper,
                    "Cicatrium sells for $%d, so a run's %.3f of it is $%.0f, over %.0f%% of the $%.0f that its other ore nets",
                    OreType.CICATRIUM.value(),
                    run.cicatrium(),
                    sold,
                    CICATRIUM_SALE_SHARE * 100,
                    run.net());
        }
        helper.succeed();
    }

    /**
     * The layer 3 bound (#1685), the rule layer 2 keeps for its tier 3s: a tier 4 part ($5,000, the standard ladder's)
     * takes at most {@value #LAYER_THREE_TIER_FOUR_RUNS} layer 3 runs of a Prospector with tier 3 parts, from the
     * outpost, in each zone of layer 3. Each zone is also pinned at the runs it measures, so a jump in layer 3's income
     * (a chance or a price retuned) fails here rather than passing under the ceiling.
     */
    private static final int LAYER_THREE_TIER_FOUR_RUNS = 4;

    /** The runs each layer 3 zone measures for a tier 4 part: the floor a richer table would fall through. */
    private static final Map<String, Integer> LAYER_THREE_MEASURED_RUNS =
            Map.of("garden", 3, "spore_fields", 3, "quiet", 2);

    @GameTest
    public void aTierFourPartTakesAtMostFourLayerThreeRunsOfAProspector(GameTestHelper helper) {
        long tierFour = UpgradeTuning.DEFAULT.price(ComponentTrack.DRILL, 4);
        if (tierFour != 5000L) {
            throw failure(helper, "a tier 4 part of the standard ladder costs $5000, found $%d", tierFour);
        }
        for (String name : EarlyRunModel.zoneNames(3)) {
            Run run = EarlyRunModel.layerThreeRun(Chassis.PROSPECTOR, Zone.load(name), EarlyRunModel.mole(3, 3, 3), 0f);
            int runs = run.toAfford(tierFour);
            LOGGER.info(
                    "[economy] a tier 4 part ${}: {} Prospector layer 3 runs in {} of {}", tierFour, runs, name, run);
            int measured = Objects.requireNonNull(
                    LAYER_THREE_MEASURED_RUNS.get(name), () -> name + " has no measured runs; add it");
            if (runs > LAYER_THREE_TIER_FOUR_RUNS || runs < measured) {
                throw failure(
                        helper,
                        "a tier 4 part costs $%d, which is %d Prospector layer 3 runs of $%.0f in %s; at most %d are"
                                + " allowed, and %d were measured (a richer zone falls under it: retune or re-measure)",
                        tierFour,
                        runs,
                        run.net(),
                        name,
                        LAYER_THREE_TIER_FOUR_RUNS,
                        measured);
            }
        }
        helper.succeed();
    }

    @GameTest
    public void mendingAStockHullCostsNoMoreThanOneRun(GameTestHelper helper) {
        Run run = stockRunInLayerOne();
        long full = Math.round(PodStats.base().maxHull()) * RepairTuning.DEFAULT.repairCostPerHp();
        LOGGER.info("[economy] full repair of the stock hull: ${} against a run of ${}", full, Math.round(run.net()));
        if (full > run.net()) {
            throw failure(
                    helper, "a full repair of the stock hull costs $%d, more than the $%.0f of a run", full, run.net());
        }
        helper.succeed();
    }

    @GameTest
    public void theFoundersHandsRewardIsWhatTheTenBronziumFetch(GameTestHelper helper) {
        WorkOrder order = WorkOrder.FOUNDERS_HANDS;
        long sold = (long) order.quantity() * OreType.BRONZIUM.value();
        if (order.reward() != sold) {
            throw failure(
                    helper,
                    "the order pays $%d, but its %d bronzium sell for $%d",
                    order.reward(),
                    order.quantity(),
                    sold);
        }
        helper.succeed();
    }

    @GameTest
    public void everyRepairItemIsAffordableForTheLayerItMattersIn(GameTestHelper helper) {
        if (ITEM_TARGETS.size() != Consumable.values().length) {
            throw failure(
                    helper,
                    "the test has targets for %d items, the shop sells %d",
                    ITEM_TARGETS.size(),
                    Consumable.values().length);
        }
        Run layerOne = stockRunInLayerOne();
        Run layerTwo = upgradedRunInLayerTwo();
        for (Consumable item : Consumable.values()) {
            Target target = Objects.requireNonNull(ITEM_TARGETS.get(item), () -> "no target for " + item);
            Run run = target.layerTwo() ? layerTwo : layerOne;
            double runs = item.price() / run.net();
            LOGGER.info("[economy] {} ${}: {} runs of ${}", item, item.price(), runs, Math.round(run.net()));
            if (runs > target.maxRuns() || runs < target.minRuns()) {
                throw failure(
                        helper,
                        "%s costs $%d, which is %.2f runs of $%.0f; %.2f to %.2f are allowed",
                        item,
                        item.price(),
                        runs,
                        run.net(),
                        target.minRuns(),
                        target.maxRuns());
            }
        }
        helper.succeed();
    }

    /**
     * (A) A hand drill costs at least twice the Mole's tier 3 pod drill, and the rock drill more than its tier 4: a
     * hand going deeper is never the cheap way down (#1647).
     */
    @GameTest
    public void theHandDrillsCostMoreThanThePodDrillsThatDoTheSameJob(GameTestHelper helper) {
        long tierThree = UpgradeTuning.DEFAULT.price(ComponentTrack.DRILL, 3);
        long tierFour = UpgradeTuning.DEFAULT.price(ComponentTrack.DRILL, 4);
        if (Consumable.HAND_DRILL.price() < 2 * tierThree || Consumable.ROCK_DRILL.price() <= tierFour) {
            throw failure(
                    helper,
                    "the hand drill costs $%d (tier 3 pod drill $%d) and the rock drill $%d (tier 4 $%d)",
                    Consumable.HAND_DRILL.price(),
                    tierThree,
                    Consumable.ROCK_DRILL.price(),
                    tierFour);
        }
        helper.succeed();
    }

    /**
     * Each nanobot tier (#1671) is the better buy on the hull it serves: MK 2 on a tier 2 hull (a layer 2 Mole's) costs
     * less a hull point than MK 1, and MK 3 on a tier 3 hull less than MK 2. MK 3 is also paid in under one Prospector
     * layer 2 run with tier 3 parts, the pod that fits a tier 3 hull.
     */
    @GameTest
    public void theNanobotTiersCostLessAHullPointOnTheHullsTheyServe(GameTestHelper helper) {
        RepairTuning tuning = RepairTuning.DEFAULT;
        float tierThreeHull = PodComponents.axisAt(ComponentTrack.HULL, PartAxis.MAX_HULL, 3);
        double mkOne = Consumable.HULL_NANOBOTS.price() / (double) tuning.nanobotHp();
        double mkTwo = Consumable.HULL_NANOBOTS_MK2.price() / (double) tuning.nanobotMk2Hp();
        double mkThree = Consumable.HULL_NANOBOTS_MK3.price() / (double) (tuning.nanobotMk3Share() * tierThreeHull);
        Run prospector = EarlyRunModel.run(
                Chassis.PROSPECTOR,
                Zone.load("upper_levels"),
                EarlyRunModel.mole(3, 3, 3),
                EarlyRunModel.layerOneBlocks(),
                0f);
        double prospectorRuns = Consumable.HULL_NANOBOTS_MK3.price() / prospector.net();
        LOGGER.info(
                "[economy] nanobots a hull point: MK 1 ${}, MK 2 ${}, MK 3 on a {} hull ${}; MK 3 is {} Prospector runs",
                mkOne,
                mkTwo,
                tierThreeHull,
                mkThree,
                prospectorRuns);
        if (!(mkTwo < mkOne && mkThree < mkTwo) || prospectorRuns >= 1) {
            throw failure(
                    helper,
                    "nanobots a hull point should fall with the tier: MK 1 $%.2f, MK 2 $%.2f, MK 3 $%.2f on %.0f hull;"
                            + " MK 3 is %.2f Prospector runs (under 1)",
                    mkOne,
                    mkTwo,
                    mkThree,
                    tierThreeHull,
                    prospectorRuns);
        }
        helper.succeed();
    }

    @GameTest
    public void theDearerItemOfEachPairCostsMore(GameTestHelper helper) {
        if (Consumable.DYNAMITE.price() >= Consumable.PLASTIC_EXPLOSIVES.price()) {
            throw failure(
                    helper,
                    "the plastic explosives outdo the dynamite, so they must cost more than its $%d, not $%d",
                    Consumable.DYNAMITE.price(),
                    Consumable.PLASTIC_EXPLOSIVES.price());
        }
        if (Consumable.QUANTUM_TELEPORTER.price() >= Consumable.MATTER_TRANSMITTER.price()) {
            throw failure(
                    helper,
                    "the transmitter must cost more than the teleporter's $%d, not $%d",
                    Consumable.QUANTUM_TELEPORTER.price(),
                    Consumable.MATTER_TRANSMITTER.price());
        }
        helper.succeed();
    }

    /**
     * The blasting charge (#509) is the price of a straight shaft. A straight layer 1 bore needs one charge for each refused stretch of 2 rows the drill meets, less
     * those that a charge already blasted: a charge clears {@code chargeDepth} rows, so after one the next {@code chargeDepth / 2 - 1} stretches cost nothing. The
     * bore bot measured 5.0 a bore at 2 rows and 4.5 at 4 (#1458), against the 5.4 and 5.0 counted here, which reach the crust as no measured bore did. The whole
     * shaft must cost a few stock layer 1 runs at most: a shaft is a one-off the charter keeps, but a price that no run could pay for would make the answer a joke.
     */
    @GameTest
    public void aStraightLayerOneShaftCostsAtMostThreeStockRunsInCharges(GameTestHelper helper) {
        int height = EarlyRunModel.layerOneBlocks();
        double slabCells = Chassis.MOLE.slabCells();
        double refusedSlabs = 0;
        for (int zone = 0; zone < Zones.count(1); zone++) {
            String name = zone == 0 ? "topsoil_claims" : zone == 1 ? "stone_benches" : "deep_claim";
            Zones.Span span = Zones.span(Zones.count(1), 0, height, zone);
            // Layer 1's crust (3 blocks) is bored by hand through the breach, not blasted.
            int blocks = span.size() - (zone == Zones.count(1) - 1 ? 3 : 0);
            double slabs = blocks / 2.0;
            double refused = 1 - Math.pow(1 - EarlyRunModel.companyRockChance(name), slabCells);
            // A renewal count: each charge also clears the stretches under the refused one.
            refusedSlabs += slabs * refused / (1 + (RepairTuning.DEFAULT.chargeDepth() / 2.0 - 1) * refused);
        }
        double cost = refusedSlabs * Consumable.BLASTING_CHARGE.price();
        Run run = stockRunInLayerOne();
        LOGGER.info(
                "[economy] straight layer 1 shaft: {} refused slabs, ${} in blasting charges, {} runs of ${}",
                refusedSlabs,
                Math.round(cost),
                cost / run.net(),
                Math.round(run.net()));
        if (refusedSlabs < 1) {
            throw failure(
                    helper,
                    "a layer 1 shaft meets %.2f refused slabs, so the charge has nothing to answer",
                    refusedSlabs);
        }
        if (cost > STRAIGHT_SHAFT_RUNS * run.net()) {
            throw failure(
                    helper,
                    "a straight layer 1 shaft needs about %.1f charges at $%d, $%.0f, more than %d stock runs of $%.0f",
                    refusedSlabs,
                    Consumable.BLASTING_CHARGE.price(),
                    cost,
                    STRAIGHT_SHAFT_RUNS,
                    run.net());
        }
        helper.succeed();
    }

    /**
     * The shaped charge (#526) is the dearer rung: it must cost more than the two blasting charges that clear a short stretch and less than the three that clear a thick one, so
     * it is the buy for a thick stretch and never for a short one.
     */
    @GameTest
    public void theShapedChargeCostsMoreThanTwoBlastingChargesAndLessThanThree(GameTestHelper helper) {
        long blasting = Consumable.BLASTING_CHARGE.price();
        long shaped = Consumable.SHAPED_CHARGE.price();
        if (shaped <= 2 * blasting || shaped >= 3 * blasting) {
            throw failure(
                    helper,
                    "the shaped charge costs $%d, it must be over two blasting charges ($%d) and under three ($%d)",
                    shaped,
                    2 * blasting,
                    3 * blasting);
        }
        if (RepairTuning.DEFAULT.shapedDepth() < 3 * RepairTuning.DEFAULT.chargeDepth()) {
            throw failure(
                    helper,
                    "a shaped charge reaches %d rows, it must reach the 3 x %d that three blasting charges do",
                    RepairTuning.DEFAULT.shapedDepth(),
                    RepairTuning.DEFAULT.chargeDepth());
        }
        helper.succeed();
    }

    /**
     * The drill that bites Company rock (#526) is slow and no cheaper per slab than a blasting charge: the tier buys freedom from carrying charges, not a discount, so charges stay the
     * cheaper, quicker answer for a few slabs. A bitten slab at layer 2 depth, in fuel and hull repair, must cost between one and two times a blasting charge's share of a slab (its price
     * over the rows it clears), and take at least five times as long as a stone slab. The tier's price is in the log: it is the Prospector's best drill, which a pilot buys for its speed.
     */
    @GameTest
    public void aBittenCompanyRockSlabCostsOneToTwoBlastingChargeSlabsAndTakesMuchLongerThanStone(
            GameTestHelper helper) {
        int tier = PodRockBiteTuning.DEFAULT.minTier();
        PodStats drill = EarlyRunModel.mole(tier, 0, 0);
        double depth = EarlyRunModel.layerOneBlocks() + 50;
        EarlyRunModel.Bite bite = EarlyRunModel.biteSlab(drill, depth);
        double chargePerSlab = (double) Consumable.BLASTING_CHARGE.price() / RepairTuning.DEFAULT.chargeDepth();
        double stoneSeconds =
                PodDrill.drillTicks(drill, Blocks.STONE.defaultDestroyTime(), (int) Math.round(depth)) / 20.0;
        long price = UpgradeTuning.DEFAULT.price(ComponentTrack.DRILL, tier);
        Run layerTwo = upgradedRunInLayerTwo();
        LOGGER.info(
                "[economy] bitten slab at depth {}: {} s, {} L, {} hull, ${} against ${} a slab of a blasting charge and {} s of stone; the tier {} drill costs ${}, {} layer 2 runs of ${}",
                depth,
                bite.seconds(),
                bite.litres(),
                bite.hull(),
                bite.dollars(),
                chargePerSlab,
                stoneSeconds,
                tier,
                price,
                price / layerTwo.net(),
                Math.round(layerTwo.net()));
        if (bite.dollars() < chargePerSlab || bite.dollars() > 2 * chargePerSlab) {
            throw failure(
                    helper,
                    "a bitten slab costs $%.2f, it must be between one and two times a blasting charge's $%.2f a slab",
                    bite.dollars(),
                    chargePerSlab);
        }
        if (bite.seconds() < 5 * stoneSeconds) {
            throw failure(
                    helper,
                    "a bitten slab takes %.1f s, it must take at least five times a stone slab's %.1f s",
                    bite.seconds(),
                    stoneSeconds);
        }
        helper.succeed();
    }

    @GameTest
    public void theNanobotsCostMoreThanMendingTheSameHullAtTheStation(GameTestHelper helper) {
        long atStation = Math.round(RepairTuning.DEFAULT.nanobotHp()) * RepairTuning.DEFAULT.repairCostPerHp();
        if (Consumable.HULL_NANOBOTS.price() <= atStation) {
            throw failure(
                    helper,
                    "the nanobots cost $%d, no more than the $%d that the station charges for their %.0f HP",
                    Consumable.HULL_NANOBOTS.price(),
                    atStation,
                    RepairTuning.DEFAULT.nanobotHp());
        }
        helper.succeed();
    }
}
