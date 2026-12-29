package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.Limpet;
import io.github.pkeppeler.deepcharter.creature.Limpets;
import io.github.pkeppeler.deepcharter.handbook.HandbookRegistry;
import io.github.pkeppeler.deepcharter.handbook.NoteBlock;
import io.github.pkeppeler.deepcharter.handbook.Notes;
import io.github.pkeppeler.deepcharter.handbook.NotesData;
import io.github.pkeppeler.deepcharter.handbook.placed.MoleRadioPayload;
import io.github.pkeppeler.deepcharter.handbook.placed.NotePlacer;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNote;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNotesData;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNotesTuning;
import io.github.pkeppeler.deepcharter.layer.ConvoyNine;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.CrystalSpireFeature;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ProcessorTime;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.transmission.Transmissions;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the Notes that the server sets as a crew comes (#2760, ADR 0326): on what ground, for whom, how
 * often, and what keeps one away. Each has a hall of its own cut in the rock of the Note's zone, with somebody in the
 * rock over it, as in a bore that comes down on it.
 */
public class PlacedNotesTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 2_000;
    /** Where the halls are, a row along x, each {@link #APART} from the next. */
    private static final int AT_X = 120_008;

    private static final int AT_Z = 60_008;
    private static final int APART = 320;
    /** Blocks from a hall's middle to its walls, and to the end of the rock made round it. */
    private static final int HALL = 16;

    private static final int ROCK = 26;
    private static final int HIGH = 9;
    /** Rows over the floor at which the crew waits, in the rock. */
    private static final int OVER = 22;

    private static final int LOOKS = 400;

    /** Half the width of the large map; {@code DEEPCHARTER_NOTE_MAP=128} makes one of a million cells. */
    private static final int REACH = Integer.parseInt(System.getenv().getOrDefault("DEEPCHARTER_NOTE_MAP", "32"));

    private static final Logger LOGGER = LoggerFactory.getLogger(PlacedNotesTest.class);

    private static final Identifier T27 = Identifier.fromNamespaceAndPath("deepcharter", "t27");

    /** A hall and the one who is over it. */
    private record Scene(
            ServerLevel level,
            BlockPos middle,
            MockPlayer mock,
            CharterId charter,
            NotePlacer placer,
            AtomicInteger clock) {
        /** A look at the game's own pace, however often a tick makes one. */
        void look() {
            placer.look(List.of(mock.player()), clock.addAndGet(PlacedNotesTuning.DEFAULT.lookTicks()));
        }

        Optional<PlacedNotesData.Place> place(PlacedNote note) {
            return PlacedNotesData.placeOf(level.getServer(), charter, note);
        }

        /**
         * Whether a Mole with its corner at {@code at} stands on some of the hall's ground, or in the rock under it.
         */
        boolean isOverHall(BlockPos at) {
            return at.getY() > middle.getY() - 16
                    && Math.abs(at.getX() + 0.5 - middle.getX()) <= HALL + 1.5
                    && Math.abs(at.getZ() + 0.5 - middle.getZ()) <= HALL + 1.5;
        }

        /** Whether it is there and the placer knows what everybody has explored. */
        static boolean isReady(Scene[] scene) {
            return scene[0] != null && scene[0].placer().isReady();
        }

        BlockPos at(PlacedNote note) {
            return place(note).orElseThrow().sheet().at().pos();
        }
    }

    /** Runs {@code body} with a hall for {@code note} in the slot {@code slot}, in {@code room}, once it is there. */
    private static void inHall(
            GameTestHelper helper, int slot, PlacedNote note, BlockState room, Consumer<Scene> body) {
        inHall(helper, new BlockPos(AT_X + slot * APART, 0, AT_Z), note, room, body);
    }

    private static void inHall(
            GameTestHelper helper, BlockPos column, PlacedNote note, BlockState room, Consumer<Scene> body) {
        ServerLevel level = helper.getLevel();
        FarChunks.whenBlocksLoaded(helper, hallChunks(level, column), () -> {
            BlockPos middle = cut(level, column, note, room);
            MockPlayer mock = waiting(helper, level, "Reader", Vec3.atBottomCenterOf(middle.above(OVER)));
            CharterId charter = TestCharters.found(helper, level.getServer(), mock.player());
            body.accept(new Scene(level, middle, mock, charter, new NotePlacer(level), new AtomicInteger()));
        });
    }

    /** The chunks of the hall at {@code column} and of the rock round it. */
    private static List<FarChunks.At> hallChunks(ServerLevel level, BlockPos column) {
        return FarChunks.overBlocks(
                level,
                column.getX() - ROCK - 6,
                column.getZ() - ROCK - 6,
                column.getX() + ROCK + 6,
                column.getZ() + ROCK + 6);
    }

    /** A player in survival at {@code at}, in chunks the test holds. */
    private static MockPlayer waiting(GameTestHelper helper, ServerLevel level, String name, Vec3 at) {
        MockPlayer mock = MockPlayers.join(helper, name);
        // arrived-ok: a server GameTest's mock, sent into chunks the test holds
        mock.teleportTo(level, at, 0f, 0f);
        mock.player().setGameMode(GameType.SURVIVAL);
        // They wait in the rock, which would choke them.
        mock.player().setPermanentlyInvulnerable(true);
        return mock;
    }

    /** A hall of {@code room} in whole rock, its floor's middle returned. */
    private static BlockPos cut(ServerLevel level, BlockPos column, PlacedNote note, BlockState room) {
        Zones.Span rows = note.rows(TestLayers.band(level, note.layer()));
        BlockPos middle = column.atY(rows.high() - OVER - 6);
        BlockState rock = LayerBlocks.groundOf(level, middle.getY()).defaultBlockState();
        RoomCarver.carve(level, middle.offset(-ROCK, -16, -ROCK), middle.offset(ROCK, OVER + 4, ROCK), rock);
        RoomCarver.carve(level, middle.offset(-HALL, 0, -HALL), middle.offset(HALL, HIGH - 1, HALL), room);
        return middle;
    }

    /** Looks every tick until {@code until}, at most {@link #LOOKS} times, then goes on with {@code then}. */
    private static void lookUntil(GameTestHelper helper, Scene[] scene, PlacedNote note, Consumer<Scene> then) {
        int[] looked = {0};
        boolean[] done = {false};
        TestTicks.each(helper, () -> {
            if (!Scene.isReady(scene) || done[0]) {
                return;
            }
            scene[0].look();
            if (scene[0].place(note).isPresent()) {
                done[0] = true;
                then.accept(scene[0]);
            } else if (++looked[0] > LOOKS) {
                throw failure(helper, "no %s after %s looks", note, LOOKS);
            }
        });
    }

    /** Looks {@link #LOOKS} times and holds that {@code note} is never set there, though it is looked for. */
    private static void neverSet(GameTestHelper helper, Scene[] scene, PlacedNote note, String why) {
        neverSet(helper, scene, note, why, () -> true);
    }

    /**
     * As above, then runs {@code clear} once, which takes away what stood in its way: from then on it has to be set.
     * {@code clear} answers true where nothing could, and the test is over.
     */
    private static void neverSet(
            GameTestHelper helper, Scene[] scene, PlacedNote note, String why, BooleanSupplier clear) {
        int[] looked = {0};
        boolean[] cleared = {false};
        TestTicks.each(helper, () -> {
            if (!Scene.isReady(scene)) {
                return;
            }
            for (int look = 0; look < 4; look++) {
                scene[0].look();
            }
            Optional<BlockPos> at =
                    scene[0].place(note).map(place -> place.sheet().at().pos());
            looked[0] += 4;
            if (cleared[0]) {
                expect(helper, at.isPresent() || looked[0] < 3 * LOOKS, "%s no more, and it is not set", why);
                if (at.isPresent()) {
                    helper.succeed();
                }
                return;
            }
            // The Mole goes elsewhere then, into ground that is no part of the test.
            boolean elsewhere = note == PlacedNote.MOLE && at.isPresent() && !scene[0].isOverHall(at.get());
            expect(helper, at.isEmpty() || elsewhere, "%s: it is set at %s", why, at);
            if (looked[0] > LOOKS || elsewhere) {
                int searches = scene[0].placer().searches();
                boolean enough = searches >= PlacedNotesTuning.DEFAULT.eagerLooks();
                expect(helper, elsewhere || enough, "it was looked for %s times", searches);
                cleared[0] = true;
                if (clear.getAsBoolean()) {
                    helper.succeed();
                }
            }
        });
    }

    private static BlockState air() {
        return Blocks.AIR.defaultBlockState();
    }

    private static BlockState water() {
        return Blocks.WATER.defaultBlockState();
    }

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

    private static List<BlockPos> hallCells(BlockPos middle) {
        return hallCells(middle, 2);
    }

    private static List<BlockPos> hallCells(BlockPos middle, int rows) {
        return BlockPos.betweenClosedStream(middle.offset(-HALL, 0, -HALL), middle.offset(HALL, rows - 1, HALL))
                .map(BlockPos::immutable)
                .toList();
    }

    /** Somebody else in play has walked all of it. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void noneComesWhereSomebodyHasBeen(GameTestHelper helper) {
        Scene[] scene = {null};
        inHall(helper, 3, PlacedNote.MEMO, air(), made -> {
            MockPlayer other = MockPlayers.join(helper, "Walker");
            // arrived-ok: as in inHall
            other.teleportTo(made.level(), Vec3.atBottomCenterOf(made.middle().above(OVER)), 0f, 0f);
            helper.runAfterDelay(20, () -> {
                ExploredProbe.dug(other.player(), hallCells(made.middle()));
                scene[0] = made;
            });
        });
        neverSet(helper, scene, PlacedNote.MEMO, "somebody walked there", () -> {
            // 400 looks that never find a place are not all made: seldom, once it has been looked for in vain a while.
            int searches = scene[0].placer().searches();
            expect(
                    helper,
                    searches <= PlacedNotesTuning.DEFAULT.eagerLooks() + 40,
                    "it was looked for %s times",
                    searches);
            return true;
        });
    }

    /** The crew's own scanner has shown it: that puts it off for a while, or they would never get one. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void groundThatWasOnlyScannedWillDoAfterAWhile(GameTestHelper helper) {
        Scene[] scene = {null};
        int[] looks = {0};
        inHall(
                helper,
                4,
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
        inHall(helper, 5, PlacedNote.MEMO, air(), made -> {
            ExploredProbe map = ExploredProbe.empty(made.level());
            hallCells(made.middle()).forEach(at -> map.stoodIn(at, 0));
            Path file = mapOf(helper, UUID.randomUUID());
            try {
                map.write(file);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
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
        inHall(helper, 26, PlacedNote.MEMO, air(), there -> made[0] = there);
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
        BlockPos column = IntStream.range(14, 18)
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
        inHall(helper, 6, PlacedNote.MEMO, air(), made -> {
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

    /** The file of {@code id}'s map, gone again after the test. */
    private static Path mapOf(GameTestHelper helper, UUID id) {
        Path folder =
                helper.getLevel().getServer().getWorldPath(LevelResource.ROOT).resolve("deepcharter/explored");
        Path file = folder.resolve(id + ".dat");
        try {
            Files.createDirectories(folder);
            Files.deleteIfExists(folder.resolve(id + ".dat_old"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        TestCleanups.onFinish(helper, () -> {
            try {
                Files.deleteIfExists(file);
                Files.deleteIfExists(folder.resolve(id + ".dat_damaged"));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        return file;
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

    /** Pods stand all over the one place there is; then they are gone. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void noneComesWhereAPodStands(GameTestHelper helper) {
        noneComesWhereAPodStands(helper, 22, PlacedNote.MEMO, air(), 10, 3, 3);
    }

    /** Nor does the Mole, whose cells nothing can break. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void halsMoleIsNeverSetOverAPod(GameTestHelper helper) {
        noneComesWhereAPodStands(helper, 27, PlacedNote.MOLE, water(), 13, 5, 4);
    }

    /** In a hall {@code far} blocks long and {@code wide} to each side, with a pod every {@code apart} blocks. */
    private static void noneComesWhereAPodStands(
            GameTestHelper helper, int slot, PlacedNote note, BlockState in, int far, int wide, int apart) {
        Scene[] room = {null};
        Scene[] scene = {null};
        List<PodEntity> pods = new ArrayList<>();
        inHall(helper, slot, note, in, made -> {
            BlockState rock = made.level().getBlockState(made.middle().below());
            // No cave under it either.
            RoomCarver.carve(
                    made.level(),
                    made.middle().offset(-ROCK, -70, -ROCK),
                    made.middle().offset(ROCK, -17, ROCK),
                    rock);
            for (BlockPos at : hallCells(made.middle(), HIGH)) {
                int dx = at.getX() - made.middle().getX();
                int dz = at.getZ() - made.middle().getZ();
                if (dx < -2 || dx > far || Math.abs(dz) > wide) {
                    made.level().setBlock(at, rock, Block.UPDATE_CLIENTS);
                }
            }
            room[0] = made;
        });
        TestTicks.each(helper, () -> {
            // Not before the first look: at this depth a parked pod does not last.
            if (scene[0] != null || !Scene.isReady(room)) {
                return;
            }
            Scene made = room[0];
            for (int dx = far + 1; dx >= -apart; dx -= apart) {
                for (int dz = -apart; dz <= apart; dz += apart) {
                    PodEntity pod =
                            hoveringPod(helper, made.level(), made.middle().offset(dx, 0, dz));
                    made.level().addFreshEntity(pod);
                    pods.add(pod);
                }
            }
            scene[0] = made;
        });
        neverSet(helper, scene, note, "a pod stands there", () -> {
            pods.forEach(PodEntity::discard);
            return false;
        });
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

    /** Nothing hunts by MOLE-0117: limpets come for a pod there only when it is gone. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void limpetsKeepOffHalsMole(GameTestHelper helper) {
        Scene[] scene = {null};
        inHall(helper, 24, PlacedNote.MOLE, water(), made -> scene[0] = made);
        lookUntil(helper, scene, PlacedNote.MOLE, there -> {
            ServerLevel level = there.level();
            PodEntity pod = locating(helper, there, there.mock(), there.middle().above(2), 1);
            AABB hall = new AABB(there.middle()).inflate(HALL + 2);
            Runnable send = () -> {
                for (int each = 0; each < 20; each++) {
                    Limpets.send(level, pod, RandomSource.create(each));
                }
            };
            TestCleanups.onFinish(
                    helper,
                    () -> level.getEntities(CreatureRegistry.LIMPET, hall, limpet -> true)
                            .forEach(Limpet::discard));
            // The entities of the hall's chunks are there from the tick on in which they tick.
            helper.startSequence()
                    .thenIdle(5)
                    .thenExecute(send)
                    .thenIdle(2)
                    .thenExecute(() -> expect(
                            helper,
                            level.getEntities(CreatureRegistry.LIMPET, hall, limpet -> true)
                                    .isEmpty(),
                            "one comes by the Mole"))
                    .thenExecute(
                            () -> WorldData.with(level.getServer(), PlacedNotesData.TYPE, new PlacedNotesData(), send))
                    .thenIdle(2)
                    .thenExecute(() -> expect(
                            helper,
                            !level.getEntities(CreatureRegistry.LIMPET, hall, limpet -> true)
                                    .isEmpty(),
                            "and without it, one does"))
                    .thenSucceed();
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
            try {
                map.write(mapOf(helper, UUID.randomUUID()));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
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

    /** Whether {@code chunk} is the north-western one of a clearing of the Singing Halls. */
    private static boolean isClearingCorner(ServerLevel level, ChunkPos chunk) {
        return CrystalSpireFeature.clearing(level.getSeed(), chunk)
                && CrystalSpireFeature.clearing(level.getSeed(), new ChunkPos(chunk.x() + 1, chunk.z() + 1));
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

    /** MOLE-0117 whole on the floor, one lamp lit; its log opens from any side. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void halsMoleLiesInTheDarkWithItsLogInIt(GameTestHelper helper) {
        Scene[] scene = {null};
        inHall(helper, 11, PlacedNote.MOLE, water(), made -> scene[0] = made);
        lookUntil(helper, scene, PlacedNote.MOLE, there -> {
            BlockPos corner = there.at(PlacedNote.MOLE);
            List<BlockPos> cells = BlockPos.betweenClosedStream(
                            there.middle().offset(-HALL, 0, -HALL),
                            there.middle().offset(HALL, HIGH, HALL))
                    .filter(at -> there.level().getBlockState(at).is(LayerBlocks.MOLE_0117))
                    .map(BlockPos::immutable)
                    .toList();
            expect(helper, cells.size() == 12 && cells.contains(corner), "twelve cells, not %s", cells);
            for (BlockPos at : cells) {
                BlockState state = there.level().getBlockState(at);
                expect(helper, state.getFluidState().isSource(), "water stands in it: %s", state);
                expect(helper, state.getDestroySpeed(there.level(), at) < 0, "nothing breaks it: %s", state);
            }
            List<Integer> lit = cells.stream()
                    .map(at -> there.level().getBlockState(at).getLightEmission())
                    .filter(light -> light > 0)
                    .toList();
            expect(helper, lit.size() == 1 && lit.getFirst() < 10, "one small lamp burns on it, not %s", lit);
            // A way round it on every side, for a pod too.
            for (BlockPos at : BlockPos.betweenClosed(corner.offset(-2, 1, -2), corner.offset(3, 3, 3))) {
                expect(
                        helper,
                        cells.contains(at) || there.level().getBlockState(at).is(Blocks.WATER),
                        "nobody is shut in beside it: %s at %s",
                        there.level().getBlockState(at),
                        at);
            }
            // Dug away from the side and from below, it hangs there and closes nothing.
            BlockPos.betweenClosed(corner.offset(-4, -4, -1), corner.offset(4, -1, 2))
                    .forEach(at -> there.level().setBlock(at, air(), Block.UPDATE_CLIENTS));
            for (BlockPos at : cells) {
                expect(helper, there.level().getBlockState(at).is(LayerBlocks.MOLE_0117), "%s has come down", at);
            }
            MockPlayer mock = there.mock();
            // arrived-ok: as in inHall
            mock.teleportTo(there.level(), Vec3.atBottomCenterOf(corner.offset(-3, 0, 0)), 0f, 0f);
            BlockPos last = cells.getLast();
            mock.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
            InteractionResult towed = there.level()
                    .getBlockState(last)
                    .useItemOn(
                            mock.player().getMainHandItem(),
                            there.level(),
                            mock.player(),
                            InteractionHand.MAIN_HAND,
                            new BlockHitResult(Vec3.atCenterOf(last), Direction.UP, last, false));
            expect(helper, towed.consumesAction(), "a tow cable takes no hold: %s", towed);
            expect(
                    helper,
                    Notes.foundFor(there.level().getServer(), mock.player().getUUID())
                            .isEmpty(),
                    "and does not open the log");
            openLog(helper, there, last);
            helper.succeed();
        });
    }

    private static void openLog(GameTestHelper helper, Scene scene, BlockPos side) {
        scene.level()
                .getBlockState(side)
                .useWithoutItem(
                        scene.level(),
                        scene.mock().player(),
                        new BlockHitResult(Vec3.atCenterOf(side), Direction.UP, side, false));
        expect(
                helper,
                Notes.foundFor(scene.level().getServer(), scene.mock().player().getUUID())
                        .equals(List.of(Notes.id(18))),
                "its log is filed");
    }

    /**
     * The Mole's radio, by a clock of the test's own: three rounds a minute apart while somebody is near, silence for
     * five minutes, whoever leaves and comes back, then again; and none once its log is filed.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void halsRadioComesInRoundsUntilHisLogIsFiled(GameTestHelper helper) {
        PlacedNotesTuning tuning = PlacedNotesTuning.DEFAULT;
        Scene[] scene = {null};
        inHall(helper, 18, PlacedNote.MOLE, water(), made -> scene[0] = made);
        lookUntil(helper, scene, PlacedNote.MOLE, there -> {
            MockPlayer mock = there.mock();
            BlockPos corner = there.at(PlacedNote.MOLE);
            Vec3 by = Vec3.atBottomCenterOf(corner.offset(-3, 0, 0));
            Vec3 aStepOut = by.add(0, tuning.hearBlocks() + 4, 0);
            Vec3 away = by.add(0, tuning.hearLeaves() + 8, 0);
            // The look in which they meet the Mole does nothing else.
            mock.player().snapTo(by);
            there.look();
            // A placer that has heard of nobody yet: who came down here was near already.
            NotePlacer placer = new NotePlacer(there.level());
            mock.announceChannel(MoleRadioPayload.TYPE);
            GameTestSequence steps = helper.startSequence();
            Rounds rounds = new Rounds(helper, there, placer, steps);
            int minute = tuning.hearRound();
            int silence = tuning.hearAgain();

            rounds.at(away, 0, 0, "out of its reach");
            rounds.at(by, 100, 1, "as they come near");
            rounds.at(by, 100 + minute - 1, 1, "within the minute");
            rounds.at(by, 100 + minute, 2, "after a minute");
            rounds.at(by, 100 + 2L * minute, 3, "after another");
            long last = 100 + 2L * minute;
            rounds.at(by, last + minute, 3, "three are all of one visit");
            rounds.at(by, last + silence - 1, 3, "in the five minutes");
            rounds.at(by, last + silence, 4, "after them");

            long cut = last + silence;
            rounds.at(aStepOut, cut + 10, 4, "a step out of its reach");
            rounds.at(by, cut + minute, 5, "costs them no round");

            cut += minute;
            rounds.at(away, cut + 20, 5, "they leave");
            rounds.at(by, cut + 40, 5, "and are back at once");
            rounds.at(by, cut + minute, 5, "the visit was over");
            rounds.at(by, cut + silence, 6, "a new one after the five minutes");

            steps.thenExecute(() -> openLog(helper, there, corner));
            rounds.at(by, cut + silence + 60, 6, "filed in the middle of a round");
            rounds.at(by, cut + silence + minute, 6, "no second round after that");
            rounds.at(by, cut + 2L * silence, 6, "nor another visit");
            steps.thenSucceed();
        });
    }

    /** One look at a time of the test's own, and how many rounds the crew has heard by then. */
    private record Rounds(GameTestHelper helper, Scene scene, NotePlacer placer, GameTestSequence steps) {
        void at(Vec3 place, long now, int heard, String when) {
            steps.thenExecute(() -> {
                        scene.mock().player().snapTo(place);
                        placer.look(List.of(scene.mock().player()), now);
                    })
                    .thenIdle(3) // tick-wait: the mock reads what it was sent on its own tick
                    .thenExecute(() -> {
                        int rounds = crackles(scene.mock());
                        expect(helper, rounds == heard, "%s: %s rounds, not %s", when, rounds, heard);
                    });
        }
    }

    private static int crackles(MockPlayer mock) {
        return mock.payloadsOf(MoleRadioPayload.class).size();
    }

    /**
     * The wreck locator names MOLE-0117 from Hal's last message until his log is filed, each crew for itself, also one
     * that is served by the Mole of another. It is called neither unowned nor anybody's, and a nearer wreck comes
     * first.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aWreckLocatorNamesHalsMoleWhileItsCrewLooksForIt(GameTestHelper helper) {
        Scene[] scene = {null};
        MockPlayer[] second = {null};
        CharterId[] other = {null};
        inHall(helper, 19, PlacedNote.MOLE, water(), made -> scene[0] = made);
        lookUntil(helper, scene, PlacedNote.MOLE, there -> {
            ServerLevel level = there.level();
            MinecraftServer server = level.getServer();
            BlockPos mole = there.at(PlacedNote.MOLE);
            Vec3 by = Vec3.atBottomCenterOf(mole.offset(-3, 1, 0));
            second[0] = waiting(helper, level, "Second", by);
            other[0] = TestCharters.found(helper, server, second[0].player());
        });
        TestTicks.each(helper, () -> {
            // The second crew's maps have to be read too: until then the placer looks for nothing.
            if (second[0] == null || !Scene.isReady(scene)) {
                return;
            }
            theSecondCrewIsServedAndBothAreLed(helper, scene[0], second[0], other[0]);
            helper.succeed();
        });
    }

    private static void theSecondCrewIsServedAndBothAreLed(
            GameTestHelper helper, Scene there, MockPlayer second, CharterId other) {
        ServerLevel level = there.level();
        MinecraftServer server = level.getServer();
        BlockPos mole = there.at(PlacedNote.MOLE);
        for (int look = 0; look < 4; look++) {
            there.placer().look(List.of(second.player()), level.getGameTime());
        }
        expect(
                helper,
                PlacedNotesData.placeOf(server, other, PlacedNote.MOLE)
                        .map(place -> place.sheet().at().pos())
                        .equals(Optional.of(mole)),
                "one Mole serves both crews");

        // A crew in Black Water has had the message: here nobody has yet.
        WorldData.with(server, TransmissionData.TYPE, new TransmissionData(), () -> {
            PodEntity ours = locating(helper, there, there.mock(), mole.offset(-6, 2, 0), 1);
            PodEntity theirs = locating(helper, there, second, mole.offset(0, 2, -6), 2);
            expectNoMole(helper, ours, "before Hal's last message");
            Transmissions.fire(server, there.charter(), T27);
            expectMole(helper, ours, mole);
            expectNoMole(helper, theirs, "the other crew has not had the message");
            Transmissions.fire(server, other, T27);
            expectMole(helper, theirs, mole);

            wreck(helper, there, mole.offset(-14, 2, 0));
            expectMole(helper, ours, mole);
            wreck(helper, there, mole.offset(-9, 2, 0));
            WreckLocator.Reading nearer = WreckLocator.locate(level, ours);
            expect(
                    helper,
                    nearer.whose() == WreckLocator.Whose.OWN && nearer.dx() == -3,
                    "their own wreck, nearer, comes first: %s",
                    nearer);

            Notes.fileFor(server, there.charter(), Notes.id(18));
            WreckLocator.Reading after = WreckLocator.locate(level, ours);
            expect(
                    helper,
                    after.whose() == WreckLocator.Whose.OWN,
                    "with his log filed only the wreck is left: %s",
                    after);
            expectMole(helper, theirs, mole);
        });
    }

    /** A pod that does not fall, at {@code at}, not yet in the level; gone after the test. */
    private static PodEntity hoveringPod(GameTestHelper helper, ServerLevel level, BlockPos at) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(Vec3.atBottomCenterOf(at));
        pod.setNoGravity(true);
        TestCleanups.onFinish(helper, pod::discard);
        return pod;
    }

    private static PodEntity locating(GameTestHelper helper, Scene scene, MockPlayer owner, BlockPos at, int tier) {
        PodEntity pod = hoveringPod(helper, scene.level(), at);
        scene.level().addFreshEntity(pod);
        ScannerPods.fit(scene.level().getServer(), owner.player(), pod, ComponentTrack.LOCATOR, tier);
        return pod;
    }

    /** A wreck of the first crew's. */
    private static void wreck(GameTestHelper helper, Scene scene, BlockPos at) {
        PodEntity pod = hoveringPod(helper, scene.level(), at);
        PodComponents.register(pod, scene.charter());
        pod.setHull(0f);
        scene.level().addFreshEntity(pod);
    }

    private static void expectMole(GameTestHelper helper, PodEntity pod, BlockPos mole) {
        WreckLocator.Reading reading = WreckLocator.locate((ServerLevel) pod.level(), pod);
        BlockPos to = mole.subtract(pod.blockPosition());
        expect(
                helper,
                reading.whose() == WreckLocator.Whose.MOLE_0117
                        && new BlockPos(reading.dx(), reading.dy(), reading.dz()).equals(to),
                "it names MOLE-0117 at %s: %s",
                to,
                reading);
        expect(helper, reading.chassis().isEmpty() && reading.hold().isEmpty(), "and says no more of it: %s", reading);
    }

    private static void expectNoMole(GameTestHelper helper, PodEntity pod, String when) {
        WreckLocator.Reading reading = WreckLocator.locate((ServerLevel) pod.level(), pod);
        expect(helper, reading.whose() != WreckLocator.Whose.MOLE_0117, "%s: %s", when, reading);
    }

    /** Shafts four blocks apart under the whole hall, each deeper than the rock that is asked for: nowhere is left. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void halsMoleIsNeverSetOverAShaft(GameTestHelper helper) {
        Scene[] scene = {null};
        inHall(helper, 12, PlacedNote.MOLE, water(), made -> {
            for (int dx = -HALL; dx <= HALL; dx += 4) {
                for (int dz = -HALL; dz <= HALL; dz += 4) {
                    // Closed over by a block, as a drift is that nobody sees from the hall.
                    BlockPos.betweenClosed(
                                    made.middle().offset(dx, -5, dz),
                                    made.middle().offset(dx, -3, dz))
                            .forEach(at -> made.level().setBlock(at, water(), Block.UPDATE_CLIENTS));
                }
            }
            scene[0] = made;
        });
        neverSet(helper, scene, PlacedNote.MOLE, "it would close a shaft");
    }

    /** Deeper down than the ground is read, by the map of whoever was there. */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void halsMoleIsNeverSetOverADriftFarBelow(GameTestHelper helper) {
        Scene[] scene = {null};
        inHall(
                helper,
                13,
                PlacedNote.MOLE,
                water(),
                made -> helper.runAfterDelay(20, () -> {
                    ExploredProbe.dug(
                            made.mock().player(),
                            BlockPos.betweenClosedStream(
                                            made.middle().offset(-HALL, -12, -HALL),
                                            made.middle().offset(HALL, -12, HALL))
                                    .map(BlockPos::immutable)
                                    .toList());
                    scene[0] = made;
                }));
        neverSet(helper, scene, PlacedNote.MOLE, "somebody has been under it");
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
