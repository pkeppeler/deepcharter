package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.market.MarketTuning;
import io.github.pkeppeler.deepcharter.ore.BuriedScrap;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel.Run;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel.Zone;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for #1959, metal from the dig (mechanics.md, "Metal from the dig"): what a layer 1 run of a stock
 * Mole brings home in scrap iron and scrap copper from buried scrap, beside what a salvage crate holds and what the
 * press makes of a hopper run's spoil. A run's bore comes from {@link EarlyRunModel} (modelled: its slabs, the Mole's
 * four cells a slab and its {@link EarlyRunModel#YIELD}), the chance of buried scrap from the shipped zone fill (which
 * {@code OrePlacementTest} counts in the world), and what a block or a crate holds from the real loot tables with fixed
 * seeds. No world is built. {@code PodDrillTest} anchors the model: a real pod bores slabs of buried scrap and keeps
 * every cell at {@link #scrapPerBlock}.
 */
public class DigMetalTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(DigMetalTest.class);

    /** Seeds to roll a table with: enough that a mean is within a few per cent of the exact value. */
    private static final int SAMPLED = 4000;

    /** The iron of a large craft, what the four retired Mole parts took (#2196): the yardstick of the dig's pacing. */
    private static final int MOLE_IRON = 14;

    /** The iron of a tow cable (SalvageRenewalTest). */
    private static final int TOW_CABLE_IRON = 6;

    /**
     * A Mole's iron from buried scrap alone takes this many stock layer 1 runs, both ends inclusive: no fewer, so the
     * first pod stays the yard's and a player's lot, and no more, so the dig stays a source (the design log says 14).
     */
    private static final int MIN_RUNS_FOR_A_MOLE = 12;

    private static final int MAX_RUNS_FOR_A_MOLE = 16;

    /** A tow cable's iron from the dig alone takes this many runs, both ends inclusive (the design log says 6). */
    private static final int MIN_RUNS_FOR_A_TOW_CABLE = 5;

    private static final int MAX_RUNS_FOR_A_TOW_CABLE = 7;

    /**
     * A stock Topsoil run digs this share of a yard crate's metal, both ends inclusive (the design log says 0.84):
     * about a crate's, never more than one.
     */
    private static final double MIN_CRATES_A_RUN = 0.7;

    private static final double MAX_CRATES_A_RUN = 1.0;

    /** Scrap iron and scrap copper, each a mean count. */
    private record Metal(double iron, double copper) {
        double total() {
            return iron + copper;
        }

        Metal times(double factor) {
            return new Metal(iron * factor, copper * factor);
        }
    }

    private static Item item(String path) {
        return BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path));
    }

    /** The mean scrap of one {@code broken} block over {@value #SAMPLED} breaks, from its real loot table. */
    private static Metal perBreak(GameTestHelper helper, Block broken) {
        Item iron = item("scrap_iron");
        Item copper = item("scrap_copper");
        long ironCount = 0;
        long copperCount = 0;
        for (int seed = 1; seed <= SAMPLED; seed++) {
            for (ItemStack drop : SalvageBootstrapTest.drops(helper.getLevel(), broken, seed)) {
                if (drop.is(iron)) {
                    ironCount += drop.getCount();
                } else if (drop.is(copper)) {
                    copperCount += drop.getCount();
                }
            }
        }
        return new Metal((double) ironCount / SAMPLED, (double) copperCount / SAMPLED);
    }

    /** The mean scrap of a block of buried scrap, iron and copper: the model's per-block figure. */
    static double scrapPerBlock(GameTestHelper helper) {
        return perBreak(helper, BuriedScrap.BLOCK).total();
    }

    /** The layer 1 zones, top to bottom: the top is the old claims' ground, where the junk lies thickest. */
    private static List<String> layerOneZones() {
        return EarlyRunModel.zoneNames(1);
    }

    /**
     * The stock Mole's run in the zone at {@code index} of layer 1: from the surface for the top zone, and from the
     * foot of an open shaft to the zone's top for the others (A: the pod drives down the charter's old shaft).
     */
    private static Run stockRun(int index) {
        Zone zone = Zone.load(layerOneZones().get(index));
        int shaft = EarlyRunModel.layerOneBlocks() * index / layerOneZones().size();
        return EarlyRunModel.run(zone, PodStats.base(), shaft);
    }

    /** Blocks of buried scrap a run bores, in expectation: its slabs' cells, the share a player gets, the chance. */
    private static double scrapBlocks(int index, Run run) {
        double chance = EarlyRunModel.placedChance(layerOneZones().get(index), BuriedScrap.ID.toString());
        return run.slabs() * Chassis.MOLE.slabCells() * EarlyRunModel.YIELD * chance;
    }

    /** The scrap a stock layer 1 run in the top zone brings home: the run a new charter makes first. */
    private static Metal dugInATopZoneRun(GameTestHelper helper) {
        return perBreak(helper, BuriedScrap.BLOCK).times(scrapBlocks(0, stockRun(0)));
    }

    /** The scrap the press makes of a hopper Mole's layer 1 run, as {@code SalvageRenewalTest} counts it. */
    private static Metal pressedFromATopZoneRun(GameTestHelper helper) {
        Zone zone = Zone.load(layerOneZones().getFirst());
        Run run = EarlyRunModel.run(zone, PodStats.base(), 0, EarlyRunModel.hopperMass());
        double crates = (double) EarlyRunModel.spoil(Chassis.MOLE, zone, run) / MarketTuning.DEFAULT.spoilPerCrate();
        return perBreak(helper, SurfaceBlocks.SALVAGE_CRATE).times(crates);
    }

    /**
     * The table of the PR and the design log: per zone, the run's slabs and the scrap it digs, beside a crate and the
     * press. A run in the top zone digs at least a scrap, and {@value #MIN_CRATES_A_RUN} to {@value #MAX_CRATES_A_RUN}
     * of a crate's metal.
     */
    @GameTest
    public void aLayerOneRunDigsAtLeastAScrap(GameTestHelper helper) {
        Metal perBlock = perBreak(helper, BuriedScrap.BLOCK);
        Metal crate = perBreak(helper, SurfaceBlocks.SALVAGE_CRATE);
        Metal pressed = pressedFromATopZoneRun(helper);
        LOGGER.info(
                "[dig-metal] a block of buried scrap: {} iron, {} copper; a yard crate: {} iron, {} copper",
                fmt(perBlock.iron()),
                fmt(perBlock.copper()),
                fmt(crate.iron()),
                fmt(crate.copper()));
        for (int index = 0; index < layerOneZones().size(); index++) {
            Run run = stockRun(index);
            double blocks = scrapBlocks(index, run);
            Metal dug = perBlock.times(blocks);
            LOGGER.info(
                    "[dig-metal] {}: a stock run bores {} slabs, {} blocks of buried scrap: {} iron, {} copper ({}"
                            + " crates' metal)",
                    layerOneZones().get(index),
                    run.slabs(),
                    fmt(blocks),
                    fmt(dug.iron()),
                    fmt(dug.copper()),
                    fmt(dug.total() / crate.total()));
        }
        LOGGER.info(
                "[dig-metal] the press, a hopper run of the top zone: {} iron, {} copper",
                fmt(pressed.iron()),
                fmt(pressed.copper()));
        Metal dug = dugInATopZoneRun(helper);
        double crates = dug.total() / crate.total();
        if (dug.total() < 1 || crates < MIN_CRATES_A_RUN || crates > MAX_CRATES_A_RUN) {
            throw failure(
                    helper,
                    "a stock layer 1 run digs %.2f scrap, %.2f of a crate's metal; expected at least one scrap and %.2f"
                            + " to %.2f crates",
                    dug.total(),
                    crates,
                    MIN_CRATES_A_RUN,
                    MAX_CRATES_A_RUN);
        }
        helper.succeed();
    }

    /**
     * The press, which needs the hopper, stays the bigger renewable source: a stock run digs less metal than the press
     * makes of a hopper run's spoil, so the hopper keeps its reason, and a pod with both gets both.
     */
    @GameTest
    public void theDigGivesLessMetalThanThePress(GameTestHelper helper) {
        Metal dug = dugInATopZoneRun(helper);
        Metal pressed = pressedFromATopZoneRun(helper);
        if (dug.total() >= pressed.total()) {
            throw failure(
                    helper,
                    "a stock run digs %.2f scrap and the press makes %.2f of a hopper run; the press should stay ahead",
                    dug.total(),
                    pressed.total());
        }
        helper.succeed();
    }

    /**
     * Neither a flood nor a trickle: a Mole's iron from buried scrap alone takes {@value #MIN_RUNS_FOR_A_MOLE} to
     * {@value #MAX_RUNS_FOR_A_MOLE} runs, so the crates still build the first pod, and a tow cable's {@value
     * #MIN_RUNS_FOR_A_TOW_CABLE} to {@value #MAX_RUNS_FOR_A_TOW_CABLE}.
     */
    @GameTest
    public void aMolesIronTakesManyRunsAndATowCablesAFew(GameTestHelper helper) {
        double iron = dugInATopZoneRun(helper).iron();
        int forAMole = (int) Math.ceil(MOLE_IRON / iron);
        int forACable = (int) Math.ceil(TOW_CABLE_IRON / iron);
        LOGGER.info("[dig-metal] by the dig alone: a Mole's iron in {} runs, a tow cable's in {}", forAMole, forACable);
        if (forAMole < MIN_RUNS_FOR_A_MOLE
                || forAMole > MAX_RUNS_FOR_A_MOLE
                || forACable < MIN_RUNS_FOR_A_TOW_CABLE
                || forACable > MAX_RUNS_FOR_A_TOW_CABLE) {
            throw failure(
                    helper,
                    "the dig gives a Mole's %d iron in %d runs (%d to %d) and a tow cable's %d in %d (%d to %d)",
                    MOLE_IRON,
                    forAMole,
                    MIN_RUNS_FOR_A_MOLE,
                    MAX_RUNS_FOR_A_MOLE,
                    TOW_CABLE_IRON,
                    forACable,
                    MIN_RUNS_FOR_A_TOW_CABLE,
                    MAX_RUNS_FOR_A_TOW_CABLE);
        }
        helper.succeed();
    }

    /** Iron leads in what a block of buried scrap gives, since tools, units and the Mole take more iron than copper. */
    @GameTest
    public void aBlockOfBuriedScrapGivesMoreIronThanCopper(GameTestHelper helper) {
        Metal perBlock = perBreak(helper, BuriedScrap.BLOCK);
        if (perBlock.iron() <= perBlock.copper()) {
            throw failure(
                    helper,
                    "a block of buried scrap gives %.2f iron and %.2f copper; iron should lead",
                    perBlock.iron(),
                    perBlock.copper());
        }
        helper.succeed();
    }

    /** The junk thins with depth, since the old claims worked the top of the Claim: each layer 1 zone has less. */
    @GameTest
    public void buriedScrapThinsWithDepthThroughLayerOne(GameTestHelper helper) {
        double above = Double.MAX_VALUE;
        for (String name : layerOneZones()) {
            double chance = EarlyRunModel.placedChance(name, BuriedScrap.ID.toString());
            if (chance <= 0 || chance >= above) {
                throw failure(
                        helper,
                        "%s places buried scrap at %s; every layer 1 zone places some, fewer than the zone above",
                        name,
                        chance);
            }
            above = chance;
        }
        helper.succeed();
    }

    private static String fmt(double value) {
        return String.format("%.2f", value);
    }
}
