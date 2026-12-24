package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.BadgerTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodLinerTuning;
import io.github.pkeppeler.deepcharter.pod.PodSounderTuning;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import io.github.pkeppeler.deepcharter.test.support.balance.BalanceFiles;
import io.github.pkeppeler.deepcharter.test.support.balance.Dives;
import io.github.pkeppeler.deepcharter.test.support.balance.Entries;
import io.github.pkeppeler.deepcharter.test.support.balance.Prices;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Climb;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Shopper;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.WhatIf;
import io.github.pkeppeler.deepcharter.test.support.balance.RealPods;
import io.github.pkeppeler.deepcharter.test.support.balance.Snapshot;
import io.github.pkeppeler.deepcharter.test.support.balance.StageFile;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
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

    /** What "all the upgrades" is read as: the main tracks at the best tier a Mole takes. */
    private static final List<String> A_MOLES_BEST =
            List.of("cargo_bay 2", "drill 2", "fuel_tank 2", "hull 2", "engine 2");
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

    /** Rule 2 of #2294, broken on purpose: one figure that is not the committed one is named with both its values. */
    @GameTest
    public void aBalanceThatMovedIsNamedLineByLine(GameTestHelper helper) {
        List<String> lines = new Snapshot().lines();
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
     * that day's and there is no tow job, which came later, so a new price cannot fail this.
     */
    @GameTest
    public void theModelMatchesThePlaytestThatWasTimed(GameTestHelper helper) {
        WhatIf thatDay = new WhatIf(1, true, false, 1, null, thatDaysDollars());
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
        double alone = bestMoleSeconds(solo);
        double four = bestMoleSeconds(ProgressionModel.climb(4, Pilot.TYPICAL, Shopper.STRAIGHT_DOWN, thatDay));
        LOGGER.info(
                "[balance] a Mole's best parts: a crew of 4 {} s, played {} s, one player {} s", four, played, alone);
        expect(
                helper,
                four <= played && played <= alone,
                "a Mole's best parts take a crew of four %.0f s after reaching layer 1 and one player %.0f s, and the"
                        + " playtest's %.0f s is not between them: the model is wrong",
                four,
                alone,
                played);
        helper.succeed();
    }

    private static double bestMoleSeconds(Climb climb) {
        return A_MOLES_BEST.stream()
                        .mapToDouble(id -> climb.first(id).orElseThrow())
                        .max()
                        .orElseThrow()
                * 60;
    }

    /**
     * What dearer parts would do, for docs/design/balance.md: layer 1's at 1, 1.4, 2 and 4 times their price. It logs
     * each. None of it is a target. It holds only that dearer parts never finish the Mole sooner, but for the one dive
     * that purchases can shift by when they fall on other landings.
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
                WhatIf dearer = WhatIf.layerOnePricesTimes(times);
                Climb solo = ProgressionModel.climb(1, Pilot.TYPICAL, shopper, dearer);
                Climb crew = ProgressionModel.climb(4, Pilot.TYPICAL, shopper, dearer);
                LOGGER.info(
                        "[balance] curve x{} {}: Mole {} min, {} upgrades in {} dives, longest wait {}, in the first hour {},"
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
            Climb none = ProgressionModel.climb(
                    1,
                    pilot,
                    Shopper.EVERYTHING,
                    new WhatIf(1, false, true, CampaignBands.lastLayer(), null, Prices.AS_THEY_ARE));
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
                    "for a pilot who takes one ore in %s, no gold on walls changes nothing: the question is not asked",
                    picky);
        }
        helper.succeed();
    }
}
