package io.github.pkeppeler.deepcharter.test.support;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.handbook.placed.NotePlacer;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNote;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNotesData;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNotesTuning;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.CrystalSpireFeature;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

/**
 * What the tests of the placed Notes (#2760, ADR 0326) share: a hall of its own cut in the rock of a Note's zone for
 * each, with somebody in the rock over it, as in a bore that comes down on it; and looks for a place there.
 */
public final class NoteHall {
    /** Where the halls are, a row along x, each {@link #APART} from the next. */
    public static final int AT_X = 120_008;

    public static final int AT_Z = 60_008;
    public static final int APART = 320;
    /** Blocks from a hall's middle to its walls, and to the end of the rock made round it. */
    public static final int HALL = 16;

    private static final int ROCK = 26;
    public static final int HIGH = 9;
    /** Rows over the floor at which the crew waits, in the rock. */
    public static final int OVER = 22;

    public static final int LOOKS = 400;

    private NoteHall() {}

    /** A hall and the one who is over it. */
    public record Scene(
            ServerLevel level,
            BlockPos middle,
            MockPlayer mock,
            CharterId charter,
            NotePlacer placer,
            AtomicInteger clock) {
        /** A look at the game's own pace, however often a tick makes one. */
        public void look() {
            placer.look(List.of(mock.player()), clock.addAndGet(PlacedNotesTuning.DEFAULT.lookTicks()));
        }

        public Optional<PlacedNotesData.Place> place(PlacedNote note) {
            return PlacedNotesData.placeOf(level.getServer(), charter, note);
        }

        /** The same with a placer that has looked for nothing yet. */
        public Scene anew() {
            return new Scene(level, middle, mock, charter, new NotePlacer(level), new AtomicInteger());
        }

        /**
         * Whether it is there, the placer knows what everybody has explored, and the entities of its chunks have been
         * loaded. Before that the placer takes no place, and does not find whoever the test puts there.
         */
        public static boolean isReady(Scene[] scene) {
            return scene[0] != null && scene[0].placer().isReady() && scene[0].hasItsEntities();
        }

        private boolean hasItsEntities() {
            return ChunkPos.rangeClosed(
                            ChunkPos.containing(middle.offset(-HALL, 0, -HALL)),
                            ChunkPos.containing(middle.offset(HALL, 0, HALL)))
                    .allMatch(chunk -> level.areEntitiesLoaded(chunk.pack()));
        }

        public BlockPos at(PlacedNote note) {
            return place(note).orElseThrow().sheet().at().pos();
        }
    }

    /** Runs {@code body} with a hall for {@code note} in the slot {@code slot}, in {@code room}, once it is there. */
    public static void inHall(GameTestHelper helper, int slot, PlacedNote note, BlockState room, Consumer<Scene> body) {
        inHall(helper, new BlockPos(AT_X + slot * APART, 0, AT_Z), note, room, body);
    }

    public static void inHall(
            GameTestHelper helper, BlockPos column, PlacedNote note, BlockState room, Consumer<Scene> body) {
        ServerLevel level = helper.getLevel();
        FarChunks.whenBlocksLoaded(helper, hallChunks(level, column), TestSites.attributed(() -> {
            BlockPos middle = cut(level, column, note, room);
            MockPlayer mock = waiting(helper, level, "Reader", Vec3.atBottomCenterOf(middle.above(OVER)));
            CharterId charter = TestCharters.found(helper, level.getServer(), mock.player());
            body.accept(new Scene(level, middle, mock, charter, new NotePlacer(level), new AtomicInteger()));
        }));
    }

    /** The chunks of the hall at {@code column} and of the rock round it. */
    public static List<FarChunks.At> hallChunks(ServerLevel level, BlockPos column) {
        return FarChunks.overBlocks(
                level,
                column.getX() - ROCK - 6,
                column.getZ() - ROCK - 6,
                column.getX() + ROCK + 6,
                column.getZ() + ROCK + 6);
    }

    /** A player in survival at {@code at}, in chunks the test holds. */
    public static MockPlayer waiting(GameTestHelper helper, ServerLevel level, String name, Vec3 at) {
        MockPlayer mock = MockPlayers.join(helper, name);
        // arrived-ok: a server GameTest's mock, sent into chunks the test holds
        mock.teleportTo(level, at, 0f, 0f);
        mock.player().setGameMode(GameType.SURVIVAL);
        // They wait in the rock, which would choke them.
        mock.player().setPermanentlyInvulnerable(true);
        return mock;
    }

    /** A hall of {@code room} in whole rock, its floor's middle returned. */
    public static BlockPos cut(ServerLevel level, BlockPos column, PlacedNote note, BlockState room) {
        Zones.Span rows = note.rows(TestLayers.band(level, note.layer()));
        BlockPos middle = column.atY(rows.high() - OVER - 6);
        BlockState rock = LayerBlocks.groundOf(level, middle.getY()).defaultBlockState();
        RoomCarver.carve(level, middle.offset(-ROCK, -16, -ROCK), middle.offset(ROCK, OVER + 4, ROCK), rock);
        RoomCarver.carve(level, middle.offset(-HALL, 0, -HALL), middle.offset(HALL, HIGH - 1, HALL), room);
        return middle;
    }

    /** Fills what caves there are under a hall, and returns the rock round it. */
    public static BlockState fillUnder(Scene made) {
        BlockState rock = made.level().getBlockState(made.middle().below());
        RoomCarver.carve(
                made.level(),
                made.middle().offset(-ROCK, -70, -ROCK),
                made.middle().offset(ROCK, -17, ROCK),
                rock);
        return rock;
    }

    public static List<BlockPos> hallCells(BlockPos middle) {
        return hallCells(middle, 2);
    }

    public static List<BlockPos> hallCells(BlockPos middle, int rows) {
        return BlockPos.betweenClosedStream(middle.offset(-HALL, 0, -HALL), middle.offset(HALL, rows - 1, HALL))
                .map(BlockPos::immutable)
                .toList();
    }

    /** Looks every tick until {@code until}, at most {@link #LOOKS} times, then goes on with {@code then}. */
    public static void lookUntil(GameTestHelper helper, Scene[] scene, PlacedNote note, Consumer<Scene> then) {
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

    /**
     * Holds that {@code note} is never set there, though it is looked for again and again; the Mole as often as it is
     * looked for by the crew's way alone, for then it may come in ground that is no part of the test.
     */
    public static void neverSet(GameTestHelper helper, Scene[] scene, PlacedNote note, String why) {
        neverSet(helper, scene, note, why, () -> true);
    }

    /**
     * As above, then runs {@code clear} once, which takes away what stood in its way: for a crew that comes anew it has
     * to be set then. {@code clear} answers true where nothing could, and the test is over.
     */
    public static void neverSet(
            GameTestHelper helper, Scene[] scene, PlacedNote note, String why, BooleanSupplier clear) {
        PlacedNotesTuning tuning = PlacedNotesTuning.DEFAULT;
        int enough = note == PlacedNote.MOLE ? tuning.moleLooks() : tuning.eagerLooks();
        int[] looked = {0};
        boolean[] cleared = {false};
        TestTicks.each(helper, () -> {
            if (!Scene.isReady(scene)) {
                return;
            }
            NotePlacer placer = scene[0].placer();
            for (int look = 0; look < 4 && placer.searches() < enough; look++) {
                scene[0].look();
                looked[0]++;
            }
            Optional<BlockPos> at =
                    scene[0].place(note).map(place -> place.sheet().at().pos());
            boolean isOver = placer.searches() >= enough;
            if (cleared[0]) {
                expect(helper, at.isPresent() || !isOver, "%s no more, and it is not set", why);
                if (at.isPresent()) {
                    helper.succeed();
                }
                return;
            }
            expect(helper, at.isEmpty(), "%s: it is set at %s", why, at);
            expect(helper, isOver || looked[0] < LOOKS, "it was looked for %s times", placer.searches());
            if (isOver) {
                cleared[0] = true;
                if (clear.getAsBoolean()) {
                    helper.succeed();
                }
                scene[0] = scene[0].anew();
            }
        });
    }

    /**
     * In a hall {@code far} blocks long and {@code wide} to each side, with somebody every {@code apart} blocks, pods
     * in its far half and creatures in the near one: it is set in neither. With them gone it is.
     */
    public static void neverWhereSomebodyStands(
            GameTestHelper helper, int slot, PlacedNote note, int far, int wide, int apart) {
        Scene[] room = {null};
        inHall(helper, slot, note, note == PlacedNote.MOLE ? water() : air(), made -> {
            BlockState rock = fillUnder(made);
            for (BlockPos at : hallCells(made.middle(), HIGH)) {
                int dx = at.getX() - made.middle().getX();
                int dz = at.getZ() - made.middle().getZ();
                if (dx < -2 || dx > far || Math.abs(dz) > wide) {
                    made.level().setBlock(at, rock, Block.UPDATE_CLIENTS);
                }
            }
            room[0] = made;
        });
        neverSetBy(helper, room, note, made -> {
            List<Entity> bodies = new ArrayList<>();
            for (int dx = far + 1; dx >= -apart; dx -= apart) {
                for (int dz = -apart; dz <= apart; dz += apart) {
                    BlockPos at = made.middle().offset(dx, 0, dz);
                    bodies.add(
                            dx > far / 2 + 1 ? hoveringPod(helper, made.level(), at) : stand(helper, made.level(), at));
                }
            }
            return bodies;
        });
    }

    /** While {@code bodies} are in {@code room} it is not set; without them it is. */
    public static void neverSetBy(
            GameTestHelper helper, Scene[] room, PlacedNote note, Function<Scene, List<Entity>> bodies) {
        Scene[] scene = {null};
        List<Entity> there = new ArrayList<>();
        TestTicks.each(helper, () -> {
            // Not before the first look: at this depth a parked pod does not last.
            if (scene[0] != null || !Scene.isReady(room)) {
                return;
            }
            there.addAll(bodies.apply(room[0]));
            there.forEach(room[0].level()::addFreshEntity);
            scene[0] = room[0];
        });
        neverSet(helper, scene, note, "somebody is there", () -> {
            there.forEach(Entity::discard);
            return false;
        });
    }

    /** Somebody who is no pod, and stays where they are. */
    public static Entity stand(GameTestHelper helper, ServerLevel level, BlockPos at) {
        Entity stand = TestEntities.create(EntityTypes.ARMOR_STAND, level);
        stand.setPos(Vec3.atBottomCenterOf(at));
        stand.setNoGravity(true);
        TestCleanups.onFinish(helper, stand::discard);
        return stand;
    }

    /** A pod that does not fall, at {@code at}, not yet in the level; gone after the test. */
    public static PodEntity hoveringPod(GameTestHelper helper, ServerLevel level, BlockPos at) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(Vec3.atBottomCenterOf(at));
        pod.setNoGravity(true);
        TestCleanups.onFinish(helper, pod::discard);
        return pod;
    }

    /** The file of {@code id}'s map, gone again after the test. */
    public static Path mapOf(GameTestHelper helper, UUID id) {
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

    /** Puts the map of somebody who is offline on file, gone again after the test. */
    public static void writeOffline(GameTestHelper helper, ExploredProbe map) {
        try {
            map.write(mapOf(helper, UUID.randomUUID()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Whether {@code chunk} is the north-western one of a clearing of the Singing Halls. */
    public static boolean isClearingCorner(ServerLevel level, ChunkPos chunk) {
        return CrystalSpireFeature.clearing(level.getSeed(), chunk)
                && CrystalSpireFeature.clearing(level.getSeed(), new ChunkPos(chunk.x() + 1, chunk.z() + 1));
    }

    public static BlockState air() {
        return Blocks.AIR.defaultBlockState();
    }

    public static BlockState water() {
        return Blocks.WATER.defaultBlockState();
    }
}
