package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNote;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.NoteCrewBot;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * How many of the placed Notes (#2760) a crew meets on its way through layers 3 to 5: one that bores straight down and
 * one that explores. A smoke run goes down once each. {@code DEEPCHARTER_NOTE_CREWS=<n>} sends n of each, every one at
 * a place of its own thousands of blocks from the next, and prints {@code [note-crews]} lines. The hymn sheet lies by
 * the convoy, where no crew here comes, so it is out of the count. What is asked is no more than the unluckiest of the
 * measured crews met (docs/design/mechanics.md), and that each has MOLE-0117 in a wreck locator's reach.
 */
public class PlacedNotesCrewTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(PlacedNotesCrewTest.class);
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int CREWS = Integer.parseInt(System.getenv().getOrDefault("DEEPCHARTER_NOTE_CREWS", "1"));
    /** Which place the first crew takes, so that many crews can go in several runs. */
    private static final int FIRST = Integer.parseInt(System.getenv().getOrDefault("DEEPCHARTER_NOTE_FIRST", "0"));

    private static final int TRIP_TICKS = 12_000;
    /** Where the first crew goes down, and how far off the next: x is by the run, z by the kind of crew. */
    private static final int AT = 60_008;

    private static final int APART = 2_000;
    /** Blocks past a crew's way in which a Note may come or a place is judged. */
    private static final int REACH = 112;

    @GameTest(
            environment = CampaignEnvironments.C,
            dimension = SAMPLE,
            maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TRIP_TICKS)
    public void aCrewThatBoresStraightDownMeetsMostOfThem(GameTestHelper helper) {
        send(helper, false, 3);
    }

    @GameTest(
            environment = CampaignEnvironments.C,
            dimension = SAMPLE,
            maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TRIP_TICKS)
    public void aCrewThatExploresMeetsSome(GameTestHelper helper) {
        send(helper, true, 1);
    }

    private static void send(GameTestHelper helper, boolean explores, int least) {
        ServerLevel level = helper.getLevel();
        int top = TestLayers.band(level, 3).maxY() + 44;
        List<BlockPos> columns = new ArrayList<>();
        List<FarChunks.At> chunks = new ArrayList<>();
        for (int crew = 0; crew < CREWS; crew++) {
            BlockPos column = new BlockPos(AT + (FIRST + crew) * APART, top, explores ? AT + APART : AT);
            columns.add(column);
            chunks.addAll(FarChunks.overBlocks(
                    level, column.getX() - REACH, column.getZ() - REACH, column.getX() + REACH, column.getZ() + REACH));
        }
        List<NoteCrewBot> going = new ArrayList<>();
        List<NoteCrewBot> down = new ArrayList<>();
        FarChunks.whenBlocksLoaded(helper, chunks, () -> {
            for (BlockPos column : columns) {
                MockPlayer mock = MockPlayers.join(helper, (explores ? "Explorer" : "Borer") + going.size());
                // arrived-ok: a server GameTest's mock, sent into chunks the test holds
                mock.teleportTo(level, Vec3.atBottomCenterOf(column), 0f, 0f);
                mock.player().setGameMode(GameType.SURVIVAL);
                // They wait in the rock, which would choke them.
                mock.player().setPermanentlyInvulnerable(true);
                going.add(new NoteCrewBot(
                        level,
                        mock.player(),
                        TestCharters.found(helper, level.getServer(), mock.player()),
                        column,
                        explores));
            }
        });
        TestTicks.each(helper, () -> {
            // Twice, so that a trip of ten minutes takes five.
            for (int step = 0; step < 2; step++) {
                going.removeIf(crew -> !crew.tick() && down.add(crew));
            }
            if (down.size() == CREWS) {
                report(helper, down, explores, least);
            }
        });
    }

    private static void report(GameTestHelper helper, List<NoteCrewBot> crews, boolean explores, int least) {
        Map<PlacedNote, Integer> met = new EnumMap<>(PlacedNote.class);
        for (NoteCrewBot crew : crews) {
            crew.met().forEach(note -> met.merge(note, 1, Integer::sum));
            LOGGER.info(
                    "[note-crews] {} at {}: met {} of 6, {}; lay {}; {}",
                    explores ? "explores" : "straight down",
                    crew.player().blockPosition().toShortString(),
                    crew.met().size(),
                    crew.met(),
                    crew.lay(),
                    crew.cost());
        }
        double mean =
                crews.stream().mapToInt(crew -> crew.met().size()).average().orElseThrow();
        long set = crews.stream()
                .filter(crew -> crew.lay().containsKey(PlacedNote.MOLE))
                .count();
        long near = crews.stream().filter(NoteCrewBot::wasInLocatorsReach).count();
        LOGGER.info(
                "[note-crews] {}: of {} crews, the Mole is set for {}, in a locator's reach in its zone of {}, and {} turned to"
                        + " its radio",
                explores,
                crews.size(),
                set,
                near,
                crews.stream().filter(NoteCrewBot::turnedToTheMole).count());
        LOGGER.info("[note-crews] {}: {} crews met {} of 6 on average, {}", explores, crews.size(), mean, met);
        expect(helper, near == crews.size(), "every crew has MOLE-0117 in a locator's reach, not %s", near);
        expect(helper, mean >= least, "crews met %s of 6 Notes on average, %s", mean, met);
        helper.succeed();
    }
}
