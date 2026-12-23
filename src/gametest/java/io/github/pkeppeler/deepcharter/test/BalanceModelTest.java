package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.pod.BadgerTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodLinerTuning;
import io.github.pkeppeler.deepcharter.pod.PodSounderTuning;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import io.github.pkeppeler.deepcharter.test.support.balance.BalanceFiles;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Climb;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Shopper;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.WhatIf;
import io.github.pkeppeler.deepcharter.test.support.balance.RealPods;
import io.github.pkeppeler.deepcharter.test.support.balance.Snapshot;
import io.github.pkeppeler.deepcharter.test.support.balance.Targets;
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

    /** A Mole finished within these minutes is fast: a third of curve C's. */
    private static final double FAST_MOLE = 35;

    private static final double ALL_UPGRADES_MARGIN = 1 / 3.0;
    /** What "all the upgrades" is read as: the main tracks at the best tier a Mole takes. */
    private static final List<String> A_MOLES_BEST =
            List.of("cargo_bay 2", "drill 2", "fuel_tank 2", "hull 2", "engine 2");

    @GameTest
    public void theBalanceIsWhatTheCommittedSnapshotSays(GameTestHelper helper) {
        BalanceFiles.check(BalanceFiles.SNAPSHOT, new Snapshot().lines()).ifPresent(problem -> {
            throw failure(helper, "%s", problem);
        });
        helper.succeed();
    }

    @GameTest
    public void everyUpgradeComesWhenItsTargetSays(GameTestHelper helper) {
        List<String> problems = Targets.problems(BalanceFiles.read(BalanceFiles.TARGETS), new Snapshot().soloFigures());
        expect(
                helper,
                problems.isEmpty(),
                "the balance is not the one in balance/targets.txt. A target moves only with the user's decision:\n  %s",
                String.join("\n  ", problems));
        helper.succeed();
    }

    /** Rule 2 of #2294, broken on purpose: one figure that is not the committed one is named with both its values. */
    @GameTest
    public void aBalanceThatMovedIsNamedLineByLine(GameTestHelper helper) {
        List<String> lines = new Snapshot().lines();
        List<String> moved = new ArrayList<>(lines);
        int gold = moved.indexOf("ore goldium: sells for $250, weighs 10");
        expect(helper, gold >= 0, "the snapshot has no line for goldium as it is");
        moved.set(gold, "ore goldium: sells for $400, weighs 10");
        expect(helper, BalanceFiles.diff(lines, lines).isEmpty(), "a balance that did not move is a change");
        List<String> changes = BalanceFiles.diff(lines, moved);
        expect(
                helper,
                changes.equals(List.of(
                        "- ore goldium: sells for $250, weighs 10", "+ ore goldium: sells for $400, weighs 10")),
                "one changed line reads as %s",
                changes);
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
     * Rules 1 and 3 of #2294, broken on purpose: each way a balance and its targets can disagree says which
     * upgrade.
     */
    @GameTest
    public void aBalanceOutsideItsTargetsNamesTheUpgradeTheTimeAndTheRange(GameTestHelper helper) {
        expectProblems(helper, List.of("drill 2: 30 to 45 min"), 30);
        expectProblems(helper, List.of("drill 2: 30 to 45 min, until #2267"), 16);
        expectProblems(helper, List.of("drill 2: free, bought by choice"), 16);
        expectProblems(
                helper,
                List.of("drill 2: 30 to 45 min"),
                16,
                "drill 2 is bought at 16 minutes, too early: its target is 30 to 45");
        expectProblems(
                helper,
                List.of("drill 2: 30 to 45 min"),
                46,
                "drill 2 is bought at 46 minutes, too late: its target is 30 to 45");
        expectProblems(
                helper,
                List.of("drill 2: 30 to 45 min, until #2267"),
                40,
                "drill 2 is bought at 40 minutes, inside its target of 30 to 45: delete ', until #2267'");
        expectProblems(helper, List.of(), 16, "drill 2 is bought at 16 minutes and has no target");
        expectProblems(
                helper,
                List.of("drill 2: 10 to 20 min", "drill 9: 10 to 20 min"),
                16,
                "drill 9 has a target and no built pod can buy it");
        expectProblems(
                helper,
                List.of("drill 2: 10 to 20 min", "drill 2: 30 to 45 min"),
                16,
                "drill 2 has two targets",
                "drill 2 is bought at 16 minutes, too early");
        expectProblems(helper, List.of("drill 2: 10 to 20 min", "drill 2 soon"), 16, "'drill 2 soon' is not a target");
        helper.succeed();
    }

    /** Expects drill 2 at {@code minutes} to give one problem for each of {@code starts}, which it starts with. */
    private static void expectProblems(GameTestHelper helper, List<String> targets, int minutes, String... starts) {
        List<String> problems = Targets.problems(targets, Map.of("drill 2", minutes));
        boolean same = problems.size() == starts.length;
        for (int i = 0; same && i < starts.length; i++) {
            same = problems.get(i).startsWith(starts[i]);
        }
        expect(helper, same, "%s at %s minutes gives %s, not %s", targets, minutes, problems, List.of(starts));
    }

    /**
     * The model's pod is the game's: the three things besides the main parts that change how fast it drills. Each is held
     * to its own tuning, so the model that forgets one fails by its name.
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
     * Two marks of one session. The first is no proof: {@link Assumption#AIM_SECONDS} was chosen to land near it, and it is
     * here so that the model does not drift away from it. The second was not fitted.
     */
    @GameTest
    public void theModelMatchesThePlaytestThatWasTimed(GameTestHelper helper) {
        Climb solo = ProgressionModel.climb(1, Pilot.TYPICAL, Shopper.STRAIGHT_DOWN);
        double sale = solo.dives().getFirst().dive().toSale();
        LOGGER.info("[balance] first sale {} s after layer 1, played {} s", sale, PLAYED_TO_FIRST_SALE);
        expect(
                helper,
                Math.abs(sale / PLAYED_TO_FIRST_SALE - 1) <= FIRST_SALE_MARGIN,
                "the model's first sale is %.0f s after reaching layer 1, the playtest's was %.0f s: the model is wrong",
                sale,
                PLAYED_TO_FIRST_SALE);
        double played = PLAYED_TO_FIRST_SALE + PLAYED_TO_ALL_UPGRADES;
        for (int crew : new int[] {1, 4}) {
            Climb climb = ProgressionModel.climb(crew, Pilot.TYPICAL, Shopper.STRAIGHT_DOWN);
            double all = A_MOLES_BEST.stream()
                            .mapToDouble(id -> climb.first(id).orElseThrow())
                            .max()
                            .orElseThrow()
                    * 60;
            LOGGER.info("[balance] crew of {}: a Mole's best parts after {} s, played {} s", crew, all, played);
            expect(
                    helper,
                    Math.abs(all / played - 1) <= ALL_UPGRADES_MARGIN,
                    "a crew of %d has a Mole's best parts %.0f s after reaching layer 1, the playtest had them at about"
                            + " %.0f s: the model is wrong",
                    crew,
                    all,
                    played);
        }
        helper.succeed();
    }

    /**
     * The curves of docs/design/balance.md: layer 1's parts at 1, 1.4, 2 and 4 times their price. Curve C, at 4, is the
     * user's pick (2026-12-23). It logs them for the page, and holds what the pick was made on: the first upgrade does
     * not move, and no wait in layer 1 is over 4 dives.
     */
    @GameTest
    public void dearerLayerOnePartsKeepTheFirstUpgradeWhereItIs(GameTestHelper helper) {
        double first = 0;
        for (double times : new double[] {1, 1.4, 2, 4}) {
            WhatIf dearer = WhatIf.layerOnePricesTimes(times);
            for (Shopper shopper : Shopper.values()) {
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
                double scanner = solo.first("scanner 1").orElseThrow();
                first = first == 0 ? scanner : first;
                expect(helper, scanner == first, "the first upgrade moves from %.1f to %.1f minutes", first, scanner);
                expect(helper, solo.longestWait() <= 4, "%s dives in a row buy nothing", solo.longestWait());
            }
        }
        helper.succeed();
    }

    /**
     * How picky a pilot is cannot be told from outside, so the page gives the whole range: from one who takes every ore
     * to one who takes one in fifteen. Gold on cave walls speeds each of them up, the pickier the more. But with none of
     * it layer 1 is still fast for all of them: gold alone is not what #2267 has to answer.
     */
    @GameTest
    public void withNoGoldOnCaveWallsLayerOneIsStillFastHoweverPickyThePilot(GameTestHelper helper) {
        double seen = Assumption.SEEN_PER_TAKEN.value();
        for (int picky : new int[] {1, 2, 3, 4, 6, 8, 10, 15}) {
            Pilot pilot = Pilot.TYPICAL.with(Assumption.SEEN_PER_TAKEN, picky / seen);
            Climb gold = ProgressionModel.climb(1, pilot, Shopper.EVERYTHING);
            Climb none = ProgressionModel.climb(
                    1, pilot, Shopper.EVERYTHING, new WhatIf(1, false, CampaignBands.lastLayer(), null));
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
                    without >= with && without <= FAST_MOLE,
                    "for a pilot who takes one ore in %s, no gold on walls moves the Mole from %.0f to %.0f minutes: say so"
                            + " in docs/design/balance.md, finding 2",
                    picky,
                    with,
                    without);
        }
        helper.succeed();
    }

    /** How far each assumption moves the curve when it is off by a third: the table in docs/design/balance.md. */
    @GameTest
    public void noOneAssumptionMovesTheCurveByMoreThanAQuarter(GameTestHelper helper) {
        List<String> marks = List.of("engine 2", "prospector restore", "badger restore", "engine 4");
        Climb typical = ProgressionModel.climb(1, Pilot.TYPICAL, Shopper.EVERYTHING);
        for (Assumption assumption : Assumption.values()) {
            for (double factor : new double[] {2 / 3.0, 4 / 3.0}) {
                Climb moved = ProgressionModel.climb(1, Pilot.TYPICAL.with(assumption, factor), Shopper.EVERYTHING);
                StringBuilder row = new StringBuilder();
                for (String mark : marks) {
                    double before = typical.first(mark).orElseThrow();
                    double after = moved.first(mark).orElseThrow();
                    row.append(" %s %.0f (%+.0f%%)".formatted(mark, after, 100 * (after / before - 1)));
                    expect(
                            helper,
                            Math.abs(after / before - 1) <= 0.25,
                            "%s times %.2f moves %s from %.0f to %.0f minutes: the curve hangs on a guess, so measure it",
                            assumption,
                            factor,
                            mark,
                            before,
                            after);
                }
                LOGGER.info("[balance] {} x {}:{}", assumption, "%.2f".formatted(factor), row);
            }
        }
        helper.succeed();
    }
}
