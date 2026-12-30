package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.APART;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.AT_X;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.AT_Z;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.HALL;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.LOOKS;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.OVER;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.air;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.cut;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.hallCells;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.inHall;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.isClearingCorner;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.lookUntil;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.mapOf;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.neverSet;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.water;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.writeOffline;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNote;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNotesTuning;
import io.github.pkeppeler.deepcharter.layer.ConvoyNine;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.NoteHall.Scene;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the placed Notes (#2760, ADR 0326): none comes on ground that somebody has been on, in play or
 * offline.
 */
public class PlacedNotesKnownGroundTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 2_000;
    /** Past the halls of {@link PlacedNotesMoleTest}. */
    private static final int FIRST = 50;

    /** Somebody else in play has walked all of it. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void noneComesWhereSomebodyHasBeen(GameTestHelper helper) {
        Scene[] scene = {null};
        inHall(helper, FIRST, PlacedNote.MEMO, air(), made -> {
            MockPlayer other = MockPlayers.join(helper, "Walker");
            // arrived-ok: as in inHall
            other.teleportTo(made.level(), Vec3.atBottomCenterOf(made.middle().above(OVER)), 0f, 0f);
            helper.runAfterDelay(20, () -> {
                ExploredProbe.dug(other.player(), hallCells(made.middle()));
                scene[0] = made;
            });
        });
        neverSet(helper, scene, PlacedNote.MEMO, "somebody walked there");
    }

    /** The crew's own scanner has shown it: that puts it off for a while, or they would never get one. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void groundThatWasOnlyScannedWillDoAfterAWhile(GameTestHelper helper) {
        Scene[] scene = {null};
        int[] looks = {0};
        inHall(
                helper,
                FIRST + 1,
                PlacedNote.MEMO,
                air(),
                made -> helper.runAfterDelay(20, () -> {
                    ExploredProbe.shown(made.mock().player(), hallCells(made.middle()), Reading.OPEN);
                    scene[0] = made;
                }));
        TestTicks.each(helper, () -> {
            if (Scene.isReady(scene) && scene[0].place(PlacedNote.MEMO).isEmpty()) {
                looks[0]++;
                expect(helper, looks[0] < LOOKS, "none after %s looks", looks[0]);
            }
        });
        lookUntil(helper, scene, PlacedNote.MEMO, there -> {
            expect(helper, looks[0] >= PlacedNotesTuning.DEFAULT.patientLooks(), "after %s looks", looks[0]);
            helper.succeed();
        });
    }

    /** Somebody who is offline knows the hall: by their file alone. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void noneComesWhereSomebodyWhoIsOfflineHasBeen(GameTestHelper helper) {
        Scene[] scene = {null};
        inHall(helper, FIRST + 2, PlacedNote.MEMO, air(), made -> {
            ExploredProbe map = ExploredProbe.empty(made.level());
            hallCells(made.middle()).forEach(at -> map.stoodIn(at, 0));
            writeOffline(helper, map);
            scene[0] = made;
        });
        neverSet(helper, scene, PlacedNote.MEMO, "somebody offline walked there");
    }

    /** Somebody who was here before and comes back, walks all of it and leaves: they are read again. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void noneComesWhereSomebodyWalkedBeforeTheyLeft(GameTestHelper helper) {
        Scene[] made = {null};
        Scene[] scene = {null};
        List<MockPlayer> walker = new ArrayList<>();
        int[] visits = {0};
        int[] since = {0};
        inHall(helper, FIRST + 3, PlacedNote.MEMO, air(), there -> made[0] = there);
        TestTicks.each(helper, () -> {
            if (scene[0] != null || !Scene.isReady(made) || ++since[0] < 20) {
                return;
            }
            since[0] = 0;
            Scene there = made[0];
            if (walker.isEmpty()) {
                UUID id = UUID.nameUUIDFromBytes(there.charter().toString().getBytes(StandardCharsets.UTF_8));
                walker.add(MockPlayers.join(helper, "Comes back", id));
                // arrived-ok: as in inHall
                walker.getFirst()
                        .teleportTo(
                                there.level(),
                                Vec3.atBottomCenterOf(there.middle().above(OVER)),
                                0f,
                                0f);
                return;
            }
            visits[0]++;
            if (visits[0] == 2) {
                ExploredProbe.dug(walker.getFirst().player(), hallCells(there.middle()));
            }
            UUID id = walker.getFirst().player().getUUID();
            walker.removeFirst().leave();
            there.placer().left(id);
            if (visits[0] == 2) {
                scene[0] = there;
            }
        });
        neverSet(helper, scene, PlacedNote.MEMO, "they walked there before they left");
    }

    /**
     * A world from before the Notes: the crew has been to the bottom of layer 5 and knows half of each hall. Every Note
     * that lies by no structure comes in the half that they do not know.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aCrewThatHasBeenToTheBottomGetsThemInWhatItHasNotSeen(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos column = IntStream.range(FIRST + 5, FIRST + 9)
                .mapToObj(slot -> new BlockPos(AT_X + slot * APART, 0, AT_Z))
                // As far from a clearing's middle as a place beside the way down has to be.
                .filter(at -> ChunkPos.rangeClosed(ChunkPos.containing(at), 5)
                        .filter(chunk -> isClearingCorner(level, chunk))
                        .map(chunk -> new BlockPos(chunk.getMinBlockX() + 16, 0, chunk.getMinBlockZ() + 16))
                        .noneMatch(clearing -> clearing.closerThan(at, 42)))
                .findFirst()
                .orElseThrow(() -> failure(helper, "a clearing by every place"));
        List<PlacedNote> notes = List.of(
                PlacedNote.MEMO,
                PlacedNote.SPORES,
                PlacedNote.MOLE,
                PlacedNote.BASIN,
                PlacedNote.HALLS,
                PlacedNote.PRINTOUT);
        Scene[] scene = {null};
        List<BlockPos> middles = new ArrayList<>();
        inHall(helper, column, notes.getFirst(), air(), made -> {
            middles.add(made.middle());
            notes.stream()
                    .skip(1)
                    .forEach(note ->
                            middles.add(cut(level, column, note, note.layer() == ConvoyNine.LAYER ? water() : air())));
            Charters.recordDeepestPoint(level.getServer(), made.charter(), LayerChain.deepestDepth(level));
            helper.runAfterDelay(20, () -> {
                middles.forEach(middle -> ExploredProbe.dug(
                        made.mock().player(),
                        hallCells(middle).stream()
                                .filter(at -> at.getX() <= middle.getX())
                                .toList()));
                scene[0] = made;
            });
        });
        int[] at = {0};
        int[] looks = {0};
        TestTicks.each(helper, () -> {
            if (!Scene.isReady(scene) || at[0] == notes.size()) {
                return;
            }
            PlacedNote note = notes.get(at[0]);
            BlockPos middle = middles.get(at[0]);
            if (looks[0]++ == 0) {
                // arrived-ok: as in inHall
                scene[0].mock().teleportTo(level, Vec3.atBottomCenterOf(middle.above(OVER)), 0f, 0f);
                return;
            }
            scene[0].look();
            expect(helper, looks[0] < LOOKS, "no %s in %s looks", note, looks[0]);
            if (scene[0].place(note).isPresent()) {
                BlockPos lies = scene[0].at(note);
                expect(helper, lies.getX() > middle.getX(), "%s lies at %s, which they know", note, lies);
                expect(helper, lies.closerThan(middle, HALL + 1), "%s lies in its hall, not at %s", note, lies);
                looks[0] = 0;
                if (++at[0] == notes.size()) {
                    helper.succeed();
                }
            }
        });
    }

    /** A crewmate who is offline has a map that nobody can read: who knows where they have been. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void noneComesWhileACrewmatesMapCannotBeRead(GameTestHelper helper) {
        Scene[] scene = {null};
        inHall(helper, FIRST + 4, PlacedNote.MEMO, air(), made -> {
            MockPlayer mate = MockPlayers.join(helper, "Mate");
            TestCharters.join(
                    helper,
                    made.level().getServer(),
                    made.charter(),
                    made.mock().player(),
                    mate.player());
            UUID id = mate.player().getUUID();
            mate.leave();
            helper.runAfterDelay(20, () -> {
                try {
                    Files.writeString(mapOf(helper, id), "no map at all");
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                scene[0] = made;
            });
        });
        neverSet(helper, scene, PlacedNote.MEMO, "a crewmate's map cannot be read");
    }
}
