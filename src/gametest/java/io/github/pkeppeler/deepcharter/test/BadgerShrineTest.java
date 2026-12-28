package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.hush.HushTuning;
import io.github.pkeppeler.deepcharter.handbook.NoteBlock;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.TestLostPods;
import io.github.pkeppeler.deepcharter.layer.BadgerShrine;
import io.github.pkeppeler.deepcharter.layer.BadgerWreck;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.UnvisitedWrecks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodGrowth;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.ShrineData;
import io.github.pkeppeler.deepcharter.wreck.ShrineWreck;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import io.github.pkeppeler.deepcharter.wreck.WreckSightings;
import io.github.pkeppeler.deepcharter.wreck.WreckTuning;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the Badger's shrine: the clearing the world lays in the Quiet with the wreck on it (#2164), and
 * that a Badger lies there for each charter that has had none (#2551, ADR 0279), the Hush over it as over the first.
 */
public class BadgerShrineTest {
    /** Batches of their own: their tests change the one shrine that the others read. */
    private static final String SHRINE = "deepcharter-test:badger_shrine";

    private static final String GROUND = "deepcharter-test:badger_shrine_ground";

    private static final String RECORD = "deepcharter-test:badger_shrine_record";

    /** The first load, then two trips out of memory and back, each with its own deadline. */
    private static final int SHRINE_TICKS = 5 * FarChunks.AWAIT_BUDGET_TICKS + 2000;

    /** The growth of the shrine's wreck as the test leaves it for the reload: partly cut, with the Hush awake. */
    private static final PodGrowth.State CUT = new PodGrowth.State(7, true);

    /** How far into a neighbour of the shrine's chunk the test looks for a kneeling shape: none should stand there. */
    private static final int NEIGHBOURS = 1;

    /** Ticks in which the shrine is looked at four times ({@link WreckTuning#convoyTicks}): one that is due is set. */
    private static final int LOOKS = 80;

    private static final int QUIETLY = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /**
     * The shrine (#2164): exactly one chunk of the world is its, in the ring round the origin, and in that chunk the
     * Quiet holds the clearing: eight kneeling shapes, the offering of the restore's catalyst ore, Notes N14 and N15,
     * and one unowned Badger wreck standing on it; the chunks beside it hold no kneeling shape. The chunk is then saved
     * and unloaded and loaded again: still one pod, so a load from disk places none. With the pod gone, a second
     * reload brings none back.
     */
    @GameTest(maxTicks = SHRINE_TICKS)
    public void theShrineStandsOnceInTheQuietWithItsKneelingShapesOfferingAndWreck(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, BadgerShrine.LAYER);
        LayerChain.Band band = TestLayers.band(level, BadgerShrine.LAYER);
        Zones.Span quiet = Zones.span(band, BadgerShrine.ZONE);
        long seed = level.getSeed();
        ChunkPos site = BadgerShrine.chunk(seed);
        int sites = 0;
        int reach = 16;
        for (int cx = -reach; cx < reach; cx++) {
            for (int cz = -reach; cz < reach; cz++) {
                sites += BadgerShrine.isSite(seed, new ChunkPos(cx, cz)) ? 1 : 0;
            }
        }
        expect(helper, sites == 1, "one chunk of the ring is the shrine's, %s are", sites);
        double distance = Math.hypot(site.getMiddleBlockX(), site.getMiddleBlockZ());
        expect(
                helper,
                distance >= 80 && distance <= 210,
                "the shrine's chunk lies 96 to 192 blocks from the origin, give or take its chunk: %s",
                distance);
        expect(
                helper,
                HangarTuning.DEFAULT
                                .restoreCost(Chassis.BADGER)
                                .catalyst()
                                .orElseThrow()
                                .ore()
                        == BadgerShrine.OFFERING,
                "the shrine's offering is the Badger restore's catalyst");
        List<FarChunks.At> chunks = FarChunks.overBlocks(
                level,
                site.getMinBlockX() - 16 * NEIGHBOURS,
                site.getMinBlockZ(),
                site.getMaxBlockX() + 16 * NEIGHBOURS,
                site.getMaxBlockZ());
        boolean[] loaded = {false};
        FarChunks.whenBlocksLoaded(helper, chunks, () -> loaded[0] = true);
        int[] phase = {0};
        FarChunks.Deadline[] by = {FarChunks.deadline()};
        TestTicks.each(helper, () -> {
            switch (phase[0]) {
                case 0 -> {
                    // Loaded is not entity ticking: a pod added to a chunk that is only loaded is hidden from an
                    // entity query until the chunk ticks (#1151), so the pod is looked for once it does.
                    if (!loaded[0] || !ticking(level, site, quiet)) {
                        return;
                    }
                    firstLoad(helper, level, band, quiet, site);
                    chunks.forEach(chunk -> FarChunks.release(helper, level, chunk.chunkX(), chunk.chunkZ()));
                    by[0] = FarChunks.deadline();
                    phase[0] = 1;
                }
                case 1, 4 -> {
                    if (by[0].awaitUnloaded(helper, level, site.x(), site.z())) {
                        FarChunks.force(helper, level, site.x(), site.z());
                        by[0] = FarChunks.deadline();
                        phase[0]++;
                    }
                }
                case 2, 5 -> {
                    boolean back = level.getChunkSource().getChunkNow(site.x(), site.z()) != null
                            && ticking(level, site, quiet);
                    by[0].await(
                            helper,
                            level,
                            back,
                            () -> "reload " + (phase[0] == 2 ? 1 : 2)
                                    + ": the shrine's chunk did not load again with its entities");
                    if (!back) {
                        return;
                    }
                    List<PodEntity> pods = podsOn(level, site, band);
                    if (phase[0] == 2) {
                        expect(
                                helper,
                                pods.size() == 1,
                                "reload 1: after a reload one pod stands on the shrine, %s do",
                                pods.size());
                        PodEntity wreck = pods.getFirst();
                        expect(
                                helper,
                                PodGrowth.of(wreck).equals(CUT),
                                "reload 1: the growth is as cut as it was saved, %s, it is %s",
                                CUT,
                                PodGrowth.of(wreck));
                        Vec3 place = wreck.position();
                        wreck.discard();
                        growsInOnlyWhatNobodyOwns(helper, level, place);
                        FarChunks.release(helper, level, site.x(), site.z());
                        by[0] = FarChunks.deadline();
                        phase[0] = 4;
                    } else {
                        expect(
                                helper,
                                pods.isEmpty(),
                                "reload 2: a reload brings back no wreck that was taken: %s",
                                pods.size());
                        phase[0] = 6;
                        helper.succeed();
                    }
                }
                default -> {}
            }
        });
    }

    /** Whether the shrine's chunk has its entities in and ticks them, so an entity query sees its pod. */
    private static boolean ticking(ServerLevel level, ChunkPos site, Zones.Span quiet) {
        return level.areEntitiesLoaded(ChunkPos.pack(site.x(), site.z()))
                && level.isPositionEntityTicking(BadgerShrine.at(site, 0, quiet.low(), 0));
    }

    /** The checks of the shrine as it first generates. */
    private static void firstLoad(
            GameTestHelper helper, ServerLevel level, LayerChain.Band band, Zones.Span quiet, ChunkPos site) {
        // sync-load: the chunk is loaded and forced by the wait in the test method
        LevelChunk chunk = (LevelChunk) level.getChunk(site.x(), site.z(), ChunkStatus.FULL);
        OptionalInt floor = BadgerWreck.floor(chunk, band);
        expect(helper, floor.isPresent(), "the shrine's chunk holds no offering with its card");
        int y = floor.getAsInt();
        expect(
                helper,
                y > quiet.low() && y < quiet.high(),
                "the clearing's floor %s is in the Quiet, %s to %s",
                y,
                quiet.low(),
                quiet.high());
        int kneelers = kneelers(level, site.getMinBlockX(), site.getMaxBlockX(), site, quiet);
        expect(helper, kneelers == 8, "eight kneeling shapes ring the wreck, %s do", kneelers);
        int beside = kneelers(level, site.getMinBlockX() - 16 * NEIGHBOURS, site.getMinBlockX() - 1, site, quiet)
                + kneelers(level, site.getMaxBlockX() + 1, site.getMaxBlockX() + 16 * NEIGHBOURS, site, quiet);
        expect(helper, beside == 0, "no kneeling shape stands in the chunks beside the shrine, %s do", beside);
        for (int note : new int[] {BadgerWreck.RESIGNATION, BadgerWreck.LAST_NOTE}) {
            expect(
                    helper,
                    notes(level, site, quiet).contains(note),
                    "the shrine holds Note N%s, it holds %s",
                    note,
                    notes(level, site, quiet));
        }
        List<PodEntity> pods = podsOn(level, site, band);
        expect(helper, pods.size() == 1, "first load: one pod stands on the shrine, %s do", pods.size());
        PodEntity wreck = pods.getFirst();
        expect(
                helper,
                wreck.chassis() == Chassis.BADGER
                        && Wrecks.isWreck(wreck)
                        && wreck.hull() == 0f
                        && PodComponents.registration(wreck).isEmpty(),
                "the pod on the shrine is an unowned Badger wreck: %s, wreck %s, owned %s",
                wreck.chassis().id(),
                Wrecks.isWreck(wreck),
                PodComponents.registration(wreck).isPresent());
        Vec3 middle = Vec3.atLowerCornerOf(BadgerShrine.at(site, 0, y, 0));
        expect(
                helper,
                wreck.position().distanceTo(middle) < 0.01,
                "the wreck stands on the clearing's middle corner %s, it is at %s",
                middle,
                wreck.position());
        PodGrowth.State whole = new PodGrowth.State(HushTuning.DEFAULT.growth().cuts(), false);
        expect(
                helper,
                PodGrowth.isRecorded(wreck) && PodGrowth.of(wreck).equals(whole),
                "the world sets the wreck there grown in, %s, it is %s",
                whole,
                PodGrowth.of(wreck));
        PodEntity tower = TestEntities.create(PodRegistry.POD, level);
        tower.setPos(middle.add(0, 5, 0));
        expect(
                helper,
                PodTowing.refusal(tower, wreck).equals(Optional.of(PodTowing.Refusal.GROWN_IN)),
                "the grown-in wreck takes no line, the answer was %s",
                PodTowing.refusal(tower, wreck));
        // Cut a little: the reloads read it back.
        PodGrowth.set(wreck, CUT);
    }

    /** A wreck that lies on the site with no growth on record is grown in as it loads, but not a registered one. */
    private static void growsInOnlyWhatNobodyOwns(GameTestHelper helper, ServerLevel level, Vec3 at) {
        for (boolean owned : new boolean[] {false, true}) {
            PodEntity wreck = TestEntities.create(PodRegistry.BADGER, level);
            wreck.setPos(at);
            wreck.setHull(0f);
            if (owned) {
                PodComponents.register(wreck, CharterId.random());
            }
            level.addFreshEntity(wreck);
            boolean grown = PodGrowth.holds(wreck);
            wreck.discard();
            expect(helper, grown != owned, "a wreck that loads on the site, owned %s, is grown in: %s", owned, grown);
        }
    }

    /** The pods in the Quiet's rows of the shrine's chunk. */
    private static List<PodEntity> podsOn(ServerLevel level, ChunkPos site, LayerChain.Band band) {
        Zones.Span quiet = Zones.span(band, BadgerShrine.ZONE);
        return level.getEntitiesOfClass(
                PodEntity.class,
                new AABB(
                        site.getMinBlockX(),
                        quiet.low(),
                        site.getMinBlockZ(),
                        site.getMaxBlockX() + 1,
                        quiet.high() + 1,
                        site.getMaxBlockZ() + 1));
    }

    /** The numbers of the Note blocks in the Quiet's rows of the shrine's chunk. */
    private static List<Integer> notes(ServerLevel level, ChunkPos site, Zones.Span quiet) {
        List<Integer> found = new ArrayList<>();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int x = site.getMinBlockX(); x <= site.getMaxBlockX(); x++) {
            for (int z = site.getMinBlockZ(); z <= site.getMaxBlockZ(); z++) {
                for (int y = quiet.low(); y <= quiet.high(); y++) {
                    BlockState state = level.getBlockState(at.set(x, y, z));
                    if (state.getBlock() instanceof NoteBlock) {
                        found.add(state.getValue(NoteBlock.NOTE));
                    }
                }
            }
        }
        return found;
    }

    /** The kneeling shapes in the Quiet's rows of blocks {@code minX} to {@code maxX} along the shrine chunk's z. */
    private static int kneelers(ServerLevel level, int minX, int maxX, ChunkPos site, Zones.Span quiet) {
        int found = 0;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int x = minX; x <= maxX; x++) {
            for (int z = site.getMinBlockZ(); z <= site.getMaxBlockZ(); z++) {
                for (int y = quiet.low(); y <= quiet.high(); y++) {
                    if (level.getBlockState(at.set(x, y, z)).is(LayerBlocks.KNEELING_SHAPE)) {
                        found++;
                    }
                }
            }
        }
        return found;
    }

    /**
     * A shrine as the first crew leaves it: its wreck and its offering gone, its cards down and a bore through its
     * floor. That crew, which has had its Badger, finds no other, and its locator points to none. The next crew's
     * locator does, and one lies there on a floor again once they are near and nobody stands in its place: grown in,
     * and the first cut wakes the Hush for them. The offering does not come back. Once it is theirs they get no other,
     * and a player on no charter does. A later start takes it back only while nobody is due one.
     */
    @GameTest(environment = SHRINE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 20 * LOOKS)
    public void aBadgerLiesOnTheShrineForEachCharterThatHasHadNone(GameTestHelper helper) {
        Site site = Site.of(helper);
        ServerLevel level = site.level();
        MinecraftServer server = level.getServer();
        Crew first = Crew.join(helper, "ShrineFirst");
        Crew second = Crew.join(helper, "ShrineSecond");
        MockPlayer third = MockPlayers.join(helper, "ShrineNobody");
        third.player().setGameMode(GameType.CREATIVE);
        PodEntity firstFinder = site.finder(first);
        PodEntity secondFinder = site.finder(second);
        int[] floor = {0};
        int[] phase = {0};
        long[] since = {0};
        FarChunks.Deadline deadline = FarChunks.deadline();
        TestTicks.each(helper, () -> {
            long waited = helper.getTick() - since[0];
            if (phase[0] > 0 && phase[0] != 3 && phase[0] != 5 && waited <= LOOKS) {
                return;
            }
            List<PodEntity> there = podsOn(level, site.chunk(), site.band());
            switch (phase[0]) {
                case 0 -> {
                    if (!site.isReady(helper, deadline)) {
                        return;
                    }
                    floor[0] = site.empty(helper);
                    site.fill(-2, floor[0] - 3, -2, 1, floor[0] - 1, 1, Blocks.AIR);
                    site.fill(-4, floor[0], 2, 3, floor[0], 2, Blocks.AIR);
                    level.setBlock(site.offering(floor[0]), Blocks.AIR.defaultBlockState(), QUIETLY);
                    PodEntity own = TestEntities.create(PodRegistry.BADGER, level);
                    PodComponents.register(own, first.charter());
                    first.mock().teleportTo(level, site.near(), 0f, 0f);
                }
                case 1 -> {
                    expect(helper, there.isEmpty(), "a crew that has had its Badger finds no other");
                    expect(
                            helper,
                            !site.isShown(WreckLocator.locate(level, firstFinder)),
                            "nor does its locator, it reads %s",
                            WreckLocator.locate(level, firstFinder));
                    WreckLocator.Reading reading = WreckLocator.locate(level, secondFinder);
                    expect(
                            helper,
                            site.isShown(reading)
                                    && reading.whose() == WreckLocator.Whose.NOBODY
                                    && reading.chassis().equals(Optional.of(Chassis.BADGER.id())),
                            "the next crew's points to the shrine, it reads %s",
                            reading);
                    second.mock().teleportTo(level, site.middle(floor[0]).add(0, 0, 4.5), 180f, 0f);
                }
                case 2 -> {
                    if (server.getTickCount() % WreckTuning.DEFAULT.convoyTicks() != 0) {
                        return;
                    }
                    // On a record with no wreck before it, as an older world's: the Hauler's first may come in sight.
                    WorldData.with(
                            server,
                            ShrineData.TYPE,
                            new ShrineData(),
                            () -> ServerTickEvents.END_LEVEL_TICK.invoker().onEndTick(level));
                    expect(
                            helper,
                            podsOn(level, site.chunk(), site.band()).isEmpty(),
                            "none comes while somebody stands where it would, not even the first");
                    second.mock().teleportTo(level, site.near(), 0f, 0f);
                }
                case 3 -> {
                    if (!arrived(helper, there, waited, "the second crew")) {
                        return;
                    }
                    PodEntity found = only(helper, there);
                    expect(
                            helper,
                            Wrecks.isWreck(found)
                                    && PodComponents.registration(found).isEmpty()
                                    && found.position().distanceTo(site.middle(floor[0])) < 0.01,
                            "an unowned wreck lies on the shrine's own floor at %s, it is at %s",
                            site.middle(floor[0]),
                            found.position());
                    expect(
                            helper,
                            PodGrowth.of(found)
                                    .equals(new PodGrowth.State(
                                            HushTuning.DEFAULT.growth().cuts(), false)),
                            "it is grown in, whole, with the Hush asleep: %s",
                            PodGrowth.of(found));
                    expect(
                            helper,
                            level.getBlockState(site.offering(floor[0])).isAir(),
                            "the offering was the first crew's, there is %s",
                            level.getBlockState(site.offering(floor[0])));
                    second.mock().teleportTo(level, site.middle(floor[0]).add(0, 0, 3), 180f, 0f);
                    second.mock().player().attack(found);
                    expect(
                            helper,
                            PodGrowth.of(found).awake(),
                            "the first cut wakes the Hush for a crew that has not beaten it: %s",
                            PodGrowth.of(found));
                    PodComponents.register(found, second.charter());
                    found.discard();
                    second.mock().teleportTo(level, site.near(), 0f, 0f);
                }
                case 4 -> {
                    expect(helper, there.isEmpty(), "once one is theirs they find no other");
                    third.teleportTo(level, site.near(), 0f, 0f);
                }
                case 5 -> {
                    if (!arrived(helper, there, waited, "a player on no charter")) {
                        return;
                    }
                    PodEntity found = only(helper, there);
                    ShrineWreck.takeBack(level);
                    expect(helper, !found.isRemoved(), "nothing takes it back while somebody is due one");
                    List.of(first.mock(), second.mock(), third).forEach(MockPlayer::leave);
                    WorldData.with(server, CharterData.TYPE, new CharterData(), () -> ShrineWreck.takeBack(level));
                    expect(helper, found.isRemoved(), "with nobody due one it is taken off the shrine");
                    phase[0] = Integer.MAX_VALUE;
                    helper.succeed();
                    return;
                }
                default -> {
                    return;
                }
            }
            phase[0]++;
            since[0] = helper.getTick();
        });
    }

    /**
     * Where nothing of the shrine is left, as in a world whose Quiet is older than it, the rock is opened for the
     * Badger near the row its floor would have. What a player built there of another kind than the world's stays, and
     * whoever stands there reads why no wreck comes, while somebody is due one and not after.
     */
    @GameTest(environment = GROUND, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 12 * LOOKS)
    public void aShrineThatIsGoneStillGetsItsBadgerAndOneThatIsBuiltOnSaysWhyNot(GameTestHelper helper) {
        Site site = Site.of(helper);
        ServerLevel level = site.level();
        Crew crew = Crew.join(helper, "ShrineBuilder");
        MockPlayer next = MockPlayers.join(helper, "ShrineNext");
        // On no charter, but a spectator is due nothing.
        next.player().setGameMode(GameType.SPECTATOR);
        long[] told = {0};
        int[] row = {0};
        int[] phase = {0};
        long[] since = {0};
        FarChunks.Deadline deadline = FarChunks.deadline();
        TestTicks.each(helper, () -> {
            long waited = helper.getTick() - since[0];
            if (phase[0] > 0 && phase[0] < 4 && waited <= LOOKS) {
                return;
            }
            List<PodEntity> there = podsOn(level, site.chunk(), site.band());
            switch (phase[0]) {
                case 0 -> {
                    if (!site.isReady(helper, deadline)) {
                        return;
                    }
                    site.empty(helper);
                    row[0] = UnvisitedWrecks.shrine(level).orElseThrow().getY();
                    site.fillWithRock(row[0]);
                    site.fill(0, row[0] - Site.DEEP, 0, 0, row[0] + Site.HIGH, 0, Blocks.BRICKS);
                    crew.mock().teleportTo(level, site.near(), 0f, 0f);
                }
                case 1 -> {
                    expect(helper, there.isEmpty(), "no Badger comes where a player built");
                    crew.mock().teleportTo(level, site.middle(row[0]).add(0, 0, 7), 0f, 0f);
                }
                case 2 -> {
                    crew.mock().readSent();
                    expect(
                            helper,
                            timesTold(crew) > 0,
                            "whoever stands there reads why, they read %s",
                            crew.mock().actionBarMessages());
                    expect(
                            helper,
                            level.getBlockState(BadgerShrine.at(site.chunk(), 0, row[0], 0))
                                    .is(Blocks.BRICKS),
                            "what was built stays");
                    ShrineWreck.serve(level.getServer(), crew.charter());
                    told[0] = timesTold(crew);
                }
                case 3 -> {
                    crew.mock().readSent();
                    expect(
                            helper,
                            timesTold(crew) == told[0],
                            "with nobody due one nobody is told: %s times, then %s",
                            told[0],
                            timesTold(crew));
                    site.fillWithRock(row[0]);
                    crew.mock().teleportTo(level, site.near(), 0f, 0f);
                    next.player().setGameMode(GameType.CREATIVE);
                    next.teleportTo(level, site.near(), 0f, 0f);
                }
                case 4 -> {
                    if (!arrived(helper, there, waited, "a shrine that is gone")) {
                        return;
                    }
                    PodEntity found = only(helper, there);
                    expect(
                            helper,
                            found.position().distanceTo(site.middle(row[0])) < 0.01 && PodGrowth.holds(found),
                            "it lies grown in at %s, it is at %s",
                            site.middle(row[0]),
                            found.position());
                    phase[0] = Integer.MAX_VALUE;
                    helper.succeed();
                    return;
                }
                default -> {
                    return;
                }
            }
            phase[0]++;
            since[0] = helper.getTick();
        });
    }

    /**
     * No second Badger comes while the first lies somewhere: one that loads on the shrine is on its record from then
     * on, moved off it or not, and one last seen in ground that is loaded but does not tick is not taken for lost. In
     * ground that ticks and does not hold it, it is.
     */
    @GameTest(environment = RECORD, maxTicks = 2 * FarChunks.AWAIT_BUDGET_TICKS + 10 * LOOKS)
    public void noSecondBadgerComesWhileTheFirstLiesSomewhere(GameTestHelper helper) {
        Site site = Site.of(helper);
        ServerLevel level = site.level();
        Crew crew = Crew.join(helper, "ShrineRecord");
        // Two chunks past the ones that are held: loaded, and not ticking.
        ChunkPos edge = new ChunkPos(site.chunk().x() + 3, site.chunk().z());
        int[] floor = {0};
        PodEntity[] first = {null};
        int[] phase = {0};
        long[] since = {0};
        FarChunks.Deadline[] deadline = {FarChunks.deadline()};
        TestTicks.each(helper, () -> {
            long waited = helper.getTick() - since[0];
            if ((phase[0] == 1 || phase[0] == 2) && waited <= LOOKS) {
                return;
            }
            List<PodEntity> there = podsOn(level, site.chunk(), site.band());
            switch (phase[0]) {
                case 0 -> {
                    BlockPos beyond = edge.getMiddleBlockPosition(site.quiet().low() + 20);
                    boolean ready = LoadedBlocks.isLoaded(level, beyond) && level.areEntitiesLoaded(edge.pack());
                    if (!site.isReady(helper, deadline[0])) {
                        return;
                    }
                    deadline[0].await(helper, level, ready, () -> "the chunk " + edge + " is not loaded");
                    if (!ready) {
                        return;
                    }
                    floor[0] = site.empty(helper);
                    PodEntity wreck = TestEntities.create(PodRegistry.BADGER, level);
                    wreck.setPos(site.middle(floor[0]));
                    wreck.setHull(0f);
                    wreck.setNoGravity(true);
                    level.addFreshEntity(wreck);
                    first[0] = wreck;
                    TestCleanups.onFinish(helper, () -> {
                        wreck.discard();
                        // It was unloaded by hand, so no later removal takes its sighting off the map.
                        WreckSightings.forget(level.getServer(), wreck.getUUID());
                    });
                    // Out of the shrine's chunk, before the shrine is looked at with anybody by.
                    wreck.setPos(site.middle(floor[0]).add(14, 0, 0));
                    crew.mock().teleportTo(level, site.near(), 0f, 0f);
                }
                case 1 -> {
                    expect(helper, there.isEmpty(), "the one that loaded on the shrine holds it");
                    BlockPos beyond = edge.getMiddleBlockPosition(floor[0]);
                    first[0].setPos(Vec3.atCenterOf(beyond));
                    first[0].setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                    expect(
                            helper,
                            LoadedBlocks.isLoaded(level, beyond)
                                    && level.areEntitiesLoaded(edge.pack())
                                    && !level.isPositionEntityTicking(beyond),
                            "the chunk %s is loaded and does not tick",
                            edge);
                }
                case 2 -> {
                    expect(helper, there.isEmpty(), "ground that does not tick may hide it, so it holds the shrine");
                    FarChunks.force(helper, level, edge.x(), edge.z());
                    deadline[0] = FarChunks.deadline();
                }
                case 3 -> {
                    deadline[0].await(
                            helper, level, !there.isEmpty(), () -> "none came though ticking ground does not hold it");
                    if (there.isEmpty()) {
                        return;
                    }
                    only(helper, there);
                    phase[0] = Integer.MAX_VALUE;
                    helper.succeed();
                    return;
                }
                default -> {
                    return;
                }
            }
            phase[0]++;
            since[0] = helper.getTick();
        });
    }

    /**
     * A world from before the record: a charter counts as having had its Badger once one of its own loads, or from the
     * start of the server if it has lost one, and no other charter does. A record that cannot be read locks nobody out
     * and is written back as it was.
     */
    @GameTest
    public void aCharterOfAnOlderWorldThatHasOrLostABadgerHasHadOne(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        CharterId owner = CharterId.random();
        CharterId loser = CharterId.random();
        CharterId other = CharterId.random();
        PodEntity badger = TestEntities.create(PodRegistry.BADGER, level);
        badger.setPos(helper.absoluteVec(new Vec3(4, 2, 4)));
        PodComponents.register(badger, owner);
        WorldData.with(server, ShrineData.TYPE, new ShrineData(), () -> {
            expect(helper, !ShrineWreck.hasHadItsBadger(server, owner), "an older world has no record");
            expect(helper, ShrineWreck.isOfferingLeft(server), "and nobody has had a reason to take the offering");
            level.addFreshEntity(badger);
            expect(helper, ShrineWreck.hasHadItsBadger(server, owner), "a crew whose Badger loads has had one");
            expect(helper, !ShrineWreck.isOfferingLeft(server), "so its shrine's offering is not promised");
            TestLostPods.startWithALostBadger(server, loser);
            expect(helper, ShrineWreck.hasHadItsBadger(server, loser), "a crew that lost its Badger has had one");
            expect(helper, !ShrineWreck.hasHadItsBadger(server, other), "no other crew has");
        });
        badger.discard();
        JsonObject newer = ShrineData.CODEC
                .encodeStart(JsonOps.INSTANCE, new ShrineData())
                .getOrThrow()
                .getAsJsonObject();
        newer.addProperty("version", 99);
        ShrineData unreadable = ShrineData.CODEC.parse(JsonOps.INSTANCE, newer).getOrThrow();
        WorldData.with(server, ShrineData.TYPE, unreadable, () -> {
            ShrineWreck.serve(server, other);
            expect(helper, !ShrineWreck.hasHadItsBadger(server, other), "an unreadable record holds no crew back");
        });
        JsonElement written =
                ShrineData.CODEC.encodeStart(JsonOps.INSTANCE, unreadable).getOrThrow();
        expect(helper, written.equals(newer), "it is written back as it was, not as %s", written);
        helper.succeed();
    }

    /** The one pod on the shrine: with two of them there no test could say which it means. */
    private static PodEntity only(GameTestHelper helper, List<PodEntity> there) {
        expect(helper, there.size() == 1, "one Badger lies on the shrine, %s do", there.size());
        return there.getFirst();
    }

    private static long timesTold(Crew crew) {
        return crew.mock().actionBarMessages().stream()
                .filter(line -> line.getContents() instanceof TranslatableContents said
                        && said.getKey().equals("message.deepcharter.shrine.built_on"))
                .count();
    }

    private static boolean arrived(GameTestHelper helper, List<PodEntity> there, long waited, String who) {
        expect(helper, there.size() <= 1, "one Badger lies on the shrine, %s do", there.size());
        if (there.isEmpty() && waited > LOOKS) {
            throw failure(helper, "no Badger was set on the shrine for %s in %s ticks", who, waited);
        }
        return !there.isEmpty();
    }

    /** A player on a charter of their own, in creative so that the rock and the Hush do them no harm. */
    private record Crew(MockPlayer mock, CharterId charter) {
        static Crew join(GameTestHelper helper, String name) {
            MockPlayer mock = MockPlayers.join(helper, name);
            mock.player().setGameMode(GameType.CREATIVE);
            return new Crew(mock, TestCharters.found(helper, helper.getLevel().getServer(), mock.player()));
        }
    }

    /** The one shrine of the sample world, held loaded, and put back as the world laid it when the test ends. */
    private record Site(ServerLevel level, LayerChain.Band band, ChunkPos chunk) {
        /** Rows under and over the clearing's floor that a test may change. */
        static final int DEEP = 9;

        static final int HIGH = 16;

        static Site of(GameTestHelper helper) {
            ServerLevel level = TestLayers.level(helper, BadgerShrine.LAYER);
            ChunkPos chunk = BadgerShrine.chunk(level.getSeed());
            FarChunks.overBlocks(
                            level,
                            chunk.getMinBlockX() - 16,
                            chunk.getMinBlockZ() - 16,
                            chunk.getMaxBlockX() + 16,
                            chunk.getMaxBlockZ() + 16)
                    .forEach(at -> FarChunks.force(helper, level, at.chunkX(), at.chunkZ()));
            return new Site(level, TestLayers.band(level, BadgerShrine.LAYER), chunk);
        }

        private Zones.Span quiet() {
            return Zones.span(band, BadgerShrine.ZONE);
        }

        /** Whether the shrine's chunk ticks and the row a locator reads is worked out. */
        boolean isReady(GameTestHelper helper, FarChunks.Deadline deadline) {
            boolean ready = ticking(level, chunk, quiet())
                    && UnvisitedWrecks.shrine(level).isPresent();
            deadline.await(helper, level, ready, () -> "the shrine's chunk " + chunk + " does not tick");
            return ready;
        }

        /** Takes any wreck off, has the test put the shrine back with a new one on it, and answers its floor. */
        int empty(GameTestHelper helper) {
            int floor = BadgerWreck.laidFloor(level, quiet()).orElseThrow();
            podsOn(level, chunk, band).forEach(PodEntity::discard);
            Map<BlockPos, BlockState> was = new HashMap<>();
            BlockPos.betweenClosed(
                            BadgerShrine.at(chunk, -7, floor - DEEP - 6, -7),
                            BadgerShrine.at(chunk, 6, floor + HIGH + 6, 6))
                    .forEach(at -> was.put(at.immutable(), level.getBlockState(at)));
            TestCleanups.onFinish(helper, () -> {
                podsOn(level, chunk, band).forEach(PodEntity::discard);
                was.forEach((at, state) -> level.setBlock(at, state, QUIETLY));
                PodEntity wreck = TestEntities.create(PodRegistry.BADGER, level);
                wreck.setPos(middle(floor));
                wreck.setHull(0f);
                level.addFreshEntity(wreck);
            });
            return floor;
        }

        /** The place the wreck's underside is centred on, on a floor whose lowest row of air is {@code floor}. */
        Vec3 middle(int floor) {
            return Vec3.atLowerCornerOf(BadgerShrine.at(chunk, 0, floor, 0));
        }

        BlockPos offering(int floor) {
            return BadgerShrine.at(chunk, BadgerShrine.OFFERING_U, floor - 1, BadgerShrine.OFFERING_V);
        }

        /** Near enough for a wreck to be set, and too far off to see it come. */
        Vec3 near() {
            return Vec3.atLowerCornerOf(UnvisitedWrecks.shrine(level).orElseThrow())
                    .add(WreckTuning.DEFAULT.convoyUnseen() + 12, 0, 0);
        }

        /** A pod of {@code crew} with the best locator, 100 blocks east of the shrine, not in the world. */
        PodEntity finder(Crew crew) {
            PodEntity finder = TestEntities.create(PodRegistry.PROSPECTOR, level);
            finder.setPos(Vec3.atCenterOf(BadgerShrine.at(chunk, 100, quiet().low() + 20, 0)));
            ScannerPods.fit(level.getServer(), crew.mock().player(), finder, ComponentTrack.LOCATOR, 2);
            return finder;
        }

        /** Whether {@code reading}, a finder's, is of the shrine. */
        boolean isShown(WreckLocator.Reading reading) {
            return reading.found() && reading.dx() == -100 && reading.dz() == 0;
        }

        void fill(int fromU, int fromY, int fromV, int toU, int toY, int toV, Block with) {
            BlockPos.betweenClosed(BadgerShrine.at(chunk, fromU, fromY, fromV), BadgerShrine.at(chunk, toU, toY, toV))
                    .forEach(at -> level.setBlock(at, with.defaultBlockState(), QUIETLY));
        }

        /** Fills the clearing with rock, and in it what the zones' fill sets: company rock, an ore, gas and lava. */
        void fillWithRock(int floor) {
            List<Block> set = List.of(
                    HazardBlocks.COMPANY_ROCK,
                    OreRegistry.block(OreType.PLATINIUM),
                    HazardBlocks.GAS_POCKET,
                    Blocks.LAVA);
            int cell = 0;
            for (BlockPos at : BlockPos.betweenClosed(
                    BadgerShrine.at(chunk, -5, floor - DEEP, -5), BadgerShrine.at(chunk, 4, floor + HIGH, 4))) {
                Block block = cell % 3 == 0 ? set.get(cell / 3 % set.size()) : LayerBlocks.groundOf(level, at.getY());
                level.setBlock(at, block.defaultBlockState(), QUIETLY);
                cell++;
            }
        }
    }
}
