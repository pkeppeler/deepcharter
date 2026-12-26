package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.hush.HushTuning;
import io.github.pkeppeler.deepcharter.handbook.NoteBlock;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.layer.BadgerShrine;
import io.github.pkeppeler.deepcharter.layer.BadgerWreck;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.pod.BadgerTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodGrowth;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the Badger (#2164): its three seats, its tier cap, its lean toward the drill measured on real
 * pods, its shrine in the Quiet (one per world, with the wreck on it), its restore and the parts that move onto it (the
 * move is in {@code MovePartsTest}).
 */
public class BadgerChassisTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(BadgerChassisTest.class);
    private static final AtomicInteger CHARTERS = new AtomicInteger();
    private static final int DRILL_MARGIN_TICKS = 1500;
    private static final int DRILL_TICKS = FarChunks.AWAIT_BUDGET_TICKS + DRILL_MARGIN_TICKS;
    /** The two bores of the lean's measure, in layer 1: a Badger's, and a Prospector's beside it. */
    private static final int BORE_X = 21000;

    private static final int PROSPECTOR_BORE_X = 21032;
    private static final int BORE_Z = 3000;
    private static final int BORE_FLOOR = TestLayers.worldY(1, 60);
    private static final int BORE_DEPTH = 3;
    /** The first load, then two trips out of memory and back, each with its own deadline. */
    private static final int SHRINE_TICKS = 5 * FarChunks.AWAIT_BUDGET_TICKS + 2000;

    /** The growth of the shrine's wreck as the test leaves it for the reload: partly cut, with the Hush awake. */
    private static final PodGrowth.State CUT = new PodGrowth.State(7, true);

    private static final long PRICE = 8_000;
    private static final Item FERMIUM = OreRegistry.item(BadgerShrine.OFFERING);
    /** How far into a neighbour of the shrine's chunk the test looks for a kneeling shape: none should stand there. */
    private static final int NEIGHBOURS = 1;

    @GameTest
    public void theBadgerHasThreeSeatsAFourWideBoxAndTakesPartsUpToTierFour(GameTestHelper helper) {
        CharterId charter = charter(helper);
        PodEntity badger = helper.spawn(PodRegistry.BADGER, 3, 2, 3);
        PodEntity prospector = helper.spawn(PodRegistry.PROSPECTOR, 7, 2, 7);
        try {
            expect(
                    helper,
                    badger.chassis() == Chassis.BADGER && badger.chassis().seats() == PodSeat.OPERATOR.ordinal() + 1,
                    "a Badger has 3 seats, the third the operator's, it has %s",
                    badger.chassis());
            expect(
                    helper,
                    badger.getBbWidth() == 3.9f && badger.getBbHeight() == 2.9f,
                    "the Badger's hitbox is 3.9 x 2.9, it is %s x %s",
                    badger.getBbWidth(),
                    badger.getBbHeight());
            PodComponents.register(badger, charter);
            PodComponents.register(prospector, charter);
            for (PodEntity pod : List.of(badger, prospector)) {
                PodComponents.install(
                        pod, ComponentItems.mint(helper.getLevel().getServer(), ComponentTrack.HULL, 5, charter));
            }
            expect(
                    helper,
                    PodComponents.effectiveTier(badger, ComponentTrack.HULL) == 4
                            && PodComponents.effectiveTier(prospector, ComponentTrack.HULL) == 3,
                    "a tier 5 hull works at tier 4 on a Badger and 3 on a Prospector, it works at %s and %s",
                    PodComponents.effectiveTier(badger, ComponentTrack.HULL),
                    PodComponents.effectiveTier(prospector, ComponentTrack.HULL));
            expect(
                    helper,
                    PodStats.of(badger).maxHull() > PodStats.of(prospector).maxHull(),
                    "the Badger's tier 4 hull is stronger than the Prospector's tier 3: %s against %s",
                    PodStats.of(badger).maxHull(),
                    PodStats.of(prospector).maxHull());
            expect(
                    helper,
                    PodComponents.registration(badger).orElseThrow().serial().startsWith("BADGER-"),
                    "a Badger's serial starts with BADGER, it is %s",
                    PodComponents.registration(badger).orElseThrow().serial());
            helper.succeed();
        } finally {
            badger.discard();
            prospector.discard();
        }
    }

    /**
     * Seats are boarding order: the first aboard pilots, the second navigates and the third operates, a fourth finds no
     * seat, and when the pilot gets off the other two each move up a seat.
     */
    @GameTest
    public void threePlayersTakeThePilotsTheNavigatorsAndTheOperatorsSeatInTurn(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.BADGER, 4, 2, 4);
        MockPlayer pilot = MockPlayers.join(helper, "BadgerPilot");
        MockPlayer navigator = MockPlayers.join(helper, "BadgerNavigator");
        MockPlayer operator = MockPlayers.join(helper, "BadgerOperator");
        MockPlayer fourth = MockPlayers.join(helper, "BadgerStowaway");
        try {
            expect(
                    helper,
                    pilot.player().startRiding(pod)
                            && navigator.player().startRiding(pod)
                            && operator.player().startRiding(pod),
                    "all three seats of a Badger take a rider");
            expect(
                    helper,
                    !fourth.player().startRiding(pod) && pod.getPassengers().size() == 3,
                    "a fourth player cannot board a Badger: %s ride it",
                    pod.getPassengers().size());
            expectSeats(helper, pod, pilot.player(), navigator.player(), operator.player());
            expect(
                    helper,
                    PodSeat.isOperator(pod, operator.player()) && !PodSeat.isNavigator(pod, operator.player()),
                    "the third aboard is the operator, not a second navigator");
            pilot.player().stopRiding();
            expect(
                    helper,
                    PodSeat.find(pod, navigator.player()).equals(Optional.of(PodSeat.PILOT))
                            && PodSeat.find(pod, operator.player()).equals(Optional.of(PodSeat.NAVIGATOR))
                            && pod.getControllingPassenger() == navigator.player(),
                    "with the pilot off, the navigator pilots and the operator navigates: %s and %s",
                    PodSeat.find(pod, navigator.player()),
                    PodSeat.find(pod, operator.player()));
            helper.succeed();
        } finally {
            pod.ejectPassengers();
            pod.discard();
        }
    }

    private static void expectSeats(
            GameTestHelper helper, PodEntity pod, Player pilot, Player navigator, Player operator) {
        expect(
                helper,
                PodSeat.find(pod, pilot).equals(Optional.of(PodSeat.PILOT))
                        && PodSeat.find(pod, navigator).equals(Optional.of(PodSeat.NAVIGATOR))
                        && PodSeat.find(pod, operator).equals(Optional.of(PodSeat.OPERATOR))
                        && pod.getControllingPassenger() == pilot,
                "the first aboard pilots, the second navigates and the third operates: %s, %s and %s",
                PodSeat.find(pod, pilot),
                PodSeat.find(pod, navigator),
                PodSeat.find(pod, operator));
    }

    /**
     * The lean toward the drill (SPEC section 7), measured in the player's units: a Badger and a Prospector, each on
     * its stock drill, bore three slabs of stone at the same depth side by side, and the Badger takes its share of the
     * Prospector's time ({@link BadgerTuning#drillTimeShare}), within a tick a slab. The stats say the same.
     */
    @GameTest(maxTicks = DRILL_TICKS)
    public void aBadgerBoresEachSlabInItsShareOfAProspectorsTime(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        float share = BadgerTuning.DEFAULT.drillTimeShare();
        MockPlayer badgerPilot = MockPlayers.join(helper, "BadgerBorer");
        MockPlayer prospectorPilot = MockPlayers.join(helper, "ProspectorBorer");
        Bore badger = new Bore(level, PodRegistry.BADGER, BORE_X, badgerPilot);
        Bore prospector = new Bore(level, PodRegistry.PROSPECTOR, PROSPECTOR_BORE_X, prospectorPilot);
        badger.carve();
        prospector.carve();
        // Both rooms tick before either pod starts, so neither is timed while its chunk waits.
        int[] ready = {0};
        FarChunks.awaitEntityTicking(
                helper,
                level,
                List.of(new BlockPos(BORE_X, BORE_FLOOR, BORE_Z), new BlockPos(PROSPECTOR_BORE_X, BORE_FLOOR, BORE_Z)),
                column -> {
                    if (++ready[0] < 2) {
                        return;
                    }
                    badger.start(helper);
                    prospector.start(helper);
                    float badgerTicks = PodStats.of(badger.pod).ticksPerHardness();
                    float prospectorTicks = PodStats.of(prospector.pod).ticksPerHardness();
                    expect(
                            helper,
                            Math.abs(badgerTicks - share * prospectorTicks) < 1e-4,
                            "a Badger's drill takes %s of a Prospector's time per hardness: %s against %s",
                            share,
                            badgerTicks,
                            prospectorTicks);
                });
        TestTicks.each(helper, () -> {
            badger.check(helper);
            prospector.check(helper);
            if (badger.done < 0 || prospector.done < 0) {
                return;
            }
            long badgerTime = badger.done - badger.started;
            long prospectorTime = prospector.done - prospector.started;
            LOGGER.info(
                    "[badger-lean] {} slabs of stone: Badger {} s, Prospector {} s",
                    BORE_DEPTH,
                    badgerTime / 20.0,
                    prospectorTime / 20.0);
            expect(
                    helper,
                    Math.abs(badgerTime - share * prospectorTime) <= BORE_DEPTH + 1,
                    "a Badger bores %s slabs in %s of a Prospector's time: %s ticks against %s",
                    BORE_DEPTH,
                    share,
                    badgerTime,
                    prospectorTime);
            badger.pod.discard();
            prospector.pod.discard();
            helper.succeed();
        });
    }

    /** One pod boring {@link #BORE_DEPTH} slabs down from a room of its own, and the ticks it took. */
    private static final class Bore {
        private final ServerLevel level;
        private final int x;
        private final MockPlayer pilot;
        private final PodEntity pod;
        private long started = -1;
        private long done = -1;

        Bore(ServerLevel level, EntityType<PodEntity> type, int x, MockPlayer pilot) {
            this.level = level;
            this.pod = TestEntities.create(type, level);
            this.x = x;
            this.pilot = pilot;
        }

        void carve() {
            RoomCarver.carve(level, x - 6, x + 6, BORE_FLOOR - 8, BORE_FLOOR - 1, BORE_Z - 6, BORE_Z + 6, Blocks.STONE);
            RoomCarver.carve(level, x - 6, x + 6, BORE_FLOOR, BORE_FLOOR + 10, BORE_Z - 6, BORE_Z + 6, Blocks.AIR);
        }

        void start(GameTestHelper helper) {
            Vec3 at = new Vec3(x, BORE_FLOOR, BORE_Z);
            pilot.teleportTo(level, at, 0f, 0f);
            pod.setPos(at);
            level.addFreshEntity(pod);
            pod.setFuel(100f);
            expect(
                    helper,
                    pilot.player().startRiding(pod),
                    "the pilot could not board the %s",
                    pod.chassis().id());
            pilot.setInput(SPRINT);
            started = helper.getTick();
        }

        void check(GameTestHelper helper) {
            if (started < 0 || done >= 0) {
                return;
            }
            if (pod.getY() <= BORE_FLOOR - BORE_DEPTH + 0.01 && pod.onGround()) {
                done = helper.getTick();
                pilot.releaseInput();
            }
        }
    }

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
                PodComponents.register(wreck, charter(helper));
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
     * A Badger restores for $8,000 and 1 Fermium, takes the charter's next BADGER serial and is whole; short of the
     * Fermium it is refused and nothing is spent.
     */
    @GameTest(maxTicks = FoundingMoleHangarTest.MAX_TICKS)
    public void restoringABadgerCostsEightThousandAndOneFermiumAndRegistersIt(GameTestHelper helper) {
        FoundingMoleHangarTest.inTheHangar(
                helper,
                before -> FoundingMoleHangarTest.withFreshWorld(helper, () -> {
                    FoundingMoleHangarTest.foundTheHangar(helper);
                    MockPlayer owner = FoundingMoleHangarTest.member(helper, "BadgerRestorer");
                    BlockPos console = FoundingMoleHangarTest.console(helper, owner);
                    CharterId charter =
                            FoundingMoleHangarTest.charterOf(helper, owner).id();
                    PodEntity wreck = helper.spawn(PodRegistry.BADGER, new Vec3(6, 2, 6));
                    wreck.damageHull(wreck.maxHull());
                    FoundingMoleHangarTest.deposit(helper, owner, FoundingMoleHangarTest.RICH);

                    FoundingMoleHangarTest.expectRefused(
                            helper,
                            FoundingMoleHangarTest.act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring a Badger with no Fermium");
                    expect(
                            helper,
                            Wrecks.isWreck(wreck)
                                    && FoundingMoleHangarTest.balance(helper, owner) == FoundingMoleHangarTest.RICH,
                            "a refused restore spends nothing and leaves the wreck: balance %s",
                            FoundingMoleHangarTest.balance(helper, owner));

                    FoundingMoleHangarTest.give(owner.player(), FERMIUM, 2);
                    FoundingMoleHangarTest.expectDone(
                            helper,
                            FoundingMoleHangarTest.act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring the Badger");
                    expect(
                            helper,
                            FoundingMoleHangarTest.balance(helper, owner) == FoundingMoleHangarTest.RICH - PRICE,
                            "restoring a Badger costs $8,000, the account holds %s",
                            FoundingMoleHangarTest.balance(helper, owner));
                    expect(
                            helper,
                            FoundingMoleHangarTest.count(owner.player(), FERMIUM) == 1,
                            "restoring a Badger uses up 1 Fermium, the player holds %s",
                            FoundingMoleHangarTest.count(owner.player(), FERMIUM));
                    expect(
                            helper,
                            !Wrecks.isWreck(wreck) && wreck.hull() == wreck.maxHull(),
                            "the restored Badger is whole: hull %s of %s",
                            wreck.hull(),
                            wreck.maxHull());
                    PodComponents.Registration registration = PodComponents.registration(wreck)
                            .orElseThrow(() -> failure(helper, "the restored Badger should be registered"));
                    expect(
                            helper,
                            registration.owner().equals(charter)
                                    && registration.serial().startsWith("BADGER-"),
                            "the Badger is registered to the restoring charter under a BADGER serial, it is %s",
                            registration);
                    wreck.discard();
                    FoundingMoleHangarTest.clearFloor(helper);
                    helper.succeed();
                }));
    }

    private static CharterId charter(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        UUID founder = UUID.randomUUID();
        if (Charters.found(server, founder, "Badger " + CHARTERS.incrementAndGet())
                .isPresent()) {
            throw failure(helper, "founding a charter should succeed");
        }
        return Charters.charterOfOrThrow(server, founder).orElseThrow().id();
    }
}
