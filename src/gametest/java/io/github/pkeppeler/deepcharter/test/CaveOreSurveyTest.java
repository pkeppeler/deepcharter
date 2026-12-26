package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.balance.BalanceFiles;
import io.github.pkeppeler.deepcharter.test.support.balance.CaveOre;
import io.github.pkeppeler.deepcharter.test.support.balance.CaveSurvey;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The ore a pilot passes on cave walls and the danger they meet, measured on real terrain (#2294, #2316): the inputs
 * of the progression model that no table holds. It sends pilots down {@link CaveSurvey#PATCHES} patches of the campaign
 * world and holds what they met to their lines of {@code balance/cave-ore.txt}. The model reads those and the sum of 20
 * more patches, which only {@code tools/balance.sh --survey} walks: when the five moved, the 20 are stale too (#2418).
 * The top zone's caves have to show something early.
 */
public class CaveOreSurveyTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(CaveOreSurveyTest.class);
    private static final String CAMPAIGN = "deepcharter:campaign_sample";
    /** Seeded charters whose spread the test logs. */
    private static final int LUCKY_CHARTERS = 200;

    /** (A) Ores a pilot sees in their first minute at a cave wall, taking every second one. */
    private static final int FIRST_ORES = 12;
    /** (A) The least share of the top zone's caves that show something worth a stop among those. */
    private static final double SHINING_LEAST = 0.5;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 2000;

    /** One chunk to read and the survey it belongs to. */
    private record Walk(CaveSurvey survey, FarChunks.At chunk) {}

    @GameTest(environment = CampaignEnvironments.C, dimension = CAMPAIGN, maxTicks = MAX_TICKS)
    public void theOreAndTheDangerOfTheRockAreWhatTheCommittedSurveySays(GameTestHelper helper) {
        boolean writing = BalanceFiles.writes(BalanceFiles.CAVE_ORE);
        List<CaveSurvey> surveys = CaveSurvey.GROUNDS.stream()
                .limit(writing ? CaveSurvey.GROUNDS.size() : 1)
                .map(ground -> new CaveSurvey(helper.getLevel(), ground))
                .toList();
        List<Walk> walks = surveys.stream()
                .flatMap(survey -> survey.chunks().stream().map(chunk -> new Walk(survey, chunk)))
                .toList();
        List<FarChunks.At> all = walks.stream().map(Walk::chunk).toList();
        CaveSurvey again = surveys.getFirst();
        int[] next = {0};
        long started = System.nanoTime();
        long[] loaded = {0};
        long[] read = {0};
        int[] walked = {0};
        FarChunks.whenBlocksLoaded(helper, all, () -> {
            loaded[0] = System.nanoTime();
            helper.startSequence()
                    .thenWaitUntil(() -> {
                        Walk walk = walks.get(next[0]);
                        walk.survey().read(walk.chunk());
                        if (++next[0] < walks.size()) {
                            throw helper.assertionException("read %s of %s chunks", next[0], walks.size());
                        }
                    })
                    .thenExecute(() -> read[0] = System.nanoTime())
                    .thenWaitUntil(() -> {
                        int each = again.walks();
                        surveys.get(walked[0] / each).walk(walked[0] % each);
                        if (++walked[0] < each * surveys.size()) {
                            throw helper.assertionException(
                                    "walked %s of %s patches", walked[0], each * surveys.size());
                        }
                    })
                    .thenExecute(() -> {
                        List<String> lines = new ArrayList<>();
                        again.lines().forEach(line -> lines.add(CaveOre.AGAIN + line));
                        if (writing) {
                            CaveOre.sum(surveys.stream()
                                            .skip(1)
                                            .map(CaveSurvey::lines)
                                            .toList())
                                    .forEach(line -> lines.add(CaveOre.ONCE + line));
                        } else {
                            BalanceFiles.read(BalanceFiles.CAVE_ORE).stream()
                                    .filter(line -> line.startsWith(CaveOre.ONCE))
                                    .forEach(lines::add);
                        }
                        LOGGER.info(
                                "[balance] {} chunks of {} layers: loaded in {} ms, read in {} ms, walked in {} ms",
                                all.size(),
                                CampaignBands.lastLayer(),
                                (loaded[0] - started) / 1_000_000,
                                (read[0] - loaded[0]) / 1_000_000,
                                (System.nanoTime() - read[0]) / 1_000_000);
                        lines.forEach(line -> LOGGER.info("[balance] {}", line));
                        again.air().forEach(fact -> LOGGER.info("[balance] {}", fact));
                        BalanceFiles.check(BalanceFiles.CAVE_ORE, lines).ifPresent(problem -> {
                            throw failure(helper, "%s", problem);
                        });
                        List<String> stale = CaveOre.staleZones(lines, CaveSurvey.GROUNDS.size() - 1);
                        expect(
                                helper,
                                stale.isEmpty(),
                                "the 'once' lines are not of every ground but the first, run tools/balance.sh --survey: %s",
                                stale);
                        double shine = again.topCavesThatShine(FIRST_ORES);
                        LOGGER.info(
                                "[balance] {} of the top zone's caves show Silverium or better in the first {} ores",
                                shine,
                                FIRST_ORES);
                        expect(
                                helper,
                                shine >= SHINING_LEAST,
                                "only %s of the top zone's caves show Silverium or better in the first %s ores",
                                shine,
                                FIRST_ORES);
                        again.luck(LUCKY_CHARTERS).forEach(fact -> LOGGER.info("[balance] {}", fact));
                        helper.succeed();
                    });
        });
    }
}
