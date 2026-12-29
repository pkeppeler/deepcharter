package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.undertow.Undertow;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * A flooded hall in the Basin for the Undertow's tests (#922): wider than the circle it swims, over a floor of
 * siltstone. The tests take turns in a few halls, since a hall for each would have the batch wait minutes for its rock;
 * each finds the water still and its lair asleep.
 */
public final class UndertowPool {
    public static final int HALF = 27;
    public static final int X = 18_040;
    public static final int Z = 18_040;
    /** Blocks between two halls: more than the lairs' reach from one to the next. */
    public static final int APART = 192;

    public static final int HALLS = 7;
    /** The halls of the hunt's tests, after the others: a hall has one owner in {@link TestSiteTable}. */
    private static final int HUNT_HALLS = 3;
    /** The most tests that share a hall, for a test's {@code maxTicks}. */
    public static final int MOST_TURNS = 7;

    /** Rows of crust that {@link #crust} lays: a breach's. */
    private static final int CRUST_ROWS = LayerTuning.DEFAULT.crustThickness();

    /** Rows of rock under the floor: more than a drill bores in a test. */
    public static final int BED = 6;
    /** How far over the Basin's lowest row the floor lies. */
    private static final int ROWS_UP = 10;

    /** The water's highest row, from its lowest. */
    public static final int HEIGHT = 12;

    private static final int CHUNK = 16;

    private static final Map<Integer, List<GameTestInfo>> QUEUES = new HashMap<>();
    private static final Map<Integer, UndertowPool> LAST = new HashMap<>();

    private final GameTestHelper helper;
    private final ServerLevel level;
    private final BlockPos floor;
    private final List<MockPlayer> people = new ArrayList<>();
    private final List<PodEntity> pods = new ArrayList<>();
    private final List<Vec3> decoys = new ArrayList<>();
    private int ticks;

    private UndertowPool(GameTestHelper helper, ServerLevel level, BlockPos floor) {
        this.helper = helper;
        this.level = level;
        this.floor = floor;
        BlockPos low = floor.offset(-HALF, 0, -HALF);
        BlockPos high = floor.offset(HALF, HEIGHT, HALF);
        RoomCarver.carve(
                level,
                low.offset(-1, -BED, -1),
                new BlockPos(high.getX() + 1, floor.getY() - 1, high.getZ() + 1),
                LayerBlocks.SILTSTONE.defaultBlockState());
        RoomCarver.carve(level, low, high, Blocks.WATER.defaultBlockState());
    }

    /** Builds hall {@code index} once its chunks tick, runs {@code begin} in it, then {@code each} every tick after. */
    public static void start(
            GameTestHelper helper, int index, Consumer<UndertowPool> begin, Consumer<UndertowPool> each) {
        startIn(helper, index % HALLS, begin, each);
    }

    /** As {@link #start}, in one of the hunt's halls. */
    public static void startHunt(
            GameTestHelper helper, int index, Consumer<UndertowPool> begin, Consumer<UndertowPool> each) {
        startIn(helper, HALLS + index % HUNT_HALLS, begin, each);
    }

    private static void startIn(
            GameTestHelper helper, int hall, Consumer<UndertowPool> begin, Consumer<UndertowPool> each) {
        ServerLevel level = TestLayers.level(helper, Undertow.LAYER);
        int y = Zones.span(TestLayers.band(level, Undertow.LAYER), Undertow.ZONE)
                        .low()
                + ROWS_UP;
        BlockPos floor = new BlockPos(X, y, Z + hall * APART);
        List<BlockPos> chunks = new ArrayList<>();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                chunks.add(floor.offset(dx * CHUNK, 0, dz * CHUNK));
            }
        }
        GameTestInfo self = MockPlayers.testInfo(helper);
        List<GameTestInfo> queue = QUEUES.computeIfAbsent(hall, key -> new ArrayList<>());
        queue.removeIf(GameTestInfo::isDone);
        queue.add(self);
        if (queue.size() > MOST_TURNS) {
            throw new IllegalStateException("hall " + hall + " has " + queue.size() + " tests, at most " + MOST_TURNS
                    + " fit in a test's maxTicks: give this one an index of a hall with fewer, or raise the number of"
                    + " halls and their claims in TestSiteTable");
        }
        UndertowPool[] made = {null};
        boolean[] loaded = {false};
        Runnable build = TestSites.attributed(() -> {
            UndertowPool before = LAST.remove(hall);
            if (before != null) {
                before.clear();
            }
            UndertowPool pool = new UndertowPool(helper, level, floor);
            LAST.put(hall, pool);
            begin.accept(pool);
            made[0] = pool;
        });
        FarChunks.awaitAllEntityTicking(helper, level, chunks, () -> loaded[0] = true);
        TestTicks.each(helper, () -> {
            if (made[0] != null) {
                made[0].ticks++;
                made[0].breathe();
                each.accept(made[0]);
                return;
            }
            queue.removeIf(GameTestInfo::isDone);
            if (loaded[0] && queue.getFirst() == self) {
                build.run();
            }
        });
    }

    public ServerLevel level() {
        return level;
    }

    /** Ticks since the hall was built. */
    public int ticks() {
        return ticks;
    }

    /** The middle block of the water's lowest row. */
    public BlockPos floor() {
        return floor;
    }

    /** The point {@code dx} blocks east and {@code dz} south of the hall's middle, on the floor. */
    public Vec3 at(double dx, double dz) {
        return new Vec3(floor.getX() + dx, floor.getY(), floor.getZ() + dz);
    }

    /** A dry hole in the middle of the floor, as an opened crust leaves it, {@code half} blocks to its sides. */
    public void dryHole(int half, int deep) {
        for (BlockPos cell : BlockPos.betweenClosed(floor.offset(-half, -deep, -half), floor.offset(half, -1, half))) {
            // With its shape known, the water over it is not told and does not come in.
            level.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }

    /** A hollow a block deep in the middle of the floor, {@code half} blocks from its middle to its lip. */
    public void hollow(int half) {
        water(-half, -1, -half, half, -1, half);
    }

    /** A flooded bore in the middle of the floor, as wide as a Mole's drill leaves it. */
    public void bore(int deep) {
        water(-1, -deep, -1, 1, -1, 1);
    }

    /** Water in the cells between two corners, given from the middle of the water's lowest row. */
    public void water(int x1, int y1, int z1, int x2, int y2, int z2) {
        fill(x1, y1, z1, x2, y2, z2, Blocks.WATER.defaultBlockState());
    }

    /** Rock in the cells between two corners, given as for {@link #water}. */
    public void rock(int x1, int y1, int z1, int x2, int y2, int z2) {
        fill(x1, y1, z1, x2, y2, z2, LayerBlocks.SILTSTONE.defaultBlockState());
    }

    private void fill(int x1, int y1, int z1, int x2, int y2, int z2, BlockState block) {
        for (BlockPos cell : BlockPos.betweenClosed(floor.offset(x1, y1, z1), floor.offset(x2, y2, z2))) {
            level.setBlock(cell, block, 2);
        }
    }

    /** Lays the breach's crust under the hall's middle, for a pod's bore. */
    public void crust() {
        for (BlockPos cell : BlockPos.betweenClosed(floor.offset(-3, -CRUST_ROWS, -3), floor.offset(3, -1, 3))) {
            level.setBlock(cell, LayerBlocks.BREACH_CRUST.defaultBlockState(), 2);
        }
    }

    /** A block of rock from the floor to the roof, over the columns given from the hall's middle. */
    public void pillar(int x1, int z1, int x2, int z2) {
        rock(x1, 0, z1, x2, HEIGHT, z2);
    }

    /** A pod of {@code type} on the floor at {@code dx}, {@code dz}, full of fuel, with {@code riders} aboard. */
    // seats-pod: adds the pod and seats its riders
    public PodEntity pod(EntityType<PodEntity> type, double dx, double dz, MockPlayer... riders) {
        PodEntity pod = TestEntities.create(type, level);
        pod.setPos(at(dx, dz));
        pod.setFuel(100f);
        pod.setOnGround(true);
        level.addFreshEntity(pod);
        pods.add(pod);
        for (MockPlayer rider : riders) {
            Failures.expect(
                    helper,
                    rider.player().startRiding(pod),
                    "%s boards",
                    rider.player().getScoreboardName());
        }
        return pod;
    }

    /** A survival player on the floor at {@code dx}, {@code dz}. */
    public MockPlayer person(String name, double dx, double dz) {
        MockPlayer person = MockPlayers.join(helper, name);
        // arrived-ok: a server GameTest's mock, sent into chunks the hall holds entity-ticking
        person.teleportTo(level, at(dx, dz), 0f, 0f);
        person.player().setGameMode(GameType.SURVIVAL);
        people.add(person);
        return person;
    }

    /** A person with a charter of their own, and that charter. */
    public CharterId found(MockPlayer person) {
        return TestCharters.found(helper, level.getServer(), person.player());
    }

    /** Fits {@code pod}, of {@code charter}, with the hull that holds the Basin's water off its crew, whole. */
    public void sealed(PodEntity pod, CharterId charter) {
        own(pod, charter);
        PodComponents.install(pod, ComponentItems.mint(level.getServer(), ComponentTrack.HULL, 3, charter));
        pod.setHull(pod.maxHull());
    }

    /** Registers {@code pod} to {@code charter}. */
    public void own(PodEntity pod, CharterId charter) {
        PodComponents.register(pod, charter);
    }

    /** Wakes the Undertow in the hall's middle. */
    public void wake() {
        Undertow.wake(level, floor);
    }

    /** Its middle line, head first; empty while it sleeps. */
    public List<Vec3> body() {
        return Undertow.body(level, Vec3.atCenterOf(floor));
    }

    /** Where it draws from, while it lies still. */
    public Optional<Vec3> mouth() {
        return Undertow.mouth(level, Vec3.atCenterOf(floor));
    }

    /**
     * A decoy that sounds at {@code dx}, {@code dz} for {@code lasting} ticks, or until its test ends, heard all over
     * the hall.
     */
    public Vec3 decoy(double dx, double dz, int lasting) {
        Vec3 place = at(dx, dz);
        DrawSources.addDecoy(level, place, 2 * HALF, level.getGameTime() + lasting);
        decoys.add(place);
        return place;
    }

    /**
     * Fills everyone's lungs: a stock cab leaks here, and its crew drown after about a minute. The Undertow then goes
     * to sleep, and a test whose first draw missed the pod would wait for nothing.
     */
    private void breathe() {
        people.forEach(person -> person.player().setAirSupply(person.player().getMaxAirSupply()));
    }

    /** Takes everyone and every pod out and ends the test. */
    public void succeed() {
        clear();
        helper.succeed();
    }

    private void clear() {
        Undertow.sleep(level, Vec3.atCenterOf(floor));
        // One left sounding would draw the Undertow of the hall's next test off its pods (#2661).
        decoys.forEach(place -> DrawSources.removeDecoy(level, place));
        pods.forEach(pod -> {
            pod.ejectPassengers();
            pod.discard();
        });
        people.forEach(MockPlayer::leave);
    }
}
