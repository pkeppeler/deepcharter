package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.economy.Economy;
import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.ConvoyNine;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.DepthRatings;
import io.github.pkeppeler.deepcharter.outpost.RatingAxis;
import io.github.pkeppeler.deepcharter.pod.BadgerTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodLinerTuning;
import io.github.pkeppeler.deepcharter.pod.PodSounderTuning;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.start.Stage;
import io.github.pkeppeler.deepcharter.start.StageKits;
import io.github.pkeppeler.deepcharter.suit.SuitTrack;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import io.github.pkeppeler.deepcharter.test.support.balance.BalanceFiles;
import io.github.pkeppeler.deepcharter.test.support.balance.CaveSurvey;
import io.github.pkeppeler.deepcharter.test.support.balance.Dive;
import io.github.pkeppeler.deepcharter.test.support.balance.Dives;
import io.github.pkeppeler.deepcharter.test.support.balance.Entries;
import io.github.pkeppeler.deepcharter.test.support.balance.HullChance;
import io.github.pkeppeler.deepcharter.test.support.balance.Limits;
import io.github.pkeppeler.deepcharter.test.support.balance.Prices;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Climb;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Shopper;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.WhatIf;
import io.github.pkeppeler.deepcharter.test.support.balance.Questions;
import io.github.pkeppeler.deepcharter.test.support.balance.RealPods;
import io.github.pkeppeler.deepcharter.test.support.balance.Snapshot;
import io.github.pkeppeler.deepcharter.test.support.balance.StageFile;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The progression model (#2294, ADR 0222): held to the one real playtest that was timed, and the balance it gives
 * held to the committed {@code balance/snapshot.txt}. No world is built.
 */
public class BalanceModelTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(BalanceModelTest.class);

    /**
     * The playtest of 2026-12-22 (#2267), from {@code /deepcharter rampup}: the operator reached layer 1 at 20:39 of
     * play time, sold at 23:00 and bought their first part 8 seconds later.
     */
    private static final double PLAYED_TO_FIRST_SALE = (23 * 60) - (20 * 60 + 39);

    /** How far the model's first sale may be from the played one, as a share of it. */
    private static final double FIRST_SALE_MARGIN = 0.25;
    /** About this long after their first part, the operator said that they could buy "all the upgrades". */
    private static final double PLAYED_TO_ALL_UPGRADES = 12 * 60 + 8;

    /** Minutes by which one more of mass on every pod may move layer 3. */
    private static final double MOST_FOR_ONE_OF_MASS = 25;

    /** What "all the upgrades" is read as: the main tracks at the best tier a Mole takes, and those before. */
    private static final List<String> A_MOLES_BEST = List.of(
            "scanner 1",
            "cargo_bay 1",
            "drill 1",
            "fuel_tank 1",
            "hull 1",
            "engine 1",
            "cargo_bay 2",
            "drill 2",
            "fuel_tank 2",
            "hull 2",
            "engine 2");

    /**
     * What those parts cost and layer 1's ores sold for on the day of the playtest, over the part traded in: $3,350 in
     * all with the scanner. Literals on purpose: a new price does not change what was played.
     */
    private static Prices thatDaysDollars() {
        return new Prices(Map.ofEntries(
                Map.entry(Entries.of("part/scanner_1"), 100.0),
                Map.entry(Entries.of("part/cargo_bay_1"), 200.0),
                Map.entry(Entries.of("part/drill_1"), 200.0),
                Map.entry(Entries.of("part/fuel_tank_1"), 200.0),
                Map.entry(Entries.of("part/hull_1"), 200.0),
                Map.entry(Entries.of("part/engine_1"), 200.0),
                Map.entry(Entries.of("part/cargo_bay_2"), 450.0),
                Map.entry(Entries.of("part/drill_2"), 450.0),
                Map.entry(Entries.of("part/fuel_tank_2"), 450.0),
                Map.entry(Entries.of("part/hull_2"), 450.0),
                Map.entry(Entries.of("part/engine_2"), 450.0),
                Map.entry(OreType.IRONIUM.sale(), 30.0),
                Map.entry(OreType.BRONZIUM.sale(), 60.0),
                Map.entry(OreType.SILVERIUM.sale(), 100.0),
                Map.entry(OreType.GOLDIUM.sale(), 250.0),
                Map.entry(OreType.PLATINIUM.sale(), 750.0)));
    }

    /**
     * #2550: a tier 5 part is left out of what takes a crew deeper only while no built layer asks for one. The day
     * layer 5 is in, it counts there, and a bad price for it shows.
     */
    @GameTest
    public void aPartIsAheadOfTheLayersOnlyUntilTheLayerThatAsksForItIsBuilt(GameTestHelper helper) {
        Set<Integer> ahead = Dives.tiersAheadOfTheLayers();
        expect(
                helper,
                !ahead.contains(4) && ahead.contains(5) == CampaignBands.lastLayer() < 5,
                "with layer %s the last one built, the parts ahead of the layers are of tiers %s",
                CampaignBands.lastLayer(),
                ahead);
        expect(
                helper,
                CaveSurvey.podOf(5).equals(Chassis.HAULER),
                "layer 5 is worked in a Hauler, the model says a %s",
                CaveSurvey.podOf(5).id());
        helper.succeed();
    }

    /**
     * #2550: a crew that buys a Hauler earns more in it than in the Badger it was bought with from its first dive, with
     * the parts that the Badger held: the main ones alone, as a crew has that only goes deeper, or every one.
     */
    @GameTest
    public void aHaulerPaysFromTheDayItIsBought(GameTestHelper helper) {
        int tier = Chassis.BADGER.tierCap();
        double least = Limits.value("payoff_least");
        for (boolean everyPart : List.of(false, true)) {
            double badger = Dives.dollarsAMinute(ConvoyNine.LAYER, Chassis.BADGER, tier, everyPart);
            double hauler = Dives.dollarsAMinute(ConvoyNine.LAYER, Chassis.HAULER, tier, everyPart);
            LOGGER.info("[balance] layer 4, every part {}: Badger ${}, Hauler ${} a minute", everyPart, badger, hauler);
            expect(
                    helper,
                    hauler >= badger * (1 + least),
                    "with %s at tier %s a Hauler brings $%s a minute and a Badger $%s, under %s more",
                    everyPart ? "every part" : "the main parts",
                    tier,
                    Math.round(hauler),
                    Math.round(badger),
                    least);
        }
        helper.succeed();
    }

    @GameTest
    public void theBalanceIsWhatTheCommittedSnapshotSays(GameTestHelper helper) {
        BalanceFiles.check(BalanceFiles.SNAPSHOT, new Snapshot().lines()).ifPresent(problem -> {
            throw failure(helper, "%s", problem);
        });
        helper.succeed();
    }

    /** What a later start hands out is what the model says a crew owns there (#2345). */
    @GameTest
    public void theBalanceIsWhatTheCommittedStagesSay(GameTestHelper helper) {
        BalanceFiles.check(BalanceFiles.STAGES, StageFile.lines()).ifPresent(problem -> {
            throw failure(helper, "%s", problem);
        });
        helper.succeed();
    }

    /** Of {@link #aLaterStartsCashMovesNoMoreThanAPrice}, in dollars. */
    private static final double PRICE_MOVE = 300;

    /**
     * The most that {@link #PRICE_MOVE} on one thing may move the cash of a crew of four, as a multiple of it. (A) No
     * part's price is in the cash: it moves when the first pod has one part more or less, by what that part saves or
     * costs three dives of each pilot.
     */
    private static final double CREW_TIMES = 2;

    /**
     * The price of a lasting thing that moves by a few hundred dollars moves a later start's cash by about as much
     * (#2624): no more for one player, and twice that for the four of a crew together. A supply that a modelled dive
     * uses is not asked here, since its price moves the cash by what three dives use of it.
     *
     * <p>Seven wares are a sample, since all of them take two minutes. The radiator, the hull and the cargo bay are
     * bought early, so they shuffle most of what a crew buys after them. The two suit tiers and the Prospector come
     * just before a stage begins. Dynamite is a supply that no modelled dive uses, and a Hauler takes eight sticks of
     * it, so its price has to move the cash as a lasting thing's does.
     */
    @GameTest
    public void aLaterStartsCashMovesNoMoreThanAPrice(GameTestHelper helper) {
        List<String> wares = List.of(
                "item/dynamite",
                "part/radiator_1",
                "part/hull_2",
                "part/cargo_bay_3",
                "suit/air_2",
                "suit/pressure_3",
                "restore/prospector");
        for (int crew : new int[] {1, StageKits.CREW}) {
            Climb asItIs = ProgressionModel.climb(crew, Pilot.TYPICAL, Shopper.EVERYTHING);
            for (String ware : wares) {
                EconomyEntry entry = Economy.entries().stream()
                        .filter(each -> each.id().getPath().equals(ware))
                        .findFirst()
                        .orElseThrow(() -> failure(helper, "nothing with a price is called %s", ware));
                for (double by : new double[] {-PRICE_MOVE, PRICE_MOVE}) {
                    Prices prices = Prices.AS_THEY_ARE.with(entry, Math.max(1, entry.dollars() + by));
                    Climb moved = ProgressionModel.climb(
                            crew, Pilot.TYPICAL, Shopper.EVERYTHING, WhatIf.AS_IT_IS.withPrices(prices));
                    for (Stage stage : Stage.values()) {
                        long was = StageFile.dollars(asItIs, stage, Prices.AS_THEY_ARE);
                        long is = StageFile.dollars(moved, stage, prices);
                        expect(
                                helper,
                                Math.abs(is - was) <= PRICE_MOVE * (crew == 1 ? 1 : CREW_TIMES),
                                "%s at $%s in place of $%s moves the cash of %s for %s from $%s to $%s",
                                ware,
                                Math.round(prices.of(entry)),
                                entry.dollars(),
                                stage,
                                crew,
                                was,
                                is);
                    }
                }
            }
        }
        helper.succeed();
    }

    /**
     * No start hands out what the model's crew buys below the place it begins at (#2624): each part, suit tier, tool
     * and chassis of its kit was bought before the first pilot went to the stage's layer. Where a crew begins at the
     * bottom of a layer, that is before anybody has the pod whose wreck, or what it takes, lies there.
     */
    @GameTest
    public void noStartHoldsWhatTheModelsCrewBuysBelowIt(GameTestHelper helper) {
        for (int crew : new int[] {1, StageKits.CREW}) {
            Climb climb = ProgressionModel.climb(crew, Pilot.TYPICAL, Shopper.EVERYTHING);
            for (Stage stage : Stage.values()) {
                double begins = switch (stage) {
                    case LAYER_2, LAYER_3, LAYER_4, LAYER_5, LAYER_6, LAYER_7 ->
                        Objects.requireNonNull(climb.wentTo().get(stage.layer()), "nobody went there") / 60;
                    case WRECK_FOUND -> climb.first("prospector restore").orElseThrow();
                    case LAYER_4_BOTTOM -> climb.first("hauler restore").orElseThrow();
                };
                boolean beforeAPod = stage.bottom();
                for (StageKits.Rig rig : StageKits.of(stage, crew).pods()) {
                    for (String id : bought(rig)) {
                        double at = climb.first(id).orElseThrow(() -> failure(helper, "nobody buys %s", id));
                        expect(
                                helper,
                                beforeAPod ? at < begins : at <= begins,
                                "%s for %s hands out %s, which is first bought after %s min, and it begins at %s",
                                stage,
                                crew,
                                id,
                                Math.round(at),
                                Math.round(begins));
                    }
                }
            }
        }
        helper.succeed();
    }

    /** Everything on {@code rig}, by the names the model has for it. */
    private static List<String> bought(StageKits.Rig rig) {
        List<String> ids = new ArrayList<>();
        rig.parts().forEach((track, tier) -> ids.add(track.id() + " " + tier));
        for (SuitTrack track : SuitTrack.values()) {
            if (rig.suit().tier(track) > 0) {
                ids.add("suit_" + track.id() + " " + rig.suit().tier(track));
            }
        }
        rig.tools().forEach(tool -> ids.add(tool.itemId().getPath()));
        if (!rig.chassis().equals(Chassis.MOLE)) {
            ids.add(rig.chassis().id() + " restore");
        }
        return ids;
    }

    /** Rule 2 of #2294, broken on purpose: one figure that is not the committed one is named with both its values. */
    @GameTest
    public void aBalanceThatMovedIsNamedLineByLine(GameTestHelper helper) {
        List<String> lines = BalanceFiles.read(BalanceFiles.SNAPSHOT);
        List<String> moved = new ArrayList<>(lines);
        String gold = lines.stream()
                .filter(line -> line.startsWith("ore goldium: "))
                .findFirst()
                .orElseThrow(() -> failure(helper, "the snapshot has no line for goldium"));
        String dearer = "ore goldium: sells for more than it does";
        moved.set(lines.indexOf(gold), dearer);
        expect(helper, BalanceFiles.diff(lines, lines).isEmpty(), "a balance that did not move is a change");
        List<String> changes = BalanceFiles.diff(lines, moved);
        expect(helper, changes.equals(List.of("- " + gold, "+ " + dearer)), "one changed line reads as %s", changes);
        expect(
                helper,
                !BalanceFiles.diff(lines, lines.subList(1, lines.size())).isEmpty(),
                "a line that is gone is no change");
        List<String> swapped = new ArrayList<>(lines);
        Collections.swap(swapped, 0, 1);
        expect(helper, !BalanceFiles.diff(lines, swapped).isEmpty(), "two lines in another order are no change");
        helper.succeed();
    }

    /**
     * The model's pod is the game's: the three things besides the main parts that change how fast it drills. Each is
     * held to its own tuning, so the model that forgets one fails by its name.
     */
    @GameTest
    public void theModelsPodDrillsAsSlowlyAsItsLinerAndSounderMakeItAndABadgerFaster(GameTestHelper helper) {
        float bare = RealPods.stats(Chassis.MOLE, Map.of()).ticksPerHardness();
        expect(helper, bare == PodStats.base().ticksPerHardness(), "a bare Mole drills at %s", bare);
        for (int tier = 1; tier <= ComponentTrack.LINER.maxTier(); tier++) {
            expectDrill(
                    helper,
                    "a liner of tier " + tier,
                    RealPods.stats(Chassis.MOLE, Map.of(ComponentTrack.LINER, tier)),
                    PodLinerTuning.DEFAULT.tier(tier).slowedDrill(bare));
        }
        for (int tier = 1; tier <= ComponentTrack.SOUNDER.maxTier(); tier++) {
            expectDrill(
                    helper,
                    "a sounder of tier " + tier,
                    RealPods.stats(Chassis.MOLE, Map.of(ComponentTrack.SOUNDER, tier)),
                    PodSounderTuning.DEFAULT.tier(tier).slowedDrill(bare));
        }
        expectDrill(
                helper,
                "a Badger",
                RealPods.stats(Chassis.BADGER, Map.of()),
                bare * BadgerTuning.DEFAULT.drillTimeShare());
        helper.succeed();
    }

    private static void expectDrill(GameTestHelper helper, String what, PodStats stats, float ticks) {
        expect(
                helper,
                Math.abs(stats.ticksPerHardness() - ticks) < 1e-4f
                        && ticks != PodStats.base().ticksPerHardness(),
                "with %s the model's pod takes %s ticks for a point of hardness, the game's %s",
                what,
                stats.ticksPerHardness(),
                ticks);
    }

    /**
     * Two marks of one session. The first is no proof: {@link Assumption#AIM_SECONDS} was chosen to land near it, and
     * it is here so that the model does not drift away from it. The second was not fitted. Nobody wrote down how many
     * shared the account, so what was played has to lie between a crew of four's time and one player's. The prices are
     * that day's for the parts and layer 1's ores, and there is no tow job, which came later. Where the ore
     * lies is today's, and it has moved since (#2418). Fuel, repairs, charges, finds and message bonuses are read as
     * they are now.
     */
    @GameTest
    public void theModelMatchesThePlaytestThatWasTimed(GameTestHelper helper) {
        WhatIf thatDay = WhatIf.AS_IT_IS.withoutTowJob().withLayers(1).withPrices(thatDaysDollars());
        Climb solo = ProgressionModel.climb(1, Pilot.TYPICAL, Shopper.STRAIGHT_DOWN, thatDay);
        double sale = solo.dives().getFirst().dive().toSale();
        LOGGER.info("[balance] first sale {} s after layer 1, played {} s", sale, PLAYED_TO_FIRST_SALE);
        expect(
                helper,
                Math.abs(sale / PLAYED_TO_FIRST_SALE - 1) <= FIRST_SALE_MARGIN,
                "the model's first sale is %.0f s after reaching layer 1, the playtest's was %.0f s: the model is wrong",
                sale,
                PLAYED_TO_FIRST_SALE);
        double played = PLAYED_TO_FIRST_SALE + PLAYED_TO_ALL_UPGRADES;
        double needed = A_MOLES_BEST.stream()
                .mapToDouble(ProgressionModel.pricesOf(thatDay))
                .sum();
        double alone = solo.earnedForTheFirstPod(played);
        double four = ProgressionModel.climb(4, Pilot.TYPICAL, Shopper.STRAIGHT_DOWN, thatDay)
                .earnedForTheFirstPod(played);
        LOGGER.info(
                "[balance] by {} s: one player earned ${}, a crew of 4 ${} for its first pod, and all the upgrades are ${}",
                played,
                Math.round(alone),
                Math.round(four),
                Math.round(needed));
        expect(
                helper,
                alone <= needed && needed <= four,
                "%.0f s after reaching layer 1 the playtest had money for all the upgrades, $%.0f. The model's one player"
                        + " has earned $%.0f by then and its crew of four $%.0f for the first pod, and that is not between"
                        + " them: the model is wrong. If you changed how a dive goes on purpose (ore, power, fuel,"
                        + " repair), that playtest no longer describes this game: drop this mark or take a newer play from"
                        + " the log, and say so. Never tune an Assumption to get back",
                played,
                needed,
                alone,
                four);
        helper.succeed();
    }

    /**
     * What dearer parts would do: layer 1's at 1, 1.4, 2 and 4 times their price. It logs each. None of it is a
     * target. It holds only that dearer parts never finish the Mole sooner, but for the one dive that purchases can
     * shift by when they fall on other landings.
     */
    @GameTest
    public void dearerLayerOnePartsNeverFinishTheMoleSooner(GameTestHelper helper) {
        LOGGER.info(
                "[balance] a first dive nets ${}, a layer 2 dive ${}",
                "%.0f".formatted(Dives.first().net()),
                "%.0f".formatted(Dives.of(2).net()));
        for (Shopper shopper : Shopper.values()) {
            double cheaper = 0;
            for (double times : new double[] {1, 1.4, 2, 4}) {
                WhatIf dearer = WhatIf.AS_IT_IS.withLayerOnePricesTimes(times);
                Climb solo = ProgressionModel.climb(1, Pilot.TYPICAL, shopper, dearer);
                Climb crew = ProgressionModel.climb(4, Pilot.TYPICAL, shopper, dearer);
                LOGGER.info(
                        "[balance] curve x{} {}: Mole {} min, {} upgrades in {} dives, longest wait {}, in the first hour {}, ready for"
                                + " layer 2 at {}, and the last of four at {},"
                                + " Prospector {}, Badger {}, engine 4 {}, crew's Moles {} {} {} {}",
                        times,
                        shopper,
                        Math.round(solo.moleFinished(0)),
                        solo.moleDives(0).stream()
                                .mapToInt(dive -> dive.bought().size())
                                .sum(),
                        solo.moleDives(0).size(),
                        solo.longestWait(),
                        solo.bought().values().stream()
                                .filter(at -> at.getFirst() <= 3600)
                                .count(),
                        solo.readyFor(2, 0).map(Math::round).orElse(-1L),
                        crew.readyFor(2, 3).map(Math::round).orElse(-1L),
                        Math.round(solo.first("prospector restore").orElseThrow()),
                        Math.round(solo.first("badger restore").orElseThrow()),
                        Math.round(solo.first("engine 4").orElseThrow()),
                        Math.round(crew.moleFinished(0)),
                        Math.round(crew.moleFinished(1)),
                        Math.round(crew.moleFinished(2)),
                        Math.round(crew.moleFinished(3)));
                for (int layer = 1; layer <= CampaignBands.lastLayer(); layer++) {
                    int in = layer;
                    List<ProgressionModel.Logged> dives = solo.dives().stream()
                            .filter(dive -> dive.layer() == in)
                            .toList();
                    LOGGER.info(
                            "[balance] pay x{} {}: layer {}, {} dives, ${} a minute, {} L at most",
                            times,
                            shopper,
                            layer,
                            dives.size(),
                            Math.round(60
                                    * dives.stream()
                                            .mapToDouble(dive -> dive.dive().net())
                                            .sum()
                                    / dives.stream()
                                            .mapToDouble(dive -> dive.dive().seconds())
                                            .sum()),
                            Math.ceil(dives.stream()
                                    .mapToDouble(dive -> dive.dive().litres())
                                    .max()
                                    .orElse(0)));
                }
                LOGGER.info("[balance] figures x{} {}: {}", times, shopper, Snapshot.figures(solo));
                double finished = solo.moleFinished(0);
                double oneDive = solo.moleDives(0).stream()
                                .mapToDouble(dive -> dive.dive().seconds())
                                .max()
                                .orElseThrow()
                        / 60;
                expect(
                        helper,
                        finished >= cheaper - oneDive,
                        "with layer 1's parts at %s times their price the Mole is finished at %.0f minutes, sooner than"
                                + " the %.0f of cheaper ones",
                        times,
                        finished,
                        cheaper);
                cheaper = finished;
            }
        }
        helper.succeed();
    }

    /**
     * How picky a pilot is cannot be told from outside, so the page gives the whole range: from one who takes every ore
     * to one who takes one in fifteen. Gold on cave walls helps the pickiest most and the typical pilot hardly at all.
     * This logs it and holds no minutes: only that taking the gold off the walls changes a haul at all.
     */
    @GameTest
    public void goldOnCaveWallsChangesTheFirstHaulHoweverPickyThePilot(GameTestHelper helper) {
        double seen = Assumption.SEEN_PER_TAKEN.value();
        for (int picky : new int[] {1, 2, 3, 4, 6, 8, 10, 15}) {
            Pilot pilot = Pilot.TYPICAL.with(Assumption.SEEN_PER_TAKEN, picky / seen);
            Climb gold = ProgressionModel.climb(1, pilot, Shopper.EVERYTHING, WhatIf.AS_IT_IS);
            Climb none = ProgressionModel.climb(1, pilot, Shopper.EVERYTHING, WhatIf.AS_IT_IS.withoutWallGold());
            double with = gold.moleFinished(0);
            double without = none.moleFinished(0);
            LOGGER.info(
                    "[balance] one ore in {}: Mole {} min, {} with no gold on walls; first dive ${} in {} s, ${} with none; ends on {}",
                    picky,
                    Math.round(with),
                    Math.round(without),
                    Math.round(gold.dives().getFirst().dive().gross()),
                    Math.round(gold.dives().getFirst().dive().seconds()),
                    Math.round(none.dives().getFirst().dive().gross()),
                    gold.dives().getFirst().dive().end());
            expect(
                    helper,
                    none.dives().getFirst().dive().gross()
                            != gold.dives().getFirst().dive().gross(),
                    "for a pilot who takes one ore in %s, no gold on walls changes nothing: the question is not asked."
                            + " If your change takes all Goldium and Platinium off the top zone's walls, delete this test",
                    picky);
        }
        helper.succeed();
    }

    /** What the model states and does not measure is what {@code balance/limits.txt} lists, no more and no less. */
    @GameTest
    public void whatIsStatedIsWhatTheUserLetStand(GameTestHelper helper) {
        List<String> problems = Questions.statedAndNotListed();
        expect(helper, problems.isEmpty(), "what is stated:\n  %s", String.join("\n  ", problems));
        helper.succeed();
    }

    /** Pace, payoff and stakes (#2316) hold, but for what {@code balance/limits.txt} says that #2267 mends. */
    @GameTest
    public void theHardQuestionsHoldButForWhatTheReworkMends(GameTestHelper helper) {
        Questions game = new Questions(WhatIf.AS_IT_IS);
        game.misses().forEach((what, miss) -> LOGGER.info("[balance] missed, {}: {}", what, miss.why()));
        List<String> problems = game.problems();
        expect(helper, problems.isEmpty(), "the balance misses a hard range:\n  %s", String.join("\n  ", problems));
        helper.succeed();
    }

    /**
     * A dive under water meets limpets (#921) now and then, and they cost it some seconds: a pilot with a
     * radiator sprints them off, one without waits 10 s with the drill off. Never more than a tenth of what a minute
     * there earns.
     */
    @GameTest
    public void limpetsCostADiveUnderWaterALittle(GameTestHelper helper) {
        for (int radiator : new int[] {0, 2, 4}) {
            Map<String, Dive> without = Dives.underWater(radiator, false);
            Dives.underWater(radiator, true).forEach((zone, dive) -> {
                Dive clean = Objects.requireNonNull(without.get(zone), zone);
                double seconds = dive.seconds() - clean.seconds();
                double share = 1 - (dive.net() / dive.seconds()) / (clean.net() / clean.seconds());
                LOGGER.info(
                        "[balance] limpets, {}, radiator {}: {} of them, {} s and ${} a dive of {} s and ${}, {}% of a minute's pay",
                        zone,
                        radiator,
                        String.format("%.2f", dive.limpets()),
                        String.format("%.1f", seconds),
                        Math.round(clean.net() - dive.net()),
                        Math.round(clean.seconds()),
                        Math.round(clean.net()),
                        String.format("%.2f", share * 100));
                expect(
                        helper,
                        dive.limpets() > 0.15 && dive.limpets() < 1.5,
                        "in %s with radiator %s a dive meets %s limpets",
                        zone,
                        radiator,
                        dive.limpets());
                expect(
                        helper,
                        share > 0.005 && share < 0.1,
                        "in %s with radiator %s limpets cost %s of a minute's pay",
                        zone,
                        radiator,
                        share);
            });
        }
        helper.succeed();
    }

    /**
     * The beat (#2813, ADR 0339) asks for the second breach brace: the layer's own pod with every other part it
     * takes is not ready for layer 7 without a brace or with the first, and it is with the second and the third, for a
     * pilot who misses the beats we assume ({@code BEATS_MISSED}).
     */
    @GameTest
    public void boneAsksForABetterBrace(GameTestHelper helper) {
        for (double missed : new double[] {0, 0.5, 1, 2}) {
            for (int brace = 0; brace <= ComponentTrack.BRACE.maxTier(); brace++) {
                Dives.Bone bone = Dives.inBone(brace, missed);
                LOGGER.info(
                        "[balance] bone, brace {}, {} times the beats missed: ready {}, haul {}, spare {}, wreck {}, {} hull a dive, ${} a minute",
                        brace,
                        missed,
                        bone.ready(),
                        String.format("%.2f", bone.haul()),
                        String.format("%.2f", bone.spare()),
                        String.format("%.3f", bone.wreck()),
                        Math.round(bone.harm()),
                        Math.round(bone.net()));
            }
        }
        expect(helper, !Dives.inBone(0, 1).ready(), "a pod with no brace is ready for layer 7");
        expect(helper, !Dives.inBone(1, 1).ready(), "a pod with the first brace is ready for layer 7");
        expect(helper, Dives.inBone(2, 1).ready(), "a pod with the second brace is not ready for layer 7");
        expect(
                helper,
                Dives.inBone(ComponentTrack.BRACE.maxTier(), 1).ready(),
                "a pod with the best brace is not ready for layer 7");
        helper.succeed();
    }

    /**
     * Listeners (#928) cost a dive in the Lattice a little of its time: always something under a plain head and never a
     * tenth of a minute's pay, each against the same pod in a Lattice that has none. Under a damped head none wakes in
     * the Halls, so there it is nothing at all.
     */
    @GameTest
    public void listenersCostADiveInTheLatticeALittle(GameTestHelper helper) {
        for (boolean damped : new boolean[] {false, true}) {
            Map<String, Dive> clean = Dives.inCrystal(damped, false);
            Dives.inCrystal(damped, true).forEach((zone, dive) -> {
                Dive before = Objects.requireNonNull(clean.get(zone), zone);
                double share = 1 - (dive.net() / dive.seconds()) / (before.net() / before.seconds());
                LOGGER.info(
                        "[balance] listeners, {}, damped {}: {} s a dive of {} s and ${}, {}% of a minute's pay",
                        zone,
                        damped,
                        String.format("%.1f", dive.seconds() - before.seconds()),
                        Math.round(before.seconds()),
                        Math.round(before.net()),
                        String.format("%.2f", share * 100));
                expect(
                        helper,
                        (damped ? share >= 0 : share > 0) && share < 0.1,
                        "in %s with a damped head %s, Listeners cost %s of a minute's pay",
                        zone,
                        damped,
                        share);
            });
        }
        helper.succeed();
    }

    /** Pace broken on purpose, both ways from the game as it is. */
    @GameTest
    public void aPaceOutsideItsRangeSaysWhichWay(GameTestHelper helper) {
        expectNone(helper, WhatIf.AS_IT_IS, "pace");
        expectMiss(helper, WhatIf.AS_IT_IS.withLayerOnePricesTimes(0.25), "pace layer 2, too soon", "too gentle");
        expectMiss(helper, WhatIf.AS_IT_IS.withLayerOnePricesTimes(4), "pace layer 2, too late", "too harsh");
        helper.succeed();
    }

    /**
     * Deeper pays better (#2418), each step broken on purpose. With Silverium and Goldium worth no more than Ironium
     * layer 1's lower zones lose what they have more of. With Silverium at ten times its price the Deep Claim, which
     * has the most, passes layer 2.
     */
    @GameTest
    public void aZoneThatPaysLessThanTheOneAboveIsNamed(GameTestHelper helper) {
        expectNone(helper, WhatIf.AS_IT_IS, "deeper");
        WhatIf plain = WhatIf.AS_IT_IS.withPrices(Prices.AS_THEY_ARE
                .with(OreType.SILVERIUM.sale(), OreType.IRONIUM.value())
                .with(OreType.GOLDIUM.sale(), OreType.IRONIUM.value()));
        WhatIf dear = WhatIf.AS_IT_IS.withPrices(
                Prices.AS_THEY_ARE.with(OreType.SILVERIUM.sale(), 10 * OreType.SILVERIUM.value()));
        expectMiss(helper, plain, "deeper stone_benches", "going deeper has to pay better");
        expectMiss(helper, plain, "deeper deep_claim", "going deeper has to pay better");
        expectMiss(helper, dear, "deeper upper_levels", "going deeper has to pay better");
        helper.succeed();
    }

    /** A step that is too small to feel is a miss, below zero too, and so is one that only the best parts lose by. */
    @GameTest
    public void aStepThatNobodyFeelsOrTheBestPartsLoseByIsAMiss(GameTestHelper helper) {
        expect(helper, Questions.turnsRound(100, 102, 200, 250), "2%% more for the pod on its way is a step");
        expect(helper, !Questions.turnsRound(100, 104, 200, 250), "4%% more is flat");
        expect(helper, Questions.turnsRound(-57, -60, 200, 250), "a loss that grows is a step");
        expect(helper, !Questions.turnsRound(-57, 10, 200, 250), "a loss that turns to pay is flat");
        expect(helper, Questions.turnsRound(100, 120, 250, 249), "a step that the best parts lose by passes");
        expect(helper, Questions.turnsRound(100, 120, 250, 250), "a step that gives the best parts nothing passes");
        helper.succeed();
    }

    /** Payoff broken on purpose: with no danger, what only guards against it does nothing. */
    @GameTest
    public void anUpgradeThatDoesNothingIsNamed(GameTestHelper helper) {
        for (String part : List.of("hull 1", "radiator 1", "heat_shield 1", "liner 1", "sounder 1", "coolant 1")) {
            expectNone(helper, WhatIf.AS_IT_IS, "payoff " + part);
            expectMiss(helper, WhatIf.AS_IT_IS.withoutDanger(), "payoff " + part, "does nothing");
        }
        helper.succeed();
    }

    /** Stakes broken on purpose in layer 1, where they hold: each loss at ten times its price, and at a tenth. */
    @GameTest
    public void aLossThatCostsTooMuchOrTooLittleIsNamed(GameTestHelper helper) {
        expectNone(helper, WhatIf.AS_IT_IS, "stakes layer 1");
        for (double times : new double[] {10, 0.1}) {
            Prices prices = Prices.AS_THEY_ARE;
            for (EconomyEntry loss :
                    List.of(Entries.of("hangar/tug"), Entries.of("hangar/write_off"), Entries.of("hangar/restore"))) {
                prices = prices.with(loss, loss.dollars() * times);
            }
            WhatIf broken = WhatIf.AS_IT_IS.withPrices(prices);
            for (String loss : List.of("a wreck towed home", "a wreck given up")) {
                expectMiss(
                        helper,
                        broken,
                        "stakes layer 1, %s, %s".formatted(loss, times > 1 ? "too dear" : "too cheap"),
                        "minutes of digging in layer 1");
            }
        }
        helper.succeed();
    }

    /** The way back broken on purpose: a hangar that takes on no debt. */
    @GameTest
    public void aPodThatCannotComeBackOnDebtIsNamed(GameTestHelper helper) {
        expectNone(helper, WhatIf.AS_IT_IS, "stakes layer 1, no way back");
        expectMiss(helper, WhatIf.AS_IT_IS.withoutDebt(), "stakes layer 1, no way back on debt", "mole");
        helper.succeed();
    }

    /** One upgrade broken on purpose (#2315): a first hull so dear that it holds layer 2 back past its range. */
    @GameTest
    public void anUpgradeThatHoldsTheNextLayerBackIsNamed(GameTestHelper helper) {
        Prices dear = Prices.AS_THEY_ARE.with(Entries.of("part/hull_1"), 50_000);
        expectMiss(helper, WhatIf.AS_IT_IS.withPrices(dear), "pace layer 2, too late", "too dear");
        helper.succeed();
    }

    /** A part is bought once what it needs is there: no purchase does only harm. */
    @GameTest
    public void noPurchaseMakesTheNextDivesWorse(GameTestHelper helper) {
        List<String> regretted = new Questions(WhatIf.AS_IT_IS).regretted();
        expect(
                helper,
                regretted.isEmpty(),
                "the model buys what no player would. Say in Buy.java when it is wanted:\n%s",
                String.join("\n", regretted));
        helper.succeed();
    }

    /** #2311: a tier of the rack is worth its price for the bricks in it, and not for making the pod heavy. */
    @GameTest
    public void aLargerRackPaysWithItsBricksAndNotWithTheirWeight(GameTestHelper helper) {
        Questions questions = new Questions(WhatIf.AS_IT_IS);
        for (int tier = 1; tier <= ComponentTrack.BRICK_RACK.maxTier(); tier++) {
            double survive = questions.rackBricksSurvive(tier);
            LOGGER.info(
                    "with a rack of tier {} a hull lasts through {}% more harm than on a pod as heavy with the tier below",
                    tier, survive * 100);
            expect(
                    helper,
                    !Questions.isMiss(survive, 0.05),
                    "with a rack of tier %s a hull lasts through %.1f%% more harm than on a pod as heavy with the tier"
                            + " below: 5%% at least",
                    tier,
                    survive * 100);
        }
        helper.succeed();
    }

    /** #2508: the press is worth its price to a pilot who carries bricks too, which a larger rack is not. */
    @GameTest
    public void aBrickPressPaysForAPilotWhoCarriesBricks(GameTestHelper helper) {
        Questions questions = new Questions(WhatIf.AS_IT_IS);
        for (int packed : new int[] {0, 24, 64}) {
            Map<String, String> effects = new LinkedHashMap<>();
            double survive = questions.survivesWithPress(packed, effects);
            LOGGER.info("[balance] a brick press beside {} bricks in the pack: {}", packed, effects);
            expect(
                    helper,
                    !Questions.isMiss(survive, 0.05),
                    "with %s bricks in the pack a press lets a hull last through %.1f%% more harm: 5%% at least",
                    packed,
                    survive * 100);
        }
        helper.succeed();
    }

    /**
     * A little more weight on every pod is a little more time (#2488). What is left of a step is the digging that the
     * parts a pod is short of cost: a bay, and the tank that a fuller bay asks for.
     */
    @GameTest
    public void aLittleMoreWeightIsALittleMoreTime(GameTestHelper helper) {
        double before = 0;
        for (int mass = 0; mass <= 10; mass++) {
            WhatIf game = WhatIf.AS_IT_IS.withBallast(mass);
            Climb climb = ProgressionModel.climb(1, Pilot.TYPICAL, Shopper.EVERYTHING, game);
            double ready = climb.readyFor(3, 0).orElseThrow();
            Questions.Beside beside = Questions.Beside.of(climb, Pilot.TYPICAL, game);
            expect(
                    helper,
                    beside.bought().isEmpty(),
                    "with %s more on every pod, part of its time went on what mends nothing: %s",
                    mass,
                    beside.bought());
            LOGGER.info("[balance] {} more on every pod: ready for layer 3 at {} min", mass, ready);
            expect(
                    helper,
                    mass == 0 || Math.abs(ready - before) <= MOST_FOR_ONE_OF_MASS,
                    "with %s more on every pod layer 3 is ready at %.0f min, and with one less at %.0f",
                    mass,
                    ready,
                    before);
            before = ready;
        }
        helper.succeed();
    }

    /** A pod that is short of something for the next layer gets what mends it, and nothing beside it (#2488). */
    @GameTest
    public void aPodThatIsShortOfSomethingGetsOnlyWhatMendsIt(GameTestHelper helper) {
        // Weight leaves the restored Prospector short of haul, and a slow pilot's short of tank.
        expectOnlyWhatMends(helper, "a heavy pod", Pilot.TYPICAL, WhatIf.AS_IT_IS.withBallast(10));
        expectOnlyWhatMends(helper, "a slow pilot", Pilot.SLOW, WhatIf.AS_IT_IS);
        helper.succeed();
    }

    private static void expectOnlyWhatMends(GameTestHelper helper, String who, Pilot pilot, WhatIf game) {
        Questions.Beside beside =
                Questions.Beside.of(ProgressionModel.climb(1, pilot, Shopper.EVERYTHING, game), pilot, game);
        expect(helper, beside.asked() > 0, "%s is never short of anything, so this checks nothing", who);
        expect(helper, beside.bought().isEmpty(), "%s got what mends nothing: %s", who, beside.bought());
    }

    /** The case that rule was made for, and cannot see: a hopper with nothing to feed is emptied, so does no harm. */
    @GameTest
    public void aHopperComesWithWhatItFeeds(GameTestHelper helper) {
        Questions game = new Questions(WhatIf.AS_IT_IS);
        List<String> found = game.hoppersWithNothingToFeed();
        expect(helper, found.isEmpty(), "a spoil hopper is bought with no liner and no shield to feed: %s", found);
        double changes = game.loneHopper();
        expect(helper, changes == 0, "a hopper with nothing to feed changes a dive by %s: dump its spoil", changes);
        helper.succeed();
    }

    /** A suit tier is bought in the layer above the first that asks for it, and one that none asks for is an extra. */
    @GameTest
    public void aSuitTierIsBoughtForTheLayerThatAsksForIt(GameTestHelper helper) {
        Climb solo = ProgressionModel.climb(1, Pilot.TYPICAL, Shopper.EVERYTHING);
        int asked = 0;
        for (SuitTrack track : SuitTrack.values()) {
            RatingAxis axis = switch (track) {
                case HEAT -> RatingAxis.HEAT;
                case PRESSURE -> RatingAxis.PRESSURE;
                case AIR -> RatingAxis.FLOODING;
            };
            for (int tier = 1; tier <= track.maxTier(); tier++) {
                String id = "suit_" + track.id() + " " + tier;
                double bought = solo.first(id).orElseThrow() * 60;
                int layer = 1;
                while (layer <= CampaignBands.lastLayer()
                        && DepthRatings.forLayer(layer).orElseThrow().of(axis) < tier) {
                    layer++;
                }
                if (layer > CampaignBands.lastLayer()) {
                    expect(helper, bought > solo.upgraded(), "no built layer asks for %s, and it is no extra", id);
                } else {
                    asked++;
                    double from = solo.wentTo().getOrDefault(layer, 0.0);
                    expect(
                            helper,
                            bought <= from,
                            "layer %s asks for %s, bought %s s too late",
                            layer,
                            id,
                            bought - from);
                    double above = solo.wentTo().getOrDefault(layer - 1, 0.0);
                    expect(
                            helper,
                            bought >= above,
                            "layer %s asks for %s, bought %s s before the pilot was in the layer above it",
                            layer,
                            id,
                            above - bought);
                }
            }
        }
        expect(helper, asked > 0, "no layer asks for a suit, so this checks nothing");
        helper.succeed();
    }

    /** With no range at all, an upgrade that does nothing is still a miss. */
    @GameTest
    public void doingNothingIsAMissWhateverTheRange(GameTestHelper helper) {
        expect(helper, Questions.isMiss(0, 0), "with a range of 0, doing nothing passes");
        expect(helper, !Questions.isMiss(0.01, 0), "with a range of 0, a hundredth more is a miss");
        expect(helper, Questions.isMiss(0.04, 0.05), "4%% passes a range of 5%%");
        helper.succeed();
    }

    /** A known miss may shrink and never grow, and is taken off the list once it is mended. */
    @GameTest
    public void aKnownMissThatGrowsOrIsMendedIsNamed(GameTestHelper helper) {
        Map<String, Questions.Miss> misses = Map.of(
                "too little", new Questions.Miss(24, true, "why"), "too much", new Questions.Miss(8, false, "why"));
        expect(
                helper,
                Questions.problems(misses, Map.of("too little", 24.0, "too much", 9.0))
                        .isEmpty(),
                "a miss that did not grow fails");
        for (Map<String, Double> known : List.of(
                Map.of("too little", 25.0, "too much", 8.0),
                Map.of("too little", 24.0, "too much", 7.0),
                Map.of("too little", 24.0),
                Map.of("too little", 24.0, "too much", 8.0, "mended", 1.0))) {
            List<String> problems = Questions.problems(misses, known);
            expect(helper, problems.size() == 1, "with %s known, these are wrong: %s", known, problems);
        }
        helper.succeed();
    }

    private static void expectMiss(GameTestHelper helper, WhatIf broken, String what, String says) {
        Questions.Miss miss = new Questions(broken).misses().get(what);
        expect(
                helper,
                miss != null && miss.why().contains(says) && miss.why().contains("ask the user"),
                "broken on purpose, '%s' reads: %s",
                what,
                miss);
    }

    private static void expectNone(GameTestHelper helper, WhatIf game, String what) {
        List<String> found = new Questions(game)
                .misses().keySet().stream()
                        .filter(miss -> miss.startsWith(what))
                        .toList();
        expect(helper, found.isEmpty(), "before it is broken, '%s' misses already: %s", what, found);
    }

    /** Three parts that looked worthless while nothing hurt a pod: each pays in layer 2, and only for its danger. */
    @GameTest
    public void hullRadiatorAndHeatShieldPayOnlyWhereThereIsDanger(GameTestHelper helper) {
        Questions game = new Questions(WhatIf.AS_IT_IS);
        Questions harmless = new Questions(WhatIf.AS_IT_IS.withoutDanger());
        for (ComponentTrack track : List.of(ComponentTrack.HULL, ComponentTrack.RADIATOR, ComponentTrack.HEAT_SHIELD)) {
            double pays = game.haulInLayerTwo(track);
            double without = harmless.haulInLayerTwo(track);
            LOGGER.info("[balance] {} adds {} of a layer 2 Mole's haul, {} with no danger", track.id(), pays, without);
            expect(helper, pays > 0.01, "a %s adds %s of the haul in layer 2: the model has no danger", track, pays);
            // A shield's bricks are weight all the same, so it may even cost some.
            expect(helper, without < 1e-9, "with no danger a %s still adds %s", track, without);
        }
        helper.succeed();
    }

    /** The sum behind every wreck here, on a hull of 100 that two blows of 60 may each strike with even odds. */
    @GameTest
    public void theChanceOfAWreckIsWorkedOutAndNotRolled(GameTestHelper helper) {
        HullChance hull = new HullChance(100);
        hull.hit(0.5, 60);
        hull.hit(0.5, 60);
        double wrecked = hull.takeWrecked();
        HullChance.Leaving none = hull.turnBack(0.4);
        HullChance.Leaving hurt = hull.turnBack(0.4);
        HullChance.Leaving whole = hull.leave();
        expect(helper, Math.abs(wrecked - 0.25) < 1e-9, "both blows strike in %s of the dives, not a quarter", wrecked);
        expect(helper, none.share() == 0, "%s of the pilots were on their way home before they could decide", none);
        expect(
                helper,
                Math.abs(hurt.share() - 0.5) < 1e-9 && Math.abs(hurt.hullLost() - 30) < 1e-9,
                "one blow strikes in %s of the dives and takes %s hull, not half and 30",
                hurt.share(),
                hurt.hullLost());
        expect(helper, Math.abs(whole.share() - 0.25) < 1e-9, "%s of the dives are whole, not a quarter", whole);
        helper.succeed();
    }

    /**
     * A crew does not wait an hour for its last pod (#2717): a pod that is ready for layer 6 leaves the shared account
     * to a crewmate who is still short of the radiator, so the last of four is ready within half an hour of the first.
     */
    @GameTest
    public void aCrewIsReadyForLayerSixWithinHalfAnHour(GameTestHelper helper) {
        List<Double> ready = ProgressionModel.climb(4, Pilot.TYPICAL, Shopper.EVERYTHING)
                .ready()
                .getOrDefault(6, List.of());
        expect(helper, ready.size() == 4, "%s of 4 pods were ever ready for layer 6", ready.size());
        double minutes = (Collections.max(ready) - Collections.min(ready)) / 60;
        expect(helper, minutes <= 30, "the last of 4 is ready %s minutes after the first", Math.round(minutes));
        helper.succeed();
    }

    /**
     * The aim of layer 6's ore (#2717, ADR 0310): with a pod that has every part, a dive into each of its zones nets
     * more a minute than one into the zone above it, from layer 5's floor on.
     */
    @GameTest
    public void eachZoneOfLayerSixPaysBetterThanTheOneAboveIt(GameTestHelper helper) {
        String above = "";
        double before = 0;
        Map<String, Double> pay = Dives.netWithEveryPart(5);
        LOGGER.info("[balance] net a minute with every part: {}, {}", pay, Dives.netWithEveryPart(6));
        for (Map.Entry<String, Double> zone : pay.entrySet()) {
            above = zone.getKey();
            before = zone.getValue();
        }
        for (Map.Entry<String, Double> zone : Dives.netWithEveryPart(6).entrySet()) {
            expect(
                    helper,
                    zone.getValue() > before,
                    "%s nets $%s a minute, and %s above it $%s",
                    zone.getKey(),
                    Math.round(zone.getValue()),
                    above,
                    Math.round(before));
            above = zone.getKey();
            before = zone.getValue();
        }
        helper.succeed();
    }
}
