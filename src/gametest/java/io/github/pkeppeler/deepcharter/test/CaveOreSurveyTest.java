package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.balance.BalanceFiles;
import io.github.pkeppeler.deepcharter.test.support.balance.CaveSurvey;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The ore a pilot passes on cave walls and the danger they meet, measured on real terrain (#2294, #2316): the inputs
 * of the progression model that no table holds. It sends pilots down {@link CaveSurvey#PATCHES} patches of the campaign
 * world and holds what they met to {@code balance/cave-ore.txt}, which the model reads. No cave of layer 1
 * may pay for a Mole's main parts in one hold, and the top zone's caves have to show something early (#2418).
 */
public class CaveOreSurveyTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(CaveOreSurveyTest.class);
    private static final String CAMPAIGN = "deepcharter:campaign_sample";
    /** Seeded charters whose spread the test logs. */
    private static final int LUCKY_CHARTERS = 200;

    /** (A) Ores a pilot passes in their first minute at a cave wall, taking every second one. */
    private static final int FIRST_MINUTE = 12;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 2000;

    @GameTest(environment = CampaignEnvironments.C, dimension = CAMPAIGN, maxTicks = MAX_TICKS)
    public void theOreAndTheDangerOfTheRockAreWhatTheCommittedSurveySays(GameTestHelper helper) {
        CaveSurvey survey = new CaveSurvey(helper.getLevel());
        List<FarChunks.At> chunks = survey.chunks();
        int[] next = {0};
        long started = System.nanoTime();
        long[] loaded = {0};
        long[] read = {0};
        int[] walked = {0};
        FarChunks.whenBlocksLoaded(helper, chunks, () -> {
            loaded[0] = System.nanoTime();
            helper.startSequence()
                    .thenWaitUntil(() -> {
                        survey.read(chunks.get(next[0]));
                        if (++next[0] < chunks.size()) {
                            throw helper.assertionException("read %s of %s chunks", next[0], chunks.size());
                        }
                    })
                    .thenExecute(() -> read[0] = System.nanoTime())
                    .thenWaitUntil(() -> {
                        survey.walk(walked[0]);
                        if (++walked[0] < survey.walks()) {
                            throw helper.assertionException("walked %s of %s patches", walked[0], survey.walks());
                        }
                    })
                    .thenExecute(() -> {
                        List<String> lines = survey.lines();
                        LOGGER.info(
                                "[balance] {} chunks of {} layers: loaded in {} ms, read in {} ms, walked in {} ms",
                                chunks.size(),
                                CampaignBands.lastLayer(),
                                (loaded[0] - started) / 1_000_000,
                                (read[0] - loaded[0]) / 1_000_000,
                                (System.nanoTime() - read[0]) / 1_000_000);
                        lines.forEach(line -> LOGGER.info("[balance] {}", line));
                        BalanceFiles.check(BalanceFiles.CAVE_ORE, lines).ifPresent(problem -> {
                            throw failure(helper, "%s", problem);
                        });
                        long hold = survey.richestHold();
                        double parts = CaveSurvey.mainPartsOfAMole();
                        double shine = survey.topCavesThatShine(FIRST_MINUTE);
                        LOGGER.info(
                                "[balance] the richest hold out of one cave of layer 1 is ${}, a Mole's main parts ${}; {} of"
                                        + " the top zone's caves show Silverium or better in the first {} ores",
                                hold,
                                parts,
                                shine,
                                FIRST_MINUTE);
                        expect(
                                helper,
                                hold < parts,
                                "one cave of layer 1 fills a hold with $%s, and a Mole's main parts cost $%s",
                                hold,
                                parts);
                        expect(
                                helper,
                                shine >= 0.5,
                                "only %s of the top zone's caves show Silverium or better in the first %s ores",
                                shine,
                                FIRST_MINUTE);
                        survey.luck(LUCKY_CHARTERS).forEach(fact -> LOGGER.info("[balance] {}", fact));
                        helper.succeed();
                    });
        });
    }
}
