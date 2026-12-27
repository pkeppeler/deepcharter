package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.Drifter;
import io.github.pkeppeler.deepcharter.creature.DrifterAlarm;
import io.github.pkeppeler.deepcharter.creature.listener.Listener;
import io.github.pkeppeler.deepcharter.creature.listener.Listener.Phase;
import io.github.pkeppeler.deepcharter.creature.listener.ListenerLandings;
import io.github.pkeppeler.deepcharter.creature.listener.ListenerTuning;
import io.github.pkeppeler.deepcharter.creature.listener.Listeners;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.CrystalSpireFeature;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodDrill;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.BoreBot;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.IsolatedBatches;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for where Listeners stand (#928), in the Lattice as it generates and through the level's own tick:
 * beside crystal, at the same places when a crew comes back, and never beside what somebody built. The second test
 * holds each rule of where one may stand by itself, in rooms built for it. The last digs as a crew does and counts how
 * often one wakes; {@value #DIGS_ENV}{@code =<minutes>} makes it a measurement, whose lines start with {@code
 * [listener]}.
 */
public class ListenerStandsTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(ListenerStandsTest.class);
    private static final String DIGS_ENV = "DEEPCHARTER_LISTENER_DIGS";
    /** {@code 1} digs with a damped head. */
    private static final String DAMPED_ENV = "DEEPCHARTER_LISTENER_DAMPED";

    /** The zone to dig, {@code 0} the Geode Fields. */
    private static final String ZONE_ENV = "DEEPCHARTER_LISTENER_ZONE";

    private static final int LAYER = 5;
    private static final int GROUND = 2560;
    private static final int GROUND_Z = 2080;
    private static final int SIDE = 10;
    private static final int GROUNDS = 4;
    private static final int GROUND_STEP = 16;
    /** Ticks in which every cell round a person has been looked at. */
    private static final int FILLED = 600;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 200_000;

    private static void spawnMobs(GameTestHelper helper, boolean on) {
        helper.getLevel()
                .getServer()
                .getGameRules()
                .set(GameRules.SPAWN_MOBS, on, helper.getLevel().getServer());
    }

    private static List<BlockPos> ground(int index) {
        List<BlockPos> chunks = new ArrayList<>();
        for (int x = 0; x < SIDE; x++) {
            for (int z = 0; z < SIDE; z++) {
                chunks.add(new BlockPos((GROUND + index * GROUND_STEP + x) << 4, 0, (GROUND_Z + z) << 4));
            }
        }
        return chunks;
    }

    private static Vec3 middle(int index, int y) {
        return new Vec3(((GROUND + index * GROUND_STEP + SIDE / 2) << 4) + 0.5, y, ((GROUND_Z + SIDE / 2) << 4) + 0.5);
    }

    private static Set<BlockPos> standing(ServerLevel level) {
        Set<BlockPos> at = new HashSet<>();
        level.getEntities(CreatureRegistry.LISTENER, listener -> listener.phase() == Phase.STAND)
                .forEach(listener -> at.add(listener.blockPosition()));
        return at;
    }

    /** In each zone the tick puts some up, each beside crystal and no more than the zone holds. */
    @GameTest(environment = IsolatedBatches.LISTENER_STANDS, maxTicks = MAX_TICKS)
    public void theyStandBesideCrystalAndComeBackToTheirPlaces(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, LAYER);
        LayerChain.Band band = TestLayers.band(level, LAYER);
        MockPlayer mock = MockPlayers.join(helper, "listener-stands");
        mock.player().setGameMode(GameType.CREATIVE);
        TestCleanups.onFinish(helper, () -> spawnMobs(helper, false));
        boolean[] ready = {false};
        Map<Integer, Set<BlockPos>> seen = new HashMap<>();
        BlockPos[] built = {null};
        BlockPos[] broken = {null};
        boolean[] off = {false};
        int[] came = {0};
        Difficulty usual = level.getDifficulty();
        TestCleanups.onFinish(helper, () -> level.getServer().setDifficulty(usual, true));
        FarChunks.awaitAllEntityTicking(helper, level, ground(0), () -> ready[0] = true);
        TestTicks.each(helper, () -> {
            if (off[0]) {
                came[0] += level.getEntities(CreatureRegistry.LISTENER, one -> true)
                        .size();
            }
        });
        Zones.Span top = Zones.span(band, 0);
        // With the rule off, and then on Peaceful, none comes at all, not for a tick.
        var sequence = helper.startSequence()
                .thenWaitUntil(() -> expect(helper, ready[0], "the ground is not ready"))
                .thenExecute(() -> {
                    spawnMobs(helper, false);
                    mock.teleportTo(level, middle(0, (top.low() + top.high()) / 2), 0f, 0f);
                    off[0] = true;
                })
                .thenIdle(FILLED / 2)
                .thenExecute(() -> {
                    expect(helper, came[0] == 0, "with spawn_mobs off none stands, %s did", came[0]);
                    level.getServer().setDifficulty(Difficulty.PEACEFUL, true);
                    spawnMobs(helper, true);
                })
                .thenIdle(FILLED / 2)
                .thenExecute(() -> {
                    expect(helper, came[0] == 0, "on Peaceful none stands, %s did", came[0]);
                    off[0] = false;
                    level.getServer().setDifficulty(usual, true);
                });
        for (int zone = 0; zone < Zones.count(LAYER); zone++) {
            int z = zone;
            Zones.Span rows = Zones.span(band, zone);
            sequence = sequence.thenExecute(() ->
                            mock.teleportTo(level, middle(0, (rows.low() + rows.high()) / 2), 0f, 0f))
                    .thenIdle(FILLED)
                    .thenExecute(() -> {
                        Set<BlockPos> at = standing(level);
                        seen.put(z, at);
                        long here = at.stream()
                                .filter(pos -> Zones.index(band, pos.getY()) == z)
                                .count();
                        LOGGER.info("[listener] zone {}: {} stand in it, {} in all: {}", z, here, at.size(), at);
                        for (BlockPos pos : at) {
                            boolean crystal = BlockPos.betweenClosedStream(pos.offset(-3, -1, -3), pos.offset(3, 2, 3))
                                    .anyMatch(cell -> level.getBlockState(cell).is(PodDrill.RINGING));
                            expect(helper, crystal, "one stands at %s with no crystal by it", pos);
                        }
                    });
        }
        sequence.thenExecute(() -> {
                    // One is blown up, and none comes to its place, though by every other rule one may.
                    Set<BlockPos> last = seen.getOrDefault(Zones.count(LAYER) - 1, Set.of());
                    // A broken one raises the alarm of its zone.
                    TestCleanups.onFinish(helper, () -> last.forEach(pos -> DrifterAlarm.end(level, pos.getY())));
                    for (BlockPos pos : last) {
                        AABB round = AABB.ofSize(Vec3.atCenterOf(pos), 1, 1, 1);
                        PodCharge.hurtCreatures(level, round, 4);
                        PodCharge.hurtCreatures(level, round, 4);
                        if (Listeners.mayStand(level, pos)) {
                            broken[0] = pos;
                            break;
                        }
                    }
                    expect(helper, broken[0] != null, "one may stand again at none of %s", last);
                })
                .thenIdle(100)
                .thenExecute(() -> {
                    expect(helper, Listeners.mayStand(level, broken[0]), "one may still stand at %s", broken[0]);
                    expect(
                            helper,
                            !standing(level).contains(broken[0]),
                            "one stands again at %s, where one has just been broken",
                            broken[0]);
                    // Somebody builds beside one of the last zone's while everybody is away.
                    Set<BlockPos> last = standing(level);
                    last.retainAll(seen.getOrDefault(Zones.count(LAYER) - 1, Set.of()));
                    expect(helper, last.size() >= 2, "the test needs two that stand, there are %s", last);
                    built[0] = last.iterator().next();
                    mock.teleportTo(level, middle(0, TestLayers.worldY(4, 60)), 0f, 0f);
                    level.setBlock(
                            built[0].offset(2, 3, 0), Blocks.COBBLESTONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                })
                .thenIdle(100)
                .thenExecute(() -> {
                    expect(helper, standing(level).isEmpty(), "nobody is near, and %s stand", standing(level));
                    Zones.Span rows = Zones.span(band, Zones.count(LAYER) - 1);
                    mock.teleportTo(level, middle(0, (rows.low() + rows.high()) / 2), 0f, 0f);
                })
                .thenIdle(FILLED)
                .thenExecute(() -> {
                    Set<BlockPos> again = standing(level);
                    Set<BlockPos> before = new HashSet<>(seen.getOrDefault(Zones.count(LAYER) - 1, Set.of()));
                    expect(helper, !again.contains(built[0]), "one stands beside what somebody built at %s", built[0]);
                    before.retainAll(again);
                    expect(helper, !before.isEmpty(), "none came back to its place: %s", again);
                    mock.leave();
                    helper.succeed();
                });
    }

    /** Blocks round a patch's middle that are the layer's own rock, and those of them that are open. */
    private static final int PATCH = 7;

    private static final int PATCH_OPEN = 4;

    /** A room of the layer's rock over a floor of crystal in the middle of {@code chunk}: one may stand in it. */
    private static BlockPos patch(ServerLevel level, ChunkPos chunk, int y) {
        BlockPos middle = new BlockPos(chunk.getMinBlockX() + 8, y, chunk.getMinBlockZ() + 8);
        for (BlockPos cell :
                BlockPos.betweenClosed(middle.offset(-PATCH, -PATCH, -PATCH), middle.offset(PATCH, PATCH, PATCH))) {
            int across = Math.max(Math.abs(cell.getX() - middle.getX()), Math.abs(cell.getZ() - middle.getZ()));
            int up = cell.getY() - middle.getY();
            boolean open = across <= PATCH_OPEN && up >= 0 && up <= PATCH_OPEN;
            boolean floor = across <= PATCH_OPEN && up == -1;
            level.setBlock(
                    cell,
                    (open ? Blocks.AIR : floor ? LayerBlocks.LATTICE_CRYSTAL : LayerBlocks.HORNFELS)
                            .defaultBlockState(),
                    Block.UPDATE_CLIENTS);
        }
        return middle;
    }

    /**
     * Each rule by itself, in rooms made for it in the Singing Halls: one may stand there, and not once somebody sees
     * the place, built beside it or came down near it, not where as many stand as may, and not in a clearing. Where a
     * crew came down is kept with the world.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void eachRuleAloneKeepsOneFromStanding(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, LAYER);
        Zones.Span rows = Zones.span(TestLayers.band(level, LAYER), 1);
        int y = (rows.low() + rows.high()) / 2;
        ListenerTuning.Stands tuning = ListenerTuning.DEFAULT.stands();
        MockPlayer mock = MockPlayers.join(helper, "listener-rules");
        mock.player().setGameMode(GameType.CREATIVE);
        List<ChunkPos> clearing = new ArrayList<>();
        List<ChunkPos> plain = new ArrayList<>();
        ground(1).stream()
                .map(ChunkPos::containing)
                .forEach(chunk -> (CrystalSpireFeature.clearing(level.getSeed(), chunk) ? clearing : plain).add(chunk));
        Vec3 away = middle(1, TestLayers.worldY(4, 60));
        BlockPos[] at = {null, null, null};
        boolean[] ready = {false};
        FarChunks.awaitAllEntityTicking(helper, level, ground(1), () -> {
            at[0] = patch(level, plain.getFirst(), y);
            // Farther from the first than a landing or the count reaches.
            at[1] = patch(level, plain.getLast(), y);
            at[2] = patch(level, clearing.getFirst(), y);
            mock.teleportTo(level, away, 0f, 0f);
            ready[0] = true;
        });
        helper.startSequence()
                .thenWaitUntil(() -> expect(helper, ready[0], "the ground is not ready"))
                .thenIdle(5)
                .thenExecute(() -> {
                    double apart = Math.sqrt(at[0].distSqr(at[1]));
                    expect(helper, apart > Math.max(tuning.landingBlocks(), tuning.mostBlocks()) + 20, "%s", apart);
                    expect(helper, Listeners.mayStand(level, at[0]), "one may stand in the first room");
                    expect(helper, Listeners.mayStand(level, at[1]), "and in the second");
                    expect(helper, !Listeners.mayStand(level, at[2]), "but not in a clearing at %s", at[2]);

                    BlockPos wall = at[0].offset(PATCH_OPEN + 1, 1, 0);
                    level.setBlock(wall, Blocks.COBBLESTONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                    expect(helper, !Listeners.mayStand(level, at[0]), "somebody has built beside it");
                    level.setBlock(wall, LayerBlocks.HORNFELS.defaultBlockState(), Block.UPDATE_CLIENTS);
                    expect(helper, Listeners.mayStand(level, at[0]), "and taken it away");

                    List<Listener> others = new ArrayList<>();
                    int most = tuning.most().get(1);
                    for (int n = 0; n < most; n++) {
                        expect(helper, Listeners.mayStand(level, at[0]), "with %s near there is room for one more", n);
                        others.add(Listeners.stage(level, Vec3.atBottomCenterOf(at[0].offset(n % 4, 0, 2))));
                    }
                    expect(helper, !Listeners.mayStand(level, at[0]), "%s stand near, and that is all", most);
                    expect(helper, Listeners.mayStand(level, at[1]), "far off they do not count");
                    others.forEach(Listener::discard);
                    expect(helper, Listeners.mayStand(level, at[0]), "those that are gone do not count");

                    mock.teleportTo(level, Vec3.atBottomCenterOf(at[0].offset(3, 0, 3)), 0f, 0f);
                    expect(helper, !Listeners.mayStand(level, at[0]), "somebody would see it appear");
                })
                // From layer 4 to layer 5 in one step: with the next ticks a crew has come down.
                .thenIdle(5)
                .thenExecute(() -> mock.teleportTo(level, away, 0f, 0f))
                .thenIdle(5)
                .thenExecute(() -> {
                    expect(helper, !Listeners.mayStand(level, at[0]), "a crew came down beside it");
                    expect(helper, Listeners.mayStand(level, at[1]), "and far from the second");
                    var written = ListenerLandings.CODEC
                            .encodeStart(
                                    NbtOps.INSTANCE,
                                    level.getServer().getDataStorage().computeIfAbsent(ListenerLandings.TYPE))
                            .getOrThrow();
                    ListenerLandings read = ListenerLandings.CODEC
                            .parse(NbtOps.INSTANCE, written)
                            .getOrThrow();
                    WorldData.with(
                            level.getServer(),
                            ListenerLandings.TYPE,
                            read,
                            () -> expect(
                                    helper,
                                    !Listeners.mayStand(level, at[0]),
                                    "the landing is lost by a save and a load: %s",
                                    written));
                    WorldData.with(
                            level.getServer(),
                            ListenerLandings.TYPE,
                            new ListenerLandings(),
                            () -> expect(
                                    helper, Listeners.mayStand(level, at[0]), "without the landing one may stand"));
                    UnreadableChecks.assertSavedDataNoThrow(
                            helper,
                            "the landings",
                            level.getServer(),
                            ListenerLandings.TYPE,
                            Map.of("a place is asked for", () -> Listeners.mayStand(level, at[0])));
                    mock.leave();
                    helper.succeed();
                });
    }

    /** Milliseconds that the middle one of the last hundred ticks worked. */
    private static double tickMillis(ServerLevel level) {
        long[] nanos = level.getServer().getTickTimesNanos().clone();
        Arrays.sort(nanos);
        return nanos[nanos.length / 2] / 1e6;
    }

    /**
     * The tick with a crew in the Geode Fields: with nothing there, with the Listeners that stand round it, and with as
     * many Drifters in their places. A measurement, whose line starts with {@code [listener]}; it runs with {@value
     * #DIGS_ENV} set.
     */
    @GameTest(environment = IsolatedBatches.LISTENER_COST, maxTicks = MAX_TICKS)
    public void aCrewAmongThemCostsTheTickNoMoreThanAmongDrifters(GameTestHelper helper) {
        if (System.getenv(DIGS_ENV) == null) {
            helper.succeed();
            return;
        }
        ServerLevel level = TestLayers.level(helper, LAYER);
        Zones.Span rows = Zones.span(TestLayers.band(level, LAYER), 0);
        MockPlayer mock = MockPlayers.join(helper, "listener-cost");
        mock.player().setGameMode(GameType.CREATIVE);
        TestCleanups.onFinish(helper, () -> spawnMobs(helper, false));
        boolean[] ready = {false};
        double[] millis = new double[3];
        List<Entity> made = new ArrayList<>();
        FarChunks.awaitAllEntityTicking(helper, level, ground(0), () -> {
            mock.teleportTo(level, middle(0, (rows.low() + rows.high()) / 2), 0f, 0f);
            ready[0] = true;
        });
        helper.startSequence()
                .thenWaitUntil(() -> expect(helper, ready[0], "the ground is not ready"))
                .thenIdle(FILLED)
                .thenExecute(() -> {
                    millis[0] = tickMillis(level);
                    spawnMobs(helper, true);
                })
                .thenIdle(FILLED)
                // Those that stand stay. The game's own spawner works while the rule is on, and is none of this.
                .thenExecute(() -> spawnMobs(helper, false))
                .thenIdle(200)
                .thenExecute(() -> {
                    millis[1] = tickMillis(level);
                    for (Listener listener : level.getEntities(CreatureRegistry.LISTENER, one -> true)) {
                        Drifter drifter = TestEntities.create(CreatureRegistry.DRIFTER, level);
                        drifter.setPos(listener.position().add(0, 1, 0));
                        listener.discard();
                        level.addFreshEntity(drifter);
                        made.add(drifter);
                    }
                })
                .thenIdle(200)
                .thenExecute(() -> {
                    millis[2] = tickMillis(level);
                    LOGGER.info(
                            "[listener] a tick: {} ms alone, {} ms among {} Listeners, {} ms among as many Drifters ({}"
                                    + " left)",
                            String.format("%.2f", millis[0]),
                            String.format("%.2f", millis[1]),
                            made.size(),
                            String.format("%.2f", millis[2]),
                            made.stream().filter(Entity::isAlive).count());
                    made.forEach(Entity::discard);
                    mock.leave();
                    helper.succeed();
                });
    }

    /** One crew's digs: shaft after shaft down through the Geode Fields. */
    private static final class Dig {
        final GameTestHelper helper;
        final ServerLevel level;
        final int index;
        final PodEntity pod;
        final MockPlayer pilot;
        final int top;
        final int bottom;
        int shaft;
        int ticks;
        int stuck;
        int stepping;
        BoreBot.Side side = BoreBot.Side.EAST;
        double from;
        int woken;
        int waiting;
        int crystal;
        int drilled;
        int steps;
        final Set<Integer> awake = new HashSet<>();

        Dig(GameTestHelper helper, ServerLevel level, int index) {
            this.helper = helper;
            this.level = level;
            this.index = index;
            Zones.Span rows = Zones.span(
                    TestLayers.band(level, LAYER),
                    Integer.parseInt(System.getenv().getOrDefault(ZONE_ENV, "0")));
            top = rows.high() - 4;
            bottom = rows.low() + 4;
            pod = TestEntities.create(PodRegistry.HAULER, level);
            pilot = MockPlayers.join(helper, "listener-dig-" + index);
        }

        void begin() {
            pilot.player().setGameMode(GameType.CREATIVE);
            pilot.teleportTo(level, middle(index, top), 0f, 0f);
            CharterId charter = TestCharters.found(helper, level.getServer(), pilot.player());
            pod.setPos(middle(index, top));
            pod.setFuel(100f);
            level.addFreshEntity(pod);
            PodComponents.register(pod, charter);
            for (ComponentTrack track : List.of(ComponentTrack.DRILL, ComponentTrack.HULL, ComponentTrack.ENGINE)) {
                PodComponents.install(pod, ComponentItems.mint(level.getServer(), track, 5, charter));
            }
            if ("1".equals(System.getenv(DAMPED_ENV))) {
                PodComponents.install(
                        pod, ComponentItems.mint(level.getServer(), ComponentTrack.DAMPED_HEAD, 1, charter));
            }
            pilot.player().setGameMode(GameType.SURVIVAL);
            expect(helper, pilot.player().startRiding(pod), "the pilot could not board");
            next();
        }

        /** The next shaft: 40 blocks on, in a square round the ground's middle. */
        void next() {
            int[][] spots = {{0, 0}, {40, 0}, {40, 40}, {0, 40}, {-40, 40}, {-40, 0}, {-40, -40}, {0, -40}, {40, -40}};
            int[] spot = spots[shaft % spots.length];
            int round = 7 * (shaft / spots.length);
            shaft++;
            BlockPos at = BlockPos.containing(middle(index, top)).offset(spot[0] + round, 0, spot[1] + round);
            for (BlockPos cell : BlockPos.betweenClosed(at.offset(-2, 0, -2), at.offset(2, 4, 2))) {
                level.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            pod.setPos(Vec3.atBottomCenterOf(at));
            stepping = 0;
        }

        void tick() {
            ticks++;
            pod.setFuel(100f);
            if (pod.hull() < pod.maxHull() * 0.6f) {
                pod.setHull(pod.maxHull());
            }
            for (Listener listener : level.getEntities(
                    CreatureRegistry.LISTENER,
                    one -> one.distanceTo(pod) < 100 && one.phase().awake())) {
                if (awake.add(listener.getId())) {
                    woken++;
                    LOGGER.info(
                            "[listener] dig {} at {} s: one wakes {} blocks off, {} rows down",
                            index,
                            ticks / 20,
                            Math.round(listener.distanceTo(pod)),
                            top - pod.getBlockY());
                }
            }
            awake.removeIf(id -> !(level.getEntity(id) instanceof Listener one)
                    || !one.phase().awake());
            if (!awake.isEmpty()) {
                waiting++;
                pilot.setInput(Input.EMPTY);
                return;
            }
            if (pod.getY() <= bottom) {
                next();
                return;
            }
            if (stepping > 0) {
                stepping--;
                pilot.setInput(FORWARD);
                double along = Math.abs(side.along(pod) - from);
                if (along >= BoreBot.SIDE_STEP + 1 || stepping == 0) {
                    // It keeps to one side until that is shut too: four steps to four sides lead back.
                    if (along < 1) {
                        side = side.turnedRight();
                    }
                    stepping = 0;
                    pilot.setInput(SPRINT);
                }
                return;
            }
            if (pod.drilling()) {
                drilled++;
            }
            if (pod.drilling()
                    && BlockPos.betweenClosedStream(pod.getBoundingBox().move(0, -1, 0))
                            .anyMatch(cell -> level.getBlockState(cell).is(PodDrill.RINGING))) {
                crystal++;
            }
            boolean falls = !pod.onGround();
            pilot.setInput(falls ? (pod.getDeltaMovement().y < -0.35 ? BoreBot.ROTOR : Input.EMPTY) : SPRINT);
            // Company rock is plain rock to it, as it is to the balance model's pilot: no bite and no charge.
            for (BlockPos cell : BlockPos.betweenClosed(
                    BlockPos.containing(pod.getX() - 3, pod.getY() - 2, pod.getZ() - 3),
                    BlockPos.containing(pod.getX() + 3, pod.getY() - 1, pod.getZ() + 3))) {
                if (level.getBlockState(cell).is(HazardBlocks.UNDIGGABLE)) {
                    level.setBlock(cell, LayerBlocks.SILTSTONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
            stuck = falls || pod.drilling() ? 0 : stuck + 1;
            if (stuck > BoreBot.STUCK_TICKS) {
                stuck = 0;
                steps++;
                side.face(pod);
                from = side.along(pod);
                stepping = 200;
            }
        }
    }

    /**
     * How often a crew that digs steadily in the Geode Fields wakes one: never on the first crystal, and by {@value
     * #DIGS_ENV} minutes of digging on each of four grounds, which stops for one that wakes as a pilot does, about one
     * in five minutes.
     */
    @GameTest(environment = IsolatedBatches.LISTENER_DIGS, maxTicks = MAX_TICKS)
    public void aSteadyDiggerWakesOneNowAndThen(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, LAYER);
        String asked = System.getenv(DIGS_ENV);
        int minutes = asked == null ? 1 : Integer.parseInt(asked);
        int grounds = asked == null ? 1 : GROUNDS;
        TestCleanups.onFinish(helper, () -> spawnMobs(helper, false));
        List<Dig> digs = new ArrayList<>();
        List<BlockPos> chunks = new ArrayList<>();
        for (int index = 0; index < grounds; index++) {
            digs.add(new Dig(helper, level, index));
            chunks.addAll(ground(index));
        }
        boolean[] ready = {false};
        FarChunks.awaitAllEntityTicking(helper, level, chunks, () -> {
            spawnMobs(helper, true);
            digs.forEach(Dig::begin);
            ready[0] = true;
        });
        TestTicks.each(helper, () -> {
            if (!ready[0]) {
                return;
            }
            digs.forEach(Dig::tick);
            if (digs.getFirst().ticks < minutes * 1200) {
                return;
            }
            ready[0] = false;
            int woken = digs.stream().mapToInt(dig -> dig.woken).sum();
            int shafts = digs.stream().mapToInt(dig -> dig.shaft).sum();
            int waiting = digs.stream().mapToInt(dig -> dig.waiting).sum();
            LOGGER.info(
                    "[listener] {} minutes of digging, {} shafts: {} woke, {} s of quiet, one in {} minutes",
                    minutes * grounds,
                    shafts,
                    woken,
                    waiting / 20,
                    woken == 0 ? "never" : String.format("%.1f", (double) minutes * grounds / woken));
            digs.forEach(dig -> {
                LOGGER.info(
                        "[listener] dig {}: {} shafts and {} rows, {} steps aside, {} s drilled, {} in crystal, {} woke",
                        dig.index,
                        dig.shaft - 1,
                        dig.top - dig.pod.getBlockY(),
                        dig.steps,
                        dig.drilled / 20,
                        dig.crystal / 20,
                        dig.woken);
                dig.pod.discard();
                dig.pilot.leave();
            });
            helper.succeed();
        });
    }
}
