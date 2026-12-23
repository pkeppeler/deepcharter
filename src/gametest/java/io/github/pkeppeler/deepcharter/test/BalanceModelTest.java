package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.test.support.balance.Assumption;
import io.github.pkeppeler.deepcharter.test.support.balance.Assumption.Pilot;
import io.github.pkeppeler.deepcharter.test.support.balance.BalanceFiles;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Climb;
import io.github.pkeppeler.deepcharter.test.support.balance.ProgressionModel.Shopper;
import io.github.pkeppeler.deepcharter.test.support.balance.Snapshot;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The progression model (#2294, ADR 0222): held to the one real playtest that was timed, and the balance it gives held to
 * the committed {@code balance/snapshot.txt}. No world is built.
 */
public class BalanceModelTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(BalanceModelTest.class);

    /**
     * The playtest of 2026-12-22 (#2267), from {@code /deepcharter rampup}: the operator reached layer 1 at 20:39 of play
     * time, sold at 23:00 and bought their first part 8 seconds later.
     */
    private static final double PLAYED_TO_FIRST_SALE = (23 * 60) - (20 * 60 + 39);

    /** How far the model's first sale may be from the played one, as a share of it. */
    private static final double FIRST_SALE_MARGIN = 0.25;
    /** About this long after their first part, the operator said that they could buy "all the upgrades". */
    private static final double PLAYED_TO_ALL_UPGRADES = 12 * 60 + 8;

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
