package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.outpost.OutpostSettling;
import io.github.pkeppeler.deepcharter.outpost.OutpostShell.Shell;
import io.github.pkeppeler.deepcharter.outpost.OutpostVisits.Pending;
import io.github.pkeppeler.deepcharter.outpost.OutpostVisits.Survey;
import io.github.pkeppeler.deepcharter.outpost.SettlingTuning;
import io.github.pkeppeler.deepcharter.outpost.SettlingTuning.LayerRates;
import io.github.pkeppeler.deepcharter.outpost.VisitBreaks;
import io.github.pkeppeler.deepcharter.outpost.VisitRoll;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.SettlingRooms;
import io.github.pkeppeler.deepcharter.test.support.SettlingRooms.Room;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * #1005's pacing table: how many days of game time a heard hall of colony planks in layer 3 lasts while nobody is near,
 * against CREATURES section 9's "a few in-game weeks away from a camp built of colony materials is a ruin". A real hall
 * of {@link SettlingRooms} (9 by 9 by 5 inside, stalk planks on its walls and ceiling, open to the outside up a shaft)
 * is broken by the shipped layer 3 rate with the real roll ({@link VisitRoll}) and the real breaks ({@link
 * VisitBreaks}), its exposure kept up as each block goes, window by window, for 21 outpost seeds at noise 1, 2 and the
 * cap. It prints the median, fastest and slowest days to lose half, nine tenths and all of the planks as {@code
 * [away-settling]} lines for the PR, and asserts the noise-2 median to nine tenths is within a few weeks.
 */
public class SleeperSettlingPacingTest {
    private static final int SEEDS = 21;
    private static final int WINDOWS_A_DAY = SettlingTuning.TICKS_PER_DAY / SettlingTuning.DEFAULT.windowTicks();
    /** Far past the longest wait the shipped rate can give, so a hall that never falls fails the test. */
    private static final int GIVE_UP_DAYS = 365;
    /** "A few in-game weeks": the noise-2 median days to lose nine tenths of the hall. */
    private static final int FEWEST_DAYS = 14;

    private static final int MOST_DAYS = 35;
    private static final double[] SHARES = {0.5, 0.9, 1.0};

    /**
     * The day (counted from 1) on which each share of the hall's planks was gone, for one outpost seed at {@code
     * noise}. Re-lines the hall first.
     */
    private static int[] daysToRuin(Room room, long seed, int noise) {
        SettlingTuning tuning = SettlingTuning.DEFAULT;
        LayerRates rates = tuning.ratesOf(room.outpost().layer());
        Block planks = SleeperSettlingTest.stalkPlanks();
        SettlingRooms.lineShell(room, planks.defaultBlockState());
        SettlingRooms.openToOutside(room);
        room.level().setBlock(room.barrel(), Blocks.AIR.defaultBlockState(), 3);
        int total = (int) BlockPos.betweenClosedStream(SettlingRooms.shellBox(room))
                .filter(pos -> room.level().getBlockState(pos).is(planks))
                .count();
        Shell shell = OutpostSettling.shell(room.level(), room.outpost(), room.zone());
        int[] days = new int[SHARES.length];
        int reached = 0;
        int lost = 0;
        for (long window = 0; window < (long) GIVE_UP_DAYS * WINDOWS_A_DAY && reached < SHARES.length; window++) {
            Survey draws = new Survey(true, noise, 0, 0, shell.candidates().size());
            Pending visits = VisitRoll.roll(seed, window, window + 1, draws, rates, tuning);
            if (visits.sleepers() == 0) {
                continue;
            }
            lost += VisitBreaks.apply(
                            room.level(),
                            shell,
                            visits.sleepers(),
                            tuning.maxBlocksPerVisit(),
                            RandomSource.create(VisitRoll.mix(seed, window, 7)))
                    .lost()
                    .values()
                    .stream()
                    .mapToInt(Integer::intValue)
                    .sum();
            while (reached < SHARES.length && lost >= Math.ceil(SHARES[reached] * total)) {
                days[reached++] = (int) Math.ceil((window + 1) / (double) WINDOWS_A_DAY);
            }
        }
        for (int share = reached; share < SHARES.length; share++) {
            days[share] = GIVE_UP_DAYS;
        }
        return days;
    }

    @GameTest(environment = CampaignEnvironments.D, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 400)
    public void aHeardHallOfColonyPlanksIsARuinInAFewWeeks(GameTestHelper helper) {
        SettlingTuning tuning = SettlingTuning.DEFAULT;
        Room room = SettlingRooms.stageSealed(helper, 73, SettlingRooms.nobody(), 3);
        int layer = room.outpost().layer();
        int[] noises = {1, 2, tuning.noiseCap()};
        int[] medianToNinety = new int[noises.length];
        GameTestSequence sequence = OutpostNoiseTest.whenLoaded(helper, room)
                .thenExecute(() -> DeepCharter.LOGGER.info(
                        "[away-settling] layer {}: {} Sleeper's visits a day per unit of noise, up to noise {}; each breaks up to {} exposed unrated blocks",
                        layer,
                        tuning.ratesOf(layer).sleepersPerDay(),
                        tuning.noiseCap(),
                        tuning.maxBlocksPerVisit()));
        // One noise a tick: each re-lines and breaks the hall 21 times.
        for (int i = 0; i < noises.length; i++) {
            int index = i;
            sequence = sequence.thenExecute(() -> {
                int noise = noises[index];
                List<List<Integer>> days = new ArrayList<>();
                for (int share = 0; share < SHARES.length; share++) {
                    days.add(new ArrayList<>());
                }
                for (int seed = 0; seed < SEEDS; seed++) {
                    long outpostSeed = VisitRoll.outpostSeed(seed, new CharterId(new UUID(9, 9)), layer);
                    int[] run = daysToRuin(room, outpostSeed, noise);
                    for (int share = 0; share < SHARES.length; share++) {
                        days.get(share).add(run[share]);
                    }
                }
                for (int share = 0; share < SHARES.length; share++) {
                    List<Integer> sorted = days.get(share);
                    Collections.sort(sorted);
                    expect(
                            helper,
                            sorted.getLast() < GIVE_UP_DAYS,
                            "at noise %s a hall never lost %s%% of its planks",
                            noise,
                            Math.round(SHARES[share] * 100));
                    DeepCharter.LOGGER.info(
                            "[away-settling] layer {}, a heard hall of stalk planks at noise {}: {}% lost after {} days (median of {}; fastest {}, slowest {})",
                            layer,
                            noise,
                            Math.round(SHARES[share] * 100),
                            sorted.get(SEEDS / 2),
                            SEEDS,
                            sorted.getFirst(),
                            sorted.getLast());
                }
                medianToNinety[index] = days.get(1).get(SEEDS / 2);
            });
        }
        sequence.thenExecute(() -> {
                    int atTwo = medianToNinety[1];
                    expect(
                            helper,
                            atTwo >= FEWEST_DAYS && atTwo <= MOST_DAYS,
                            "a hall heard at noise 2 should be nine tenths gone in a few weeks (%s to %s days), took %s",
                            FEWEST_DAYS,
                            MOST_DAYS,
                            atTwo);
                    expect(
                            helper,
                            medianToNinety[0] > atTwo && atTwo > medianToNinety[2],
                            "a louder hall falls sooner: %s days at noise 1, %s at 2, %s at %s",
                            medianToNinety[0],
                            atTwo,
                            medianToNinety[2],
                            tuning.noiseCap());
                })
                .thenSucceed();
    }
}
