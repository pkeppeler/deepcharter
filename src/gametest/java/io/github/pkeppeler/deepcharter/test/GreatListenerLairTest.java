package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.boss.BossData;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerData;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerTuning;
import io.github.pkeppeler.deepcharter.creature.greatlistener.LairData;
import io.github.pkeppeler.deepcharter.creature.greatlistener.Lairs;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerItems;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.CrystalSpireFeature;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredMaps;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.LogCapture;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** The Great Listener's lair in the Singing Halls as they generate (#929): the floor laid over the wells. */
public class GreatListenerLairTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 6000;
    /** Blocks from the middle to the edge of the floor. */
    private static final int RADIUS = 20;
    /** The low corner chunks of the cells whose clearings are read, clear of LatticeTest's. */
    private static final int LAID_CELL = 78;

    private static final int SEEN_CELL = 102;
    /** Rows of rock past the Halls that are looked at. */
    private static final int ROOF = 20;

    private static final int BUILT_CELL = 174;

    private static final int SHAFT_CELL = 210;
    private static final int CHOSEN_CELL = 126;
    private static final int BORED_CELL = 234;
    private static final int WAITED_CELL = 270;
    private static final int LEFT_CELL = 150;
    private static final int NEAR_CELL = 330;
    private static final int NEAR_ROW = 342;

    /** Four feet and the Nervium stand on one piece of ground a person walks, over no well; and no rock is cut. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aFloorIsLaidOverTheWellsAndNothingIsCut(GameTestHelper helper) {
        whenThere(helper, LAID_CELL, corner -> {
            ServerLevel level = helper.getLevel();
            Map<BlockPos, BlockState> before = read(level, corner);
            LairData.Lair lair = Lairs.lay(level, corner)
                    .orElseThrow(() -> failure(helper, "the clearing at %s makes no lair", corner));
            BlockPos middle = lair.middle().pos();
            int laid = 0;
            for (Map.Entry<BlockPos, BlockState> cell : read(level, corner).entrySet()) {
                BlockState was = Objects.requireNonNull(before.get(cell.getKey()), "read twice alike");
                if (cell.getValue().equals(was)) {
                    continue;
                }
                boolean node = cell.getKey().equals(lair.nervium());
                expect(helper, isOpen(level, was, cell.getKey()), "%s was %s: only open cells", cell.getKey(), was);
                expect(helper, node || cell.getKey().getY() == middle.getY() - 1, "%s is no floor", cell.getKey());
                laid++;
            }
            expect(helper, laid > 100, "%s cells were laid", laid);
            expect(helper, level.getBlockState(lair.nervium()).is(LayerBlocks.NERVIUM_NODE), "the Nervium stands");
            Set<BlockPos> walked = walk(level, lair.nervium().relative(Direction.NORTH), middle);
            expect(helper, walked.size() > 400, "only %s cells to fight on", walked.size());
            for (BlockPos at : walked) {
                for (Direction way : Direction.Plane.HORIZONTAL) {
                    BlockPos step = at.relative(way);
                    if (Math.hypot(step.getX() - middle.getX(), step.getZ() - middle.getZ()) <= RADIUS) {
                        expect(helper, !fallsPast(level, step, middle.getY()), "a step off %s falls into a well", at);
                    }
                }
            }
            expect(helper, lair.feet().size() == 4, "%s feet", lair.feet().size());
            for (BlockPos foot : lair.feet()) {
                expect(helper, walked.contains(foot), "nobody walks to the foot at %s", foot);
            }
            helper.succeed();
        });
    }

    /** A pod bores down from the clearing's floor and its pilot leaves the game: their map alone keeps it open. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aRealBoreIsNeverShut(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos corner = corner(level, BORED_CELL);
        MockPlayer pilot = MockPlayers.join(helper, "LairPilot");
        AtomicReference<@Nullable PodEntity> bores = new AtomicReference<>();
        AtomicReference<Lairs.@Nullable Choice> choice = new AtomicReference<>();
        AtomicReference<BlockPos> floor = new AtomicReference<>(BlockPos.ZERO);
        List<ServerPlayer> crew = new ArrayList<>();
        LogCapture log = LogCapture.start("chunk " + corner + ": somebody has been under its floor");
        whenAllIsThere(helper, BORED_CELL, any -> {
            Map<BlockPos, BlockState> before = read(level, corner);
            BlockPos middle = Lairs.lay(level, corner)
                    .orElseThrow(() -> failure(helper, "the clearing at %s makes no lair", corner))
                    .middle()
                    .pos();
            putBack(level, before);
            BlockPos over = middle.offset(14, 0, 0);
            BlockPos.betweenClosed(over.offset(-3, -16, -3), over.offset(3, -2, 3))
                    .forEach(at -> level.setBlock(at, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL));
            BlockPos.betweenClosed(over.offset(-3, -1, -3), over.offset(3, 5, 3))
                    .forEach(at -> level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL));
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(Vec3.atBottomCenterOf(over.below()));
            level.addFreshEntity(pod);
            // arrived-ok: a server GameTest's mock, sent into chunks the test holds entity-ticking
            pilot.teleportTo(level, pod.position(), 0f, 0f);
            pilot.player().setGameMode(GameType.SURVIVAL);
            expect(helper, pilot.player().startRiding(pod), "the pilot boards");
            floor.set(over);
            bores.set(pod);
        });
        TestTicks.each(helper, () -> {
            PodEntity pod = bores.get();
            Lairs.Choice looks = choice.get();
            if (pod != null && looks == null) {
                pod.setFuel(100f);
                if (pod.onGround()) {
                    pilot.setInput(Inputs.SPRINT);
                }
                if (pod.getY() < floor.get().getY() - 12) {
                    pilot.leave();
                    pod.discard();
                    MockPlayer next = MockPlayers.join(helper, "LairNext");
                    // arrived-ok: as above
                    next.teleportTo(level, Vec3.atCenterOf(rockOver(helper, level, floor.get())), 0f, 0f);
                    crew.add(next.player());
                    choice.set(new Lairs.Choice(level));
                }
            } else if (looks != null) {
                expect(helper, looks.look(crew).isEmpty(), "it lays a floor over the bore at %s", floor.get());
                if (!log.infos().isEmpty()) {
                    helper.succeed();
                }
            }
        });
    }

    /** What one who is offline has done in a clearing, and how long it is left alone for that, in times of patience. */
    private record Past(String what, List<BlockPos> dug, List<BlockPos> been, List<BlockPos> seen, int waits) {
        /** Of a clearing that is never taken. */
        static final int NEVER = -1;
    }

    /**
     * A way that somebody has gone under its floor is never shut, whatever its shape, though they have long left: it is
     * in their map's file. One who walked on low ground in the hall bars it for good too. One who was only over the
     * ground there keeps it for a while, and one who only saw it keeps it no longer than to look for a better one.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aWayUnderItsFloorIsNeverShut(GameTestHelper helper) throws IOException {
        ServerLevel level = helper.getLevel();
        ChunkPos corner = corner(level, SHAFT_CELL);
        MockPlayer crew = MockPlayers.join(helper, "LairShafts");
        List<ServerPlayer> all = List.of(crew.player());
        Path folder = Files.createDirectories(
                level.getServer().getWorldPath(LevelResource.ROOT).resolve("deepcharter/explored"));
        Path file = folder.resolve(UUID.randomUUID() + ".dat");
        TestCleanups.onFinish(helper, () -> delete(file));
        Map<BlockPos, BlockState> before = new HashMap<>();
        ArrayDeque<Past> pasts = new ArrayDeque<>();
        AtomicReference<Lairs.@Nullable Choice> choice = new AtomicReference<>();
        AtomicReference<LogCapture> log = new AtomicReference<>();
        // Looks since it was first passed over: before that the maps of all who have played are read.
        int[] waited = new int[1];
        whenAllIsThere(helper, SHAFT_CELL, any -> {
            before.putAll(read(level, corner));
            BlockPos middle = Lairs.lay(level, corner)
                    .orElseThrow(() -> failure(helper, "the clearing at %s makes no lair", corner))
                    .middle()
                    .pos();
            List<BlockPos> laid = laid(level, middle, before).toList();
            putBack(level, before);
            BlockPos low = laid.stream()
                    .map(at -> at.below(2))
                    .filter(at -> isOpen(level, level.getBlockState(at), at)
                            && isOpen(level, level.getBlockState(at.above()), at.above())
                            && !isOpen(level, level.getBlockState(at.below()), at.below()))
                    .findFirst()
                    .orElseThrow(() -> failure(helper, "no low ground under the floor at %s", middle));
            crew.player().setGameMode(GameType.SURVIVAL);
            // arrived-ok: a server GameTest's mock, sent into chunks the test holds entity-ticking
            crew.teleportTo(level, Vec3.atCenterOf(rockOver(helper, level, middle)), 0f, 0f);
            pasts.addAll(pasts(middle));
            List<BlockPos> stood = List.of(low, low.above());
            pasts.addFirst(new Past("a walk on low ground", List.of(), stood, List.of(), Past.NEVER));
        });
        TestTicks.each(helper, () -> {
            if (pasts.isEmpty()) {
                return;
            }
            Past past = pasts.getFirst();
            Lairs.Choice looks = choice.get();
            if (looks == null) {
                past.dug().forEach(at -> level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL));
                write(level, file, past);
                looks = new Lairs.Choice(level);
                choice.set(looks);
                // By its chunk: another test beside this one looks for a lair too.
                log.set(LogCapture.start("chunk " + corner + ":"));
                waited[0] = 0;
            }
            waited[0] += log.get().infos().isEmpty() ? 0 : 1;
            Optional<ChunkPos> chosen = looks.look(all);
            List<String> why = log.get().infos();
            boolean never = why.stream().anyMatch(line -> line.contains("under its floor"));
            if (chosen.isEmpty() && !never) {
                return;
            }
            expect(helper, never == (past.waits() == Past.NEVER), "%s: %s", past.what(), why);
            if (never) {
                for (int look = 0; look < 200; look++) {
                    expect(helper, looks.look(all).isEmpty(), "%s: it is taken after all", past.what());
                }
            } else {
                expect(helper, chosen.equals(Optional.of(corner)), "%s: it takes %s", past.what(), chosen);
                int waits = waited[0] / GreatListenerTuning.DEFAULT.lair().patientLooks();
                expect(helper, waits == past.waits(), "%s: %s looks, %s", past.what(), waited[0], why);
                expect(helper, why.isEmpty() == past.what().equals("nobody"), "%s: %s", past.what(), why);
            }
            putBack(level, before);
            delete(file);
            choice.set(null);
            pasts.removeFirst();
            if (pasts.isEmpty()) {
                helper.succeed();
            }
        });
    }

    /** The shapes that a dug way may have, from the floor's row by the edge of the floor, and two that are none. */
    private static List<Past> pasts(BlockPos middle) {
        BlockPos top = middle.offset(14, -1, 0);
        List<Past> pasts = new ArrayList<>();
        dug(pasts, "a bore that moves over by a block", List.of(box(top, 1, 6, 1), box(top.offset(1, -5, 0), 1, 8, 1)));
        dug(pasts, "four down, then sideways", List.of(box(top, 3, 4, 3), box(top.offset(-9, -3, 0), 9, 3, 3)));
        dug(pasts, "two drifts", List.of(box(top.offset(-4, 0, 0), 8, 3, 3), box(top.offset(0, 0, -6), 3, 3, 6)));
        dug(pasts, "one that ends seven rows down", List.of(box(top, 3, 7, 3)));
        dug(pasts, "a trench", List.of(box(top.offset(0, 0, -12), 2, 3, 24)));
        List<BlockPos> hall = List.of(middle.above(8));
        pasts.add(new Past("one who has been in the hall", List.of(), hall, List.of(), 2));
        pasts.add(new Past("one who has only seen it", List.of(), List.of(), hall, 0));
        pasts.add(new Past("nobody", List.of(), List.of(), List.of(), 0));
        return pasts;
    }

    private static void dug(List<Past> pasts, String what, List<List<BlockPos>> boxes) {
        List<BlockPos> cells = boxes.stream().flatMap(List::stream).toList();
        pasts.add(new Past(what, cells, cells, List.of(), Past.NEVER));
    }

    /** The cells of a box {@code wide} by {@code deep} rows by {@code along}, down from {@code top}. */
    private static List<BlockPos> box(BlockPos top, int wide, int deep, int along) {
        return BlockPos.betweenClosedStream(top.below(deep - 1), top.offset(wide - 1, 0, along - 1))
                .map(BlockPos::immutable)
                .toList();
    }

    private static void write(ServerLevel level, Path file, Past past) {
        ExploredProbe map = ExploredProbe.empty(level);
        past.been().forEach(at -> map.stoodIn(at, 0));
        past.seen().forEach(at -> map.saw(at, ExploredProbe.lava(), 0));
        try {
            map.write(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void delete(Path file) {
        try {
            Files.deleteIfExists(file);
            Files.deleteIfExists(file.resolveSibling(file.getFileName() + "_old"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void putBack(ServerLevel level, Map<BlockPos, BlockState> before) {
        before.forEach((at, state) -> {
            if (!level.getBlockState(at).equals(state)) {
                level.setBlock(at, state, Block.UPDATE_ALL);
            }
        });
    }

    /**
     * The choice takes the clearing by a crew, but not while somebody stands in it, a pod is there, or, for a while,
     * once somebody has been there: where nothing else is in reach it is taken all the same in the end.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void theChoiceIsOfAClearingThatNobodyKnows(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos corner = corner(level, CHOSEN_CELL);
        BlockPos middle = middleOf(level, corner);
        MockPlayer crew = MockPlayers.join(helper, "LairCrew");
        List<ServerPlayer> all = List.of(crew.player());
        Lairs.Choice choice = new Lairs.Choice(level);
        AtomicReference<Vec3> there = new AtomicReference<>();
        boolean[] done = new boolean[1];
        int[] ticks = new int[2];
        MapsRead maps = new MapsRead();
        whenAllIsThere(helper, CHOSEN_CELL, any -> {
            Vec3 hidden = Vec3.atCenterOf(rockOver(helper, level, middle));
            crew.player().setGameMode(GameType.SURVIVAL);
            // It waits in there for longer than a suit lasts.
            crew.player().setPermanentlyInvulnerable(true);
            // arrived-ok: a server GameTest's mock, sent into chunks the test holds entity-ticking
            crew.teleportTo(level, hidden, 0f, 0f);
            there.set(hidden);
        });
        TestTicks.each(helper, () -> {
            Vec3 hidden = there.get();
            // The maps of all who have played on this server come first, one a look.
            if (hidden == null || done[0]) {
                return;
            }
            if (ticks[1] == 0) {
                boolean chosen =
                        ExploredMaps.readable(level.getServer(), crew.player().getUUID())
                                        .isPresent()
                                && ++ticks[0] > 0
                                && choice.look(all).equals(Optional.of(corner));
                if (!maps.await(helper, chosen, "the maps of all were not read, and the clearing not chosen")) {
                    return;
                }
            }
            // The world's own choice looks once in a while: long enough for it to have read as many maps, and to lay.
            if (++ticks[1] < (ticks[0] + 5) * GreatListenerTuning.DEFAULT.lair().lookTicks()) {
                return;
            }
            // Somebody who leaves in this very tick has their map read first, and no look answers meanwhile.
            if (!choice.look(all).equals(Optional.of(corner))) {
                return;
            }
            done[0] = true;
            Map<BlockPos, BlockState> untouched = read(level, corner);
            crew.teleportTo(level, Vec3.atCenterOf(middle), 0f, 0f);
            expect(helper, choice.look(all).isEmpty(), "not while somebody stands in it");
            crew.teleportTo(level, hidden, 0f, 0f);
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(Vec3.atCenterOf(middle.atY(halls(level).low() - 2)));
            level.addFreshEntity(pod);
            expect(helper, choice.look(all).isEmpty(), "not over a pod that hangs under the floor");
            pod.discard();
            expect(helper, choice.look(all).equals(Optional.of(corner)), "with the pod gone it may be");
            ExploredProbe.dug(crew.player(), List.of(middle));
            int looks = 0;
            while (choice.look(all).isEmpty() && looks < 1000) {
                looks++;
            }
            expect(helper, looks > 50, "somebody has been there: it is left alone for a while, not %s looks", looks);
            expect(helper, looks < 1000, "with nothing else in reach it is taken in the end");
            // Now nothing is asked of the maps any more, but that nobody went under the floor.
            LairData.Lair lair = Lairs.lay(level, corner).orElseThrow();
            BlockPos under = laid(level, lair.middle().pos(), untouched)
                    .findFirst()
                    .orElseThrow()
                    .below(3);
            putBack(level, untouched);
            expect(helper, choice.look(all).equals(Optional.of(corner)), "the floor is gone again, and it may be laid");
            ExploredProbe.dug(crew.player(), List.of(under));
            for (int look = 0; look < 200; look++) {
                expect(helper, choice.look(all).isEmpty(), "never over a way that somebody went: %s", under);
            }
            // Or another test's crew would have a lair laid under this one.
            expect(helper, LairData.isWanted(level.getServer()), "a level of the tests is no world to lay a lair in");
            helper.succeed();
        });
    }

    /** One block that somebody placed, and the clearing is left alone, untouched. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aClearingSomebodyBuiltInIsLeftAlone(GameTestHelper helper) {
        whenThere(helper, BUILT_CELL, corner -> {
            ServerLevel level = helper.getLevel();
            BlockPos over = new BlockPos(corner.getMinBlockX() + 8, 0, corner.getMinBlockZ() + 8);
            BlockPos plank = read(level, corner).entrySet().stream()
                    .filter(cell ->
                            cell.getKey().getX() == over.getX() && cell.getKey().getZ() == over.getZ())
                    .filter(cell ->
                            cell.getKey().getY() < middleRow(level) && isOpen(level, cell.getValue(), cell.getKey()))
                    .map(Map.Entry::getKey)
                    .filter(at -> !isOpen(level, level.getBlockState(at.below()), at.below()))
                    .max(Comparator.comparingInt(BlockPos::getY))
                    .orElseThrow(() -> failure(helper, "no floor at %s", over));
            level.setBlock(plank, Blocks.OAK_PLANKS.defaultBlockState(), Block.UPDATE_ALL);
            Map<BlockPos, BlockState> before = read(level, corner);
            expect(helper, Lairs.lay(level, corner).isEmpty(), "no lair over the plank at %s", plank);
            expect(helper, read(level, corner).equals(before), "nothing is touched");
            level.setBlock(plank, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            expect(helper, Lairs.lay(level, corner).isPresent(), "without the plank it makes one");
            helper.succeed();
        });
    }

    /**
     * Its floor does not come while somebody sees the place or a pod stands there; somebody behind rock is no bar, and
     * neither is a spectator.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void itComesOnlyWhereNobodySees(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        whenAllIsThere(helper, SEEN_CELL, corner -> {
            BlockPos middle = middleOf(level, corner);
            unbarred(helper, level, corner, "with nobody there it may come");
            MockPlayer watcher = MockPlayers.join(helper, "LairWatcher");
            // arrived-ok: a server GameTest's mock, sent into chunks the test holds entity-ticking
            watcher.teleportTo(level, Vec3.atCenterOf(middle), 0f, 0f);
            watcher.player().setGameMode(GameType.SURVIVAL);
            expect(helper, Lairs.barred(level, corner).isPresent(), "not before the eyes of somebody in the hall");
            watcher.player().setGameMode(GameType.SPECTATOR);
            unbarred(helper, level, corner, "a spectator is no bar");
            watcher.player().setGameMode(GameType.SURVIVAL);
            watcher.teleportTo(level, Vec3.atCenterOf(rockOver(helper, level, middle)), 0f, 0f);
            unbarred(helper, level, corner, "nor is somebody shut in the rock over the hall");
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(Vec3.atCenterOf(middle));
            level.addFreshEntity(pod);
            expect(helper, Lairs.barred(level, corner).isPresent(), "not where a pod is");
            pod.discard();
            unbarred(helper, level, corner, "once it is gone it may");
            helper.succeed();
        });
    }

    /**
     * What somebody has explored is known by their map while they play, and by their file once they have left: by the
     * copy before it, too, where that is all there is. A file that is damaged says nothing, and says so in the log.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void whatAnyoneHasExploredIsKnownWhenTheyAreOffline(GameTestHelper helper) throws IOException {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        BlockPos been = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos seen = been.east(64);
        Set<Long> there = ExploredMaps.cubes(new AABB(been).inflate(4));
        MockPlayer explorer = MockPlayers.join(helper, "LairExplorer");
        UUID id = explorer.player().getUUID();
        UUID copied = UUID.randomUUID();
        UUID damaged = UUID.randomUUID();
        Path folder =
                Files.createDirectories(server.getWorldPath(LevelResource.ROOT).resolve("deepcharter/explored"));
        Path copy = folder.resolve(copied + ".dat_old");
        Path broken = folder.resolve(damaged + ".dat");
        TestCleanups.onFinish(helper, () -> List.of(copy, broken).forEach(GreatListenerLairTest::delete));
        Files.writeString(broken, "damaged");
        LogCapture log = LogCapture.start(damaged.toString());
        List<CompletableFuture<?>> asked = new ArrayList<>();
        MapsRead maps = new MapsRead();
        int[] step = {0};
        TestTicks.each(helper, () -> {
            switch (step[0]) {
                case 0 -> {
                    if (!maps.await(helper, ExploredMaps.readable(server, id).isPresent(), "the map was not read")) {
                        return;
                    }
                    ExploredProbe.dug(explorer.player(), List.of(been));
                    ExploredProbe.shown(explorer.player(), List.of(seen), ExploredProbe.lava());
                    expect(helper, ExploredMaps.anyoneSees(level, there), "known while they play");
                    expect(helper, ExploredMaps.anyoneHasBeenIn(level, there), "and that they were there");
                    explorer.leave();
                    asked.add(trail(level, id, been));
                    step[0] = 1;
                }
                case 1 -> {
                    if (!maps.await(helper, asked.getFirst().isDone(), "their file was not read")) {
                        return;
                    }
                    expectTrail(helper, asked.getFirst().join(), been, seen);
                    try {
                        Files.copy(folder.resolve(id + ".dat"), copy);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    asked.add(ExploredMaps.everybody(server));
                    asked.add(trail(level, copied, been));
                    asked.add(trail(level, damaged, been));
                    step[0] = 2;
                }
                default -> {
                    if (!maps.await(helper, asked.stream().allMatch(CompletableFuture::isDone), "not all were read")) {
                        return;
                    }
                    Object everybody = asked.get(1).join();
                    expect(
                            helper,
                            everybody instanceof Set<?> ids && ids.containsAll(Set.of(id, copied, damaged)),
                            "all three have a map: %s",
                            everybody);
                    expectTrail(helper, asked.get(2).join(), been, seen);
                    expect(
                            helper,
                            asked.get(3).join().equals(new ExploredMaps.Trail(Set.of(), Set.of(), Set.of())),
                            "a damaged one says nothing: %s",
                            asked.get(3).join());
                    expect(helper, log.errors().size() == 1, "and it is logged once: %s", log.errors());
                    helper.succeed();
                }
            }
        });
    }

    /**
     * A wall clock for what the maps' own threads read, started when first waited on. The server ticks unthrottled, and
     * catches up after another test has held it, so a count of ticks can run out before a file is read (#2823).
     */
    private static final class MapsRead {
        private FarChunks.@Nullable Deadline clock;

        /** Whether it is {@code read}: until it is, waits, and fails the test with {@code failure} past the limit. */
        boolean await(GameTestHelper helper, boolean read, String failure) {
            if (clock == null) {
                clock = FarChunks.deadline();
            }
            clock.await(helper, helper.getLevel(), read, () -> failure);
            return read;
        }
    }

    private static CompletableFuture<ExploredMaps.Trail> trail(ServerLevel level, UUID id, BlockPos at) {
        return ExploredMaps.trail(level, id, at.getY(), at.getY());
    }

    private static void expectTrail(GameTestHelper helper, Object trail, BlockPos been, BlockPos seen) {
        long was = SectionPos.asLong(been);
        long saw = SectionPos.asLong(seen);
        expect(
                helper,
                trail instanceof ExploredMaps.Trail(Set<Long> all, Set<Long> own, Set<Long> blocks)
                        && all.containsAll(Set.of(was, saw))
                        && own.contains(was)
                        && !own.contains(saw)
                        && blocks.contains(been.asLong())
                        && !blocks.contains(seen.asLong()),
                "they were in the cube of %s and have only seen that of %s: %s",
                been,
                seen,
                trail);
    }

    /**
     * A clearing that is only in somebody's sight is waited for, however long they look: less is not asked meanwhile,
     * or the crew would get its lair in the hall next to it, which somebody has explored.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aClearingInSightIsWaitedFor(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos explored = corner(level, WAITED_CELL, WAITED_CELL);
        ChunkPos seen = corner(level, WAITED_CELL + 6, WAITED_CELL);
        MockPlayer crew = MockPlayers.join(helper, "LairWaits");
        MockPlayer watcher = MockPlayers.join(helper, "LairStares");
        List<ServerPlayer> all = List.of(crew.player());
        Lairs.Choice choice = new Lairs.Choice(level);
        boolean[] there = new boolean[2];
        whenAllIsThere(helper, explored, any -> there[0] = true);
        whenAllIsThere(helper, seen, any -> there[1] = true);
        boolean[] ready = new boolean[1];
        MapsRead maps = new MapsRead();
        MapsRead allRead = new MapsRead();
        TestTicks.each(helper, () -> {
            if (!there[0]
                    || !there[1]
                    || !maps.await(
                            helper,
                            ExploredMaps.readable(
                                            level.getServer(), crew.player().getUUID())
                                    .isPresent(),
                            "the crew's map was not read")) {
                return;
            }
            BlockPos middle = middleOf(level, explored);
            BlockPos other = middleOf(level, seen);
            if (!ready[0]) {
                ready[0] = true;
                crew.player().setGameMode(GameType.SURVIVAL);
                watcher.player().setGameMode(GameType.SURVIVAL);
                // arrived-ok: a server GameTest's mock, sent into chunks the test holds entity-ticking
                crew.teleportTo(level, Vec3.atCenterOf(rockOver(helper, level, middle)), 0f, 0f);
                // In the rows that the lair would fill.
                ExploredProbe.dug(crew.player(), List.of(middle.atY(halls(level).low() + 20)));
            }
            // All in one tick, or the watcher's own map would know the hall.
            Vec3 home = watcher.player().position();
            ServerLevel from = watcher.player().level();
            // arrived-ok: as above
            watcher.teleportTo(level, Vec3.atCenterOf(other), 0f, 0f);
            for (int look = 0; look < 200; look++) {
                expect(helper, choice.look(all).isEmpty(), "it takes the explored one while the other is in sight");
            }
            watcher.teleportTo(from, home, 0f, 0f);
            Optional<ChunkPos> chosen = choice.look(all);
            // Until the maps of all who have played are read there is no answer.
            if (allRead.await(helper, chosen.isPresent(), "the maps of all who have played were not read")) {
                expect(helper, chosen.equals(Optional.of(seen)), "then it takes that one, not %s", chosen);
                helper.succeed();
            }
        });
    }

    /**
     * What a crew's first ping reaches goes first: one that nobody has seen, then one that somebody has only seen, and
     * only then one that is farther off. One that is near but in somebody's sight just now is waited for, for a while.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aClearingWithinAPingGoesBeforeAFartherOne(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos first = corner(level, NEAR_CELL, NEAR_ROW);
        // Out of sight of whoever stands in the first.
        ChunkPos other = corner(level, NEAR_CELL, NEAR_ROW + 12);
        MockPlayer crew = MockPlayers.join(helper, "LairNear");
        MockPlayer watcher = MockPlayers.join(helper, "LairWatch");
        List<ServerPlayer> all = List.of(crew.player());
        Lairs.Choice choice = new Lairs.Choice(level);
        boolean[] there = new boolean[2];
        whenAllIsThere(helper, first, any -> there[0] = true);
        whenAllIsThere(helper, other, any -> there[1] = true);
        MapsRead maps = new MapsRead();
        MapsRead allRead = new MapsRead();
        TestTicks.each(helper, () -> {
            if (!there[0]
                    || !there[1]
                    || !maps.await(
                            helper,
                            ExploredMaps.readable(
                                            level.getServer(), crew.player().getUUID())
                                    .isPresent(),
                            "the crew's map was not read")) {
                return;
            }
            Vec3 middle = Vec3.atCenterOf(middleOf(level, first));
            Vec3 way = Vec3.atCenterOf(middleOf(level, other)).subtract(middle);
            // High over both, where nothing of either is in sight: between them, and then on the first one's far side.
            Vec3 between = middle.add(way.scale(0.45)).add(0, 300, 0);
            Vec3 beyond = middle.subtract(way.normalize().scale(60)).add(0, 300, 0);
            int most = GreatListenerTuning.DEFAULT.nearBlocks();
            expect(helper, way.length() * 0.55 < most, "from between them both are near: %s apart", way.length());
            expect(helper, way.length() + 60 > most, "from beyond the first the other is far: %s", way.length());
            crew.player().setGameMode(GameType.SURVIVAL);
            watcher.player().setGameMode(GameType.SURVIVAL);
            // It waits in rock for longer than a suit lasts.
            crew.player().setPermanentlyInvulnerable(true);
            // arrived-ok: a server GameTest's mock, which needs none of the chunks it is sent into
            crew.teleportTo(level, beyond, 0f, 0f);
            // Until the maps of all who have played are read there is no answer.
            if (!allRead.await(
                    helper,
                    choice.look(all).equals(Optional.of(first)),
                    "the maps of all who have played were not read, and the near one not chosen")) {
                return;
            }
            // All in one tick, or the watcher's own map would know the hall.
            Vec3 home = watcher.player().position();
            ServerLevel from = watcher.player().level();
            // arrived-ok: sent into chunks the test holds entity-ticking
            watcher.teleportTo(level, middle, 0f, 0f);
            waitsFor(helper, choice, all, other);
            watcher.teleportTo(from, home, 0f, 0f);
            chooses(helper, choice, all, first, "out of sight, the near one is taken again");

            BlockPos in = BlockPos.containing(middle);
            List<BlockPos> hall = IntStream.rangeClosed(
                            halls(level).low(), halls(level).high())
                    .mapToObj(in::atY)
                    .toList();
            ExploredProbe.shown(crew.player(), hall, ExploredProbe.lava());
            crew.teleportTo(level, between, 0f, 0f);
            chooses(helper, choice, all, other, "of two near ones it takes the one that nobody has seen");
            crew.teleportTo(level, beyond, 0f, 0f);
            chooses(helper, choice, all, first, "a near one that was only seen goes before a far one that was not");
            watcher.teleportTo(level, middle, 0f, 0f);
            waitsFor(helper, choice, all, other);
            watcher.teleportTo(from, home, 0f, 0f);
            chooses(helper, choice, all, first, "and that one too is taken again");

            ExploredProbe.dug(crew.player(), hall);
            chooses(helper, choice, all, other, "a far one goes before one that somebody has been in");
            helper.succeed();
        });
    }

    /** With a near one in sight, the far one is taken once the choice has been patient, and not before. */
    private static void waitsFor(GameTestHelper helper, Lairs.Choice choice, List<ServerPlayer> crew, ChunkPos far) {
        int patient = GreatListenerTuning.DEFAULT.lair().patientLooks();
        for (int look = 0; look < patient; look++) {
            expect(helper, choice.look(crew).isEmpty(), "look %s takes the far one, with one near in sight", look);
        }
        expect(helper, choice.look(crew).equals(Optional.of(far)), "it does not wait for that one for ever");
    }

    /** A look that finds that somebody knows a clearing goes no further: the next one chooses. */
    private static void chooses(
            GameTestHelper helper, Lairs.Choice choice, List<ServerPlayer> crew, ChunkPos corner, String what) {
        Optional<ChunkPos> chosen = choice.look(crew).or(() -> choice.look(crew));
        expect(helper, chosen.equals(Optional.of(corner)), "%s, not %s", what, chosen);
    }

    /**
     * Whoever comes and goes while the lair is being chosen is asked too: what they explored is in their file by then.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void whoLeavesMeanwhileIsStillAsked(GameTestHelper helper) {
        leavesMeanwhile(helper, "LairLeaver", LEFT_CELL, LEFT_CELL, false);
    }

    /**
     * And so is whoever had a map before and plays as the choice begins, though no event tells it that they have left:
     * nobody's map is ever crossed off unread.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void whoPlaysAsTheChoiceBeginsIsAskedOnceTheyLeave(GameTestHelper helper) {
        leavesMeanwhile(helper, "LairReturner", SEEN_CELL, BUILT_CELL, true);
    }

    private static void leavesMeanwhile(GameTestHelper helper, String name, int x, int z, boolean untold) {
        ServerLevel level = helper.getLevel();
        ChunkPos corner = corner(level, x, z);
        BlockPos middle = new BlockPos(corner.getMinBlockX() + 16, halls(level).low() + 20, corner.getMinBlockZ() + 16);
        MockPlayer crew = MockPlayers.join(helper, name + "Mate");
        MockPlayer[] leaver = {MockPlayers.join(helper, name)};
        List<ServerPlayer> all = List.of(crew.player());
        LogCapture log = LogCapture.start("chunk " + corner + ":");
        AtomicReference<Lairs.Choice> choice = new AtomicReference<>();
        boolean[] is = new boolean[3];
        MapsRead maps = new MapsRead();
        MapsRead allRead = new MapsRead();
        whenAllIsThere(helper, corner, any -> {
            crew.player().setGameMode(GameType.SURVIVAL);
            crew.player().setPermanentlyInvulnerable(true);
            // arrived-ok: a server GameTest's mock, sent into chunks the test holds entity-ticking
            crew.teleportTo(level, Vec3.atCenterOf(rockOver(helper, level, middle)), 0f, 0f);
            is[0] = true;
        });
        TestTicks.each(helper, () -> {
            boolean kept = ExploredMaps.readable(
                            level.getServer(), leaver[0].player().getUUID())
                    .isPresent();
            if (!is[0] || (!is[1] && !maps.await(helper, kept, "the leaver's map was not read"))) {
                return;
            }
            if (choice.get() == null) {
                if (untold) {
                    // They have a file, and are back. The choice is one that no event reaches.
                    ExploredProbe.dug(leaver[0].player(), List.of(helper.absolutePos(BlockPos.ZERO)));
                    leaver[0].leave();
                    leaver[0] =
                            MockPlayers.join(helper, name, leaver[0].player().getUUID());
                }
                choice.set(untold ? new Lairs.Choice(level) : Lairs.choice(level));
                return;
            }
            Optional<ChunkPos> chosen = choice.get().look(all);
            if (!untold && !is[2]) {
                // They come only now that the choice has read all there is.
                if (allRead.await(helper, chosen.equals(Optional.of(corner)), "the clearing was not chosen")) {
                    leaver[0].leave();
                    leaver[0] = MockPlayers.join(helper, name);
                    is[2] = true;
                }
                return;
            }
            if (is[1]) {
                expect(helper, chosen.isEmpty(), "it is taken though one who left has been there");
                if (maps.await(helper, !log.infos().isEmpty(), "the leaver's file was not read")) {
                    helper.succeed();
                }
            } else if (allRead.await(helper, chosen.equals(Optional.of(corner)), "the clearing was not chosen")) {
                ExploredProbe.dug(leaver[0].player(), List.of(middle));
                leaver[0].leave();
                is[1] = true;
            }
        });
    }

    /** Whoever left the game on low ground in the hall comes back on the floor, and not in it. */
    @GameTest
    public void whoLeftOnLowGroundComesBackOnTheFloor(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos middle = helper.absolutePos(new BlockPos(2, 3, 2));
        BlockPos.betweenClosed(middle.offset(-1, -1, -1), middle.offset(1, -1, 1))
                .forEach(at -> level.setBlock(at, LayerBlocks.CHALCEDONY.defaultBlockState(), Block.UPDATE_ALL));
        LairData.Lair lair = new LairData.Lair(GlobalPos.of(level.dimension(), middle), List.of(), middle);
        MockPlayer back = MockPlayers.join(helper, "LairSleeper");
        // arrived-ok: within the test's own structure
        back.teleportTo(level, Vec3.atBottomCenterOf(middle.below()), 0f, 0f);
        Lairs.standUp(back.player(), lair);
        expect(
                helper,
                back.player().getY() == middle.getY(),
                "they stand on it: %s",
                back.player().position());
        Lairs.standUp(back.player(), lair);
        expect(
                helper,
                back.player().getY() == middle.getY(),
                "and stay there: %s",
                back.player().position());
        // Under a ledge just over the floor there is no room: beside it there is.
        // arrived-ok: as above
        back.teleportTo(level, Vec3.atBottomCenterOf(middle.below()), 0f, 0f);
        level.setBlock(middle.above(), LayerBlocks.CHALCEDONY.defaultBlockState(), Block.UPDATE_ALL);
        Lairs.standUp(back.player(), lair);
        expect(
                helper,
                back.player().getY() == middle.getY()
                        && level.noBlockCollision(back.player(), back.player().getBoundingBox()),
                "they stand beside the ledge: %s",
                back.player().position());
        // Nor is there any in lava, which lies all round but for one block.
        BlockPos dry = middle.offset(1, 0, 1);
        BlockPos.betweenClosed(middle.offset(-2, 0, -2), middle.offset(2, 0, 2)).forEach(at -> {
            if (!at.equals(dry)) {
                level.setBlock(at, Blocks.LAVA.defaultBlockState(), Block.UPDATE_KNOWN_SHAPE);
            }
        });
        // arrived-ok: as above
        back.teleportTo(level, Vec3.atBottomCenterOf(middle.below()), 0f, 0f);
        Lairs.standUp(back.player(), lair);
        BlockPos to = back.player().blockPosition();
        BlockPos.betweenClosed(middle.offset(-2, 0, -2), middle.offset(2, 0, 2))
                .forEach(at -> level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_KNOWN_SHAPE));
        expect(helper, to.equals(dry), "they stand where no lava is: %s, not %s", to, dry);
        // arrived-ok: as above
        back.teleportTo(level, Vec3.atBottomCenterOf(middle.below()), 0f, 0f);
        back.player().setGameMode(GameType.SPECTATOR);
        Lairs.standUp(back.player(), lair);
        expect(
                helper,
                back.player().getY() < middle.getY(),
                "a spectator stays: %s",
                back.player().position());
        helper.succeed();
    }

    /** The lair as a world has it on disk. One this build cannot read is kept, and no second lair is wanted then. */
    @GameTest
    public void aSavedLairIsReadAsItWas(GameTestHelper helper) throws CommandSyntaxException {
        Tag saved = TagParser.parseCompoundFully("""
                {version: 1,
                 lair: {middle: {dimension: "minecraft:overworld", pos: [I; 10, -900, 20]},
                        feet: [[I; 1, -900, 11], [I; 19, -900, 11], [I; 1, -899, 29], [I; 19, -900, 29]],
                        nervium: [I; 11, -900, 20]}}""");
        LairData data = LairData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        Tag written = LairData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
        expect(helper, written.equals(saved), "it is written as it was read: %s", written);
        MinecraftServer server = helper.getLevel().getServer();
        WorldData.with(server, LairData.TYPE, data, () -> {
            LairData.Lair lair = LairData.lair(server).orElseThrow();
            GlobalPos middle = GlobalPos.of(Level.OVERWORLD, new BlockPos(10, -900, 20));
            expect(helper, lair.middle().equals(middle), "its middle is at %s", lair.middle());
            expect(helper, lair.feet().get(2).equals(new BlockPos(1, -899, 29)), "a foot is at %s", lair.feet());
            expect(helper, lair.nervium().equals(new BlockPos(11, -900, 20)), "the Nervium at %s", lair.nervium());
            expect(helper, !LairData.isWanted(server), "a world has one lair");
        });
        WorldData.with(
                server,
                LairData.TYPE,
                new LairData(),
                () -> expect(helper, LairData.isWanted(server), "a new world wants one"));
        UnreadableChecks.assertSavedDataNoThrow(
                helper,
                "the Great Listener's lair",
                server,
                LairData.TYPE,
                Map.of(
                        "lair", () -> expect(helper, LairData.lair(server).isEmpty(), "none that can be read"),
                        "wanted", () -> expect(helper, !LairData.isWanted(server), "no second one is laid")));
        helper.succeed();
    }

    /** The Nervium is a crew's once their charter has driven off what guards it, one to a person who carries none. */
    @GameTest
    public void theNerviumIsTheirsOnceItIsDrivenOff(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        BlockPos node = helper.absolutePos(new BlockPos(1, 2, 1));
        level.setBlock(node, LayerBlocks.NERVIUM_NODE.defaultBlockState(), Block.UPDATE_ALL);
        ServerPlayer taker = MockPlayers.join(helper, "NerviumTaker").player();
        taker.setGameMode(GameType.SURVIVAL);
        expect(helper, taken(level, node, taker) == 0, "one of no charter gets none");
        TestCharters.found(helper, server, taker);
        CharterId charter = Charters.readableCharterOf(server, taker.getUUID())
                .orElseThrow()
                .id();
        expect(helper, taken(level, node, taker) == 0, "nor does one whose charter has not driven it off");
        UnreadableChecks.assertSavedDataNoThrow(
                helper,
                "the Great Listener",
                server,
                GreatListenerData.TYPE,
                Map.of("node", () -> expect(helper, taken(level, node, taker) == 0, "none where nobody can tell")));
        GreatListenerData.update(server, charter, was -> new BossData.Record(1, true));
        expect(helper, taken(level, node, taker) == 1, "now it is theirs");
        expect(helper, taken(level, node, taker) == 1, "and one is all they carry");
        helper.succeed();
    }

    /** How many {@code taker} carries after a hand on the node. */
    private static int taken(ServerLevel level, BlockPos node, ServerPlayer taker) {
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(node), Direction.UP, node, false);
        level.getBlockState(node).useWithoutItem(level, taker, hit);
        return taker.getInventory().countItem(LayerItems.NERVIUM);
    }

    /** The world's one node comes back where something took it, and only where the lair is. */
    @GameTest
    public void aNodeThatIsGoneIsSetAgain(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos node = helper.absolutePos(new BlockPos(1, 2, 1));
        Lairs.mend(level, new LairData.Lair(GlobalPos.of(Level.NETHER, node), List.of(), node));
        expect(helper, level.getBlockState(node).isAir(), "not for a lair of another level");
        Lairs.mend(level, new LairData.Lair(GlobalPos.of(level.dimension(), node), List.of(), node));
        expect(helper, level.getBlockState(node).is(LayerBlocks.NERVIUM_NODE), "the node stands again");
        helper.succeed();
    }

    /** The cells of the floor's row by {@code middle} that differ from what they were {@code before}. */
    private static Stream<BlockPos> laid(ServerLevel level, BlockPos middle, Map<BlockPos, BlockState> before) {
        return BlockPos.betweenClosedStream(middle.offset(-RADIUS, -1, -RADIUS), middle.offset(RADIUS, -1, RADIUS))
                .map(BlockPos::immutable)
                .filter(at -> !Objects.equals(level.getBlockState(at), before.get(at)));
    }

    /** The middle column of the clearing whose low corner chunk is {@code corner}, in the middle of the Halls. */
    private static BlockPos middleOf(ServerLevel level, ChunkPos corner) {
        return new BlockPos(corner.getMinBlockX() + 16, middleRow(level), corner.getMinBlockZ() + 16);
    }

    private static void unbarred(GameTestHelper helper, ServerLevel level, ChunkPos corner, String what) {
        expect(helper, Lairs.barred(level, corner).isEmpty(), "%s, but: %s", what, Lairs.barred(level, corner));
    }

    /** A cell in the Geode Fields over {@code middle} with rock on every side. */
    private static BlockPos rockOver(GameTestHelper helper, ServerLevel level, BlockPos middle) {
        return BlockPos.betweenClosedStream(
                        middle.atY(halls(level).high() + ROOF).offset(-12, 0, -12),
                        middle.atY(halls(level).high() + 3 * ROOF).offset(12, 0, 12))
                .filter(at -> BlockPos.betweenClosedStream(at.offset(-1, -1, -1), at.offset(1, 3, 1))
                        .allMatch(near -> level.getBlockState(near).canOcclude()))
                .map(BlockPos::immutable)
                .findFirst()
                .orElseThrow(() -> failure(helper, "no solid rock over %s", middle));
    }

    @FunctionalInterface
    private interface There {
        void at(ChunkPos corner);
    }

    private static void whenThere(GameTestHelper helper, int cell, There then) {
        ServerLevel level = helper.getLevel();
        ChunkPos corner = corner(level, cell);
        FarChunks.whenBlocksLoaded(
                helper,
                FarChunks.rect(level, corner.x() - 1, corner.z() - 1, corner.x() + 2, corner.z() + 2),
                () -> then.at(corner));
    }

    /** Runs {@code then} once the clearing's chunks tick and what stands in them is there too. */
    private static void whenAllIsThere(GameTestHelper helper, int cell, There then) {
        whenAllIsThere(helper, corner(helper.getLevel(), cell), then);
    }

    private static void whenAllIsThere(GameTestHelper helper, ChunkPos corner, There then) {
        ServerLevel level = helper.getLevel();
        List<BlockPos> columns = ChunkPos.rangeClosed(
                        new ChunkPos(corner.x() - 1, corner.z() - 1), new ChunkPos(corner.x() + 2, corner.z() + 2))
                .map(chunk -> chunk.getMiddleBlockPosition(0))
                .toList();
        boolean[] ticking = new boolean[2];
        FarChunks.awaitAllEntityTicking(helper, level, columns, () -> ticking[0] = true);
        TestTicks.each(helper, () -> {
            // A chunk ticks a moment before what stands in it is read from the disk, and the rule waits for that.
            if (ticking[0]
                    && !ticking[1]
                    && columns.stream()
                            .allMatch(at -> level.areEntitiesLoaded(
                                    ChunkPos.containing(at).pack()))) {
                ticking[1] = true;
                then.at(corner);
            }
        });
    }

    private static Zones.Span halls(ServerLevel level) {
        return Zones.span(TestLayers.band(level, 5), 1);
    }

    /** The row in the middle of the Halls: open space over their floor, and under the ledges by their roof. */
    private static int middleRow(ServerLevel level) {
        return (halls(level).low() + halls(level).high()) / 2;
    }

    /** The low corner chunk of the clearing in the cell whose low corner chunk is {@code cell}, {@code cell}. */
    private static ChunkPos corner(ServerLevel level, int cell) {
        return corner(level, cell, cell);
    }

    private static ChunkPos corner(ServerLevel level, int x, int z) {
        return ChunkPos.rangeClosed(new ChunkPos(x, z), new ChunkPos(x + 5, z + 5))
                .filter(chunk -> CrystalSpireFeature.clearing(level.getSeed(), chunk))
                .min(Comparator.comparingInt(chunk -> chunk.x() + chunk.z()))
                .orElseThrow();
    }

    /** Every block of the clearing and round it, over the rows of the Halls. */
    private static Map<BlockPos, BlockState> read(ServerLevel level, ChunkPos corner) {
        Map<BlockPos, BlockState> cells = new HashMap<>();
        for (BlockPos at : BlockPos.betweenClosed(
                corner.getMinBlockX() - 5,
                halls(level).low() - ROOF,
                corner.getMinBlockZ() - 5,
                corner.getMinBlockX() + 37,
                halls(level).high() + ROOF,
                corner.getMinBlockZ() + 37)) {
            cells.put(at.immutable(), level.getBlockState(at));
        }
        return cells;
    }

    private static boolean isOpen(ServerLevel level, BlockState state, BlockPos at) {
        return state.getFluidState().isEmpty()
                && state.getCollisionShape(level, at).isEmpty();
    }

    /** Whether whoever steps to {@code at} falls through the floor whose top is {@code row}. */
    private static boolean fallsPast(ServerLevel level, BlockPos at, int row) {
        BlockPos down = at;
        while (down.getY() >= row && isOpen(level, level.getBlockState(down), down)) {
            down = down.below();
        }
        return isOpen(level, level.getBlockState(down), down);
    }

    /** Every cell a person stands in that they walk to from {@code from}, a step of one row at a time. */
    private static Set<BlockPos> walk(ServerLevel level, BlockPos from, BlockPos middle) {
        Set<BlockPos> walked = new HashSet<>(List.of(from));
        ArrayDeque<BlockPos> next = new ArrayDeque<>(walked);
        while (!next.isEmpty()) {
            BlockPos at = next.remove();
            for (Direction way : Direction.Plane.HORIZONTAL) {
                for (int up = -1; up <= 1; up++) {
                    BlockPos to = at.relative(way).above(up);
                    if (Math.hypot(to.getX() - middle.getX(), to.getZ() - middle.getZ()) <= RADIUS
                            && isOpen(level, level.getBlockState(to), to)
                            && isOpen(level, level.getBlockState(to.above()), to.above())
                            && !isOpen(level, level.getBlockState(to.below()), to.below())
                            && walked.add(to)) {
                        next.add(to);
                    }
                }
            }
        }
        return walked;
    }
}
