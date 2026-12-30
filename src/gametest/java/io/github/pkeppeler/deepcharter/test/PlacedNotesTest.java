package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.APART;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.AT_X;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.AT_Z;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.HALL;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.LOOKS;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.OVER;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.air;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.cut;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.hallCells;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.hallChunks;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.inHall;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.isClearingCorner;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.lookUntil;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.neverSet;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.neverWhereSomebodyStands;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.waiting;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.water;
import static io.github.pkeppeler.deepcharter.test.support.NoteHall.writeOffline;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.handbook.HandbookRegistry;
import io.github.pkeppeler.deepcharter.handbook.NoteBlock;
import io.github.pkeppeler.deepcharter.handbook.Notes;
import io.github.pkeppeler.deepcharter.handbook.NotesData;
import io.github.pkeppeler.deepcharter.handbook.placed.NotePlacer;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNote;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNotesData;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNotesTuning;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.NoteHall.Scene;
import io.github.pkeppeler.deepcharter.test.support.ProcessorTime;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the Notes that the server sets as a crew comes (#2760, ADR 0326): on what ground, for whom, how
 * often, and what keeps one away. What is known already is
 * in {@link PlacedNotesKnownGroundTest}, MOLE-0117 in {@link PlacedNotesMoleTest}.
 */
public class PlacedNotesTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 2_000;

    /** Half the width of the large map; {@code DEEPCHARTER_NOTE_MAP=128} makes one of a million cells. */
    private static final int REACH = Integer.parseInt(System.getenv().getOrDefault("DEEPCHARTER_NOTE_MAP", "32"));

    private static final Logger LOGGER = LoggerFactory.getLogger(PlacedNotesTest.class);

    /** On the floor in the open, in a lamp's reach of the way down and seen from it, its own lamp lit beside it. */
    private static void expectLies(GameTestHelper helper, Scene scene, PlacedNote note, boolean wet) {
        ServerLevel level = scene.level();
        BlockPos at = scene.at(note);
        BlockState state = level.getBlockState(at);
        expect(helper, state.is(HandbookRegistry.NOTE), "a Note lies at %s, not %s", at, state);
        expect(helper, state.getValue(NoteBlock.NOTE) == note.number(), "it is N%s, not %s", note.number(), state);
        expect(helper, state.getValue(NoteBlock.WATERLOGGED) == wet, "it lies in what is there: %s", state);
        expect(helper, at.getY() == scene.middle().getY(), "it lies on the floor, not at %s", at);
        double off = Math.sqrt(at.distSqr(scene.middle()));
        expect(helper, off >= 4 && off < PlacedNotesTuning.DEFAULT.metBlocks(), "it lies %s blocks off", off);
        BlockPos lamp = scene.place(note).orElseThrow().sheet().lamp().orElseThrow();
        BlockState light = level.getBlockState(lamp);
        expect(helper, light.is(LayerBlocks.MINERS_LAMP), "a lamp stands at %s, not %s", lamp, light);
        expect(helper, light.getFluidState().isEmpty() != wet, "and in what is there: %s", light);
        expect(helper, light.getLightEmission() > 0, "it is lit");
        expect(helper, lamp.distManhattan(at) == 1, "it stands beside the Note, not at %s", lamp);
    }

    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aNoteLiesByTheWayDownOnceForACharter(GameTestHelper helper) {
        Scene[] scene = {null};
        inHall(helper, 0, PlacedNote.MEMO, air(), made -> scene[0] = made);
        lookUntil(helper, scene, PlacedNote.MEMO, there -> {
            expectLies(helper, there, PlacedNote.MEMO, false);
            BlockPos first = there.at(PlacedNote.MEMO);
            for (int look = 0; look < 50; look++) {
                there.look();
            }
            expect(helper, there.at(PlacedNote.MEMO).equals(first), "one is enough");
            there.level()
                    .getBlockState(first)
                    .useWithoutItem(
                            there.level(),
                            there.mock().player(),
                            new BlockHitResult(Vec3.atCenterOf(first), Direction.UP, first, false));
            expect(
                    helper,
                    Notes.foundFor(
                                    helper.getLevel().getServer(),
                                    there.mock().player().getUUID())
                            .equals(List.of(Notes.id(12))),
                    "using it files it");
            helper.succeed();
        });
    }

    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void oneUnderWaterLiesInItWithALampThatBurns(GameTestHelper helper) {
        Scene[] scene = {null};
        inHall(helper, 1, PlacedNote.BASIN, water(), made -> scene[0] = made);
        lookUntil(helper, scene, PlacedNote.BASIN, there -> {
            expectLies(helper, there, PlacedNote.BASIN, true);
            helper.succeed();
        });
    }

    /** A plank to every four blocks each way: ground that somebody has built on. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void noneComesWhereSomebodyBuilt(GameTestHelper helper) {
        Scene[] scene = {null};
        inHall(helper, 2, PlacedNote.MEMO, air(), made -> {
            for (int dx = -HALL; dx <= HALL; dx += 4) {
                for (int dz = -HALL; dz <= HALL; dz += 4) {
                    made.level()
                            .setBlock(
                                    made.middle().offset(dx, -1, dz),
                                    Blocks.SPRUCE_PLANKS.defaultBlockState(),
                                    Block.UPDATE_CLIENTS);
                }
            }
            scene[0] = made;
        });
        neverSet(helper, scene, PlacedNote.MEMO, "somebody built there", () -> {
            BlockPos middle = scene[0].middle();
            BlockState rock =
                    LayerBlocks.groundOf(scene[0].level(), middle.getY()).defaultBlockState();
            BlockPos.betweenClosed(middle.offset(-HALL, -1, -HALL), middle.offset(HALL, -1, HALL))
                    .forEach(at -> scene[0].level().setBlock(at, rock, Block.UPDATE_CLIENTS));
            return false;
        });
    }

    /**
     * A Note that nobody met comes again where the crew went, and the first goes with its lamp; not a second time while
     * the crew is by it, and no more often than it may.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void oneThatNobodyMetComesWhereTheCrewWent(GameTestHelper helper) {
        Scene[] scene = {null};
        List<BlockPos> middles = new ArrayList<>();
        List<BlockPos> set = new ArrayList<>();
        PlacedNote note = PlacedNote.MEMO;
        ServerLevel level = helper.getLevel();
        BlockPos other = new BlockPos(AT_X + 8 * APART, 0, AT_Z);
        FarChunks.whenBlocksLoaded(helper, hallChunks(level, other), () -> middles.add(cut(level, other, note, air())));
        inHall(helper, 7, note, air(), made -> {
            middles.addFirst(made.middle());
            scene[0] = made;
        });
        int[] looks = {0};
        TestTicks.each(helper, () -> {
            if (!Scene.isReady(scene) || middles.size() < 2) {
                return;
            }
            scene[0].look();
            expect(helper, ++looks[0] < 4 * LOOKS, "set at %s in %s looks", set, looks[0]);
            Optional<PlacedNotesData.Place> place = scene[0].place(note);
            if (place.isEmpty() || (!set.isEmpty() && set.getLast().equals(scene[0].at(note)))) {
                boolean spent = set.size() == PlacedNotesTuning.DEFAULT.mostMoves() + 1;
                if (spent && looks[0] > 3 * LOOKS) {
                    helper.succeed();
                }
                return;
            }
            BlockPos at = scene[0].at(note);
            set.add(at);
            expect(helper, set.size() <= PlacedNotesTuning.DEFAULT.mostMoves() + 1, "it wanders for ever: %s", set);
            BlockPos here = middles.get((set.size() - 1) % 2);
            expect(helper, at.closerThan(here, HALL + 1), "it lies where the crew is, %s, not at %s", here, at);
            if (set.size() > 1) {
                scene[0].look();
                BlockPos old = set.get(set.size() - 2);
                for (BlockPos near : BlockPos.betweenClosed(old.offset(-1, 0, -1), old.offset(1, 0, 1))) {
                    expect(
                            helper,
                            level.getBlockState(near).isAir(),
                            "%s is left at %s",
                            level.getBlockState(near),
                            near);
                }
            }
            for (int look = 0; look < 50; look++) {
                scene[0].look();
            }
            expect(
                    helper,
                    scene[0].at(note).equals(at),
                    "it stays while the crew is by, %s: %s",
                    set,
                    scene[0].place(note));
            if (set.size() == 2) {
                // The sheet goes all the same.
                level.setBlock(
                        scene[0].place(note).orElseThrow().sheet().lamp().orElseThrow(), air(), Block.UPDATE_CLIENTS);
            }
            // arrived-ok: as in inHall
            scene[0].mock()
                    .teleportTo(
                            level,
                            Vec3.atBottomCenterOf(middles.get(set.size() % 2).above(OVER)),
                            0f,
                            0f);
        });
    }

    /** One that somebody has been by stays, wherever its crew goes on to. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void oneThatSomebodyMetStays(GameTestHelper helper) {
        Scene[] scene = {null};
        PlacedNote note = PlacedNote.MEMO;
        Scene[] other = {null};
        inHall(helper, 20, note, air(), made -> scene[0] = made);
        inHall(helper, 21, note, air(), made -> other[0] = made);
        TestTicks.each(helper, () -> {
            if (!Scene.isReady(scene) || other[0] == null) {
                return;
            }
            Scene there = scene[0];
            there.look();
            Optional<PlacedNotesData.Place> place = there.place(note);
            if (place.isEmpty()) {
                return;
            }
            BlockPos at = there.at(note);
            // arrived-ok: as in inHall
            there.mock().teleportTo(there.level(), Vec3.atBottomCenterOf(there.middle()), 0f, 0f);
            there.look();
            expect(helper, there.place(note).orElseThrow().met(), "they have been by it");
            // arrived-ok: as in inHall
            there.mock()
                    .teleportTo(
                            there.level(),
                            Vec3.atBottomCenterOf(other[0].middle().above(OVER)),
                            0f,
                            0f);
            for (int look = 0; look < LOOKS; look++) {
                there.look();
            }
            expect(helper, there.at(note).equals(at), "it stays at %s, not %s", at, there.at(note));
            expect(helper, there.level().getBlockState(at).is(HandbookRegistry.NOTE), "it lies there");
            helper.succeed();
        });
    }

    /** Pods and creatures stand all over the one place there is; then they are gone. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void noneComesWhereSomebodyStands(GameTestHelper helper) {
        neverWhereSomebodyStands(helper, 22, PlacedNote.MEMO, 10, 3, 3);
    }

    /** While the record of the Notes a charter has found cannot be read, none is set: it may have them all. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void noneComesWhileTheFoundNotesCannotBeRead(GameTestHelper helper) {
        Scene[] scene = {null};
        PlacedNote note = PlacedNote.MEMO;
        inHall(helper, 23, note, air(), made -> scene[0] = made);
        boolean[] tried = {false};
        TestTicks.each(helper, () -> {
            if (!Scene.isReady(scene)) {
                return;
            }
            if (tried[0]) {
                scene[0].look();
                if (scene[0].place(note).isPresent()) {
                    helper.succeed();
                }
                return;
            }
            UnreadableChecks.assertSavedDataNoThrow(
                    helper, "notes", scene[0].level().getServer(), NotesData.TYPE, Map.of("look", () -> {
                        for (int look = 0; look < LOOKS; look++) {
                            scene[0].look();
                        }
                        expect(helper, scene[0].place(note).isEmpty(), "set at %s", scene[0].place(note));
                        expect(helper, scene[0].placer().searches() == 0, "nor is it looked for");
                    }));
            tried[0] = true;
        });
    }

    /**
     * The worst a look can cost: a crew of four in a hall that is all walked, and somebody offline whose map is large.
     * It logs the processor time, and holds how often it looks.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aHallThatIsAllWalkedIsLookedAtSeldom(GameTestHelper helper) {
        Scene[] scene = {null};
        List<ServerPlayer> crew = new ArrayList<>();
        PlacedNote note = PlacedNote.MEMO;
        inHall(helper, 25, note, air(), made -> {
            ExploredProbe map = ExploredProbe.empty(made.level());
            BlockPos.betweenClosed(
                            made.middle().offset(-REACH, -6, -REACH),
                            made.middle().offset(REACH, 9, REACH))
                    .forEach(at -> map.stoodIn(at, 0));
            writeOffline(helper, map);
            crew.add(made.mock().player());
            for (int mate = 0; mate < 3; mate++) {
                MockPlayer other = waiting(
                        helper,
                        made.level(),
                        "Mate" + mate,
                        Vec3.atBottomCenterOf(made.middle().above(OVER)));
                TestCharters.join(
                        helper,
                        made.level().getServer(),
                        made.charter(),
                        made.mock().player(),
                        other.player());
                crew.add(other.player());
            }
            helper.runAfterDelay(20, () -> {
                crew.forEach(one -> ExploredProbe.dug(one, hallCells(made.middle())));
                scene[0] = made;
            });
        });
        List<Long> took = new ArrayList<>();
        TestTicks.each(helper, () -> {
            if (!Scene.isReady(scene)) {
                return;
            }
            took.add(ProcessorTime.nanos(() ->
                    scene[0].placer().look(crew, scene[0].clock().addAndGet(PlacedNotesTuning.DEFAULT.lookTicks()))));
            expect(helper, scene[0].place(note).isEmpty(), "set at %s", scene[0].place(note));
            int searches = scene[0].placer().searches();
            if (searches > 0 && took.size() > 2 * LOOKS) {
                expect(
                        helper,
                        searches <= PlacedNotesTuning.DEFAULT.eagerLooks() + 60,
                        "looked for %s times in %s looks",
                        searches,
                        took.size());
                List<Long> sorted = took.stream().sorted().toList();
                LOGGER.info(
                        "[note-cost] walked out, 4 there, a map of {} cells offline: {} looks, {} searches, median {} us, most {} us,"
                                + " after the first hundred {} us",
                        (2 * REACH + 1) * (2 * REACH + 1) * 16,
                        took.size(),
                        searches,
                        sorted.get(sorted.size() / 2) / 1000,
                        sorted.getLast() / 1000,
                        took.stream().skip(100).mapToLong(Long::longValue).max().orElseThrow() / 1000);
                helper.succeed();
            }
        });
    }

    /**
     * The Great Listener's lair can only be in a clearing of the Singing Halls. Roz's page is never in one, or by it.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void rozsPageInTheHallsIsNeverInAClearing(GameTestHelper helper) {
        neverInAClearing(helper, PlacedNote.HALLS);
    }

    /** Nor is the printout under one: a lair is not laid where a block lies that is none of the layer's own. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void thePrintoutIsNeverUnderAClearing(GameTestHelper helper) {
        neverInAClearing(helper, PlacedNote.PRINTOUT);
    }

    private static void neverInAClearing(GameTestHelper helper, PlacedNote note) {
        ServerLevel level = helper.getLevel();
        ChunkPos clearing = ChunkPos.rangeClosed(ChunkPos.containing(new BlockPos(AT_X + 9 * APART + 48, 0, AT_Z)), 5)
                .filter(chunk -> isClearingCorner(level, chunk))
                .findFirst()
                .orElseThrow();
        Scene[] scene = {null};
        inHall(
                helper,
                new BlockPos(clearing.getMinBlockX() + 16, 0, clearing.getMinBlockZ() + 16),
                note,
                air(),
                made -> scene[0] = made);
        neverSet(helper, scene, note, "it is the Great Listener's");
    }

    @GameTest
    public void aRecordFromANewerWorldSetsNothingAndIsKept(GameTestHelper helper) {
        MockPlayer mock = MockPlayers.join(helper, "Reader");
        CharterId charter = TestCharters.found(helper, helper.getLevel().getServer(), mock.player());
        NotePlacer placer = new NotePlacer(TestLayers.level(helper, 3));
        UnreadableChecks.assertSavedDataNoThrow(
                helper,
                "placed notes",
                helper.getLevel().getServer(),
                PlacedNotesData.TYPE,
                Map.of(
                        "look",
                        () -> placer.look(List.of(mock.player()), 0),
                        "place",
                        () -> expect(
                                helper,
                                PlacedNotesData.placeOf(helper.getLevel().getServer(), charter, PlacedNote.MEMO)
                                        .isEmpty(),
                                "nothing is known")));
        helper.succeed();
    }

    /** The first saved form, as it is on disk: it reads, and is written as it was. */
    @GameTest
    public void theFirstSavedFormReadsAndIsWrittenAlike(GameTestHelper helper) throws Exception {
        Tag saved = TagParser.parseCompoundFully("{version:1,places:[{charter:[I;1,2,3,4],note:12,place:{sheet:{at:"
                + "{dimension:\"minecraft:overworld\",pos:[I;1,-600,2]},lamp:[I;2,-600,2]},met:0b,moves:1,old:"
                + "[{at:{dimension:\"minecraft:overworld\",pos:[I;200,-601,2]}}]}}]}");
        PlacedNotesData data =
                PlacedNotesData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        Tag again = PlacedNotesData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
        expect(helper, again.equals(saved), "it is written as %s", again);
        helper.succeed();
    }

    /** No player's Mole is ever numbered as Hal's is. */
    @GameTest
    public void noMoleIsIssuedHalsNumber(GameTestHelper helper) {
        Serials serials = new Serials();
        List<String> issued = new ArrayList<>();
        for (int mole = 0; mole < 120; mole++) {
            issued.add(serials.next("MOLE"));
        }
        expect(helper, issued.contains("MOLE-0116") && issued.contains("MOLE-0118"), "the rest are issued: %s", issued);
        expect(helper, !issued.contains(Serials.FAMOUS_MOLE), "Hal's is not");
        helper.succeed();
    }
}
