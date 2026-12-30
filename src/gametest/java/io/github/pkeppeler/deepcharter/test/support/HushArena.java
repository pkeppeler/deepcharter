package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.hush.Hush;
import io.github.pkeppeler.deepcharter.creature.hush.HushShape;
import io.github.pkeppeler.deepcharter.creature.hush.HushTuning;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodGrowth;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * A hall of the Quiet for the tests of the Hush (#920): 31 blocks across and as high as the skin hangs over a cavern's
 * floor, with a grown-in Badger's wreck in its middle, further from any other than the Hush hears.
 */
public final class HushArena {
    public static final int HALF = 15;
    public static final int X = 17_032;
    public static final int Z = 17_032;
    /** Blocks between two halls. */
    public static final int APART = 128;

    /** The halls there are. */
    private static final int HALLS = 8;
    /** One more hall past the shared ones, which are full: the launcher tests (#2469) and the crush shove (#2693). */
    public static final int EXTRA_HALL = 1000;
    /** Ticks a hall rests between two tests, in which the last noise of the one is over ({@code Noise.blastTicks}). */
    private static final int QUIET_TICKS = HushTuning.DEFAULT.noise().blastTicks() + 20;

    /** The most tests that share a hall, for a test's {@code maxTicks}. */
    public static final int MOST_TURNS = 4;

    /** The tests that wait for each hall, the one in it first. */
    private static final Map<Integer, List<GameTestInfo>> QUEUES = new HashMap<>();

    /** What the last test in each hall left, if it failed. */
    private static final Map<Integer, HushArena> LAST = new HashMap<>();

    /** How far over the Quiet's lowest row the floor lies: about the shrine's. */
    private static final int ROWS_UP = 19;
    /** Rows of air over the resting skin's mean height: more than any tendon rises. */
    private static final int OVER_SKIN = 15;

    private final GameTestHelper helper;
    private final ServerLevel level;
    private final BlockPos floor;
    private final List<MockPlayer> people = new ArrayList<>();
    private final List<PodEntity> pods = new ArrayList<>();
    private final PodEntity badger;
    private int ticks;

    private HushArena(GameTestHelper helper, ServerLevel level, BlockPos floor) {
        this.helper = helper;
        this.level = level;
        this.floor = floor;
        int top = (int) HushShape.restHeight(TestLayers.band(level, HushShape.LAYER)) + OVER_SKIN;
        RoomCarver.carve(
                level,
                floor.offset(-HALF, 0, -HALF),
                new BlockPos(floor.getX() + HALF, top, floor.getZ() + HALF),
                Blocks.AIR.defaultBlockState());
        RoomCarver.carve(
                level, floor.offset(-HALF, -1, -HALF), floor.offset(HALF, -1, HALF), Blocks.STONE.defaultBlockState());
        badger = pod(PodRegistry.BADGER, 0, 0);
        badger.setHull(0f);
        PodGrowth.set(badger, new PodGrowth.State(HushTuning.DEFAULT.growth().cuts(), false));
    }

    /**
     * Builds a hall once its chunks tick, runs {@code begin} in it, then {@code each} on every tick after. Tests whose
     * {@code index} is the same modulo {@link #HALLS} take turns in one hall: a hall for each would have the batch wait
     * minutes for its rock.
     */
    public static void start(GameTestHelper helper, int index, Consumer<HushArena> begin, Consumer<HushArena> each) {
        ServerLevel level = TestLayers.level(helper, HushShape.LAYER);
        int y = Zones.span(TestLayers.band(level, HushShape.LAYER), HushShape.ZONE)
                        .low()
                + ROWS_UP;
        int hall = index == EXTRA_HALL ? HALLS : index % HALLS;
        BlockPos floor = new BlockPos(X, y, Z + hall * APART);
        List<BlockPos> chunks = new ArrayList<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                chunks.add(floor.offset(dx * HALF, 0, dz * HALF));
            }
        }
        GameTestInfo self = MockPlayers.testInfo(helper);
        List<GameTestInfo> queue = QUEUES.computeIfAbsent(hall, key -> new ArrayList<>());
        queue.removeIf(GameTestInfo::isDone);
        queue.add(self);
        if (queue.size() > MOST_TURNS) {
            throw new IllegalStateException("hall " + hall + " has " + queue.size() + " tests, at most " + MOST_TURNS
                    + " fit in a test's maxTicks: give this one an index of a hall with fewer (index modulo " + HALLS
                    + "), or raise HALLS and the claim in TestSiteTable");
        }
        HushArena[] made = {null};
        boolean[] loaded = {false};
        long[] freeAt = {queue.size() > 1 ? Long.MAX_VALUE : 0};
        Runnable build = TestSites.attributed(() -> {
            HushArena before = LAST.remove(hall);
            if (before != null) {
                before.clear();
            }
            DrawSources.sounding(level).stream()
                    .filter(decoy -> decoy.distanceTo(Vec3.atCenterOf(floor)) < APART / 2.0)
                    .forEach(decoy -> DrawSources.removeDecoy(level, decoy));
            HushArena arena = new HushArena(helper, level, floor);
            LAST.put(hall, arena);
            begin.accept(arena);
            made[0] = arena;
        });
        FarChunks.awaitAllEntityTicking(helper, level, chunks, () -> loaded[0] = true);
        TestTicks.each(helper, () -> {
            if (made[0] != null) {
                made[0].ticks++;
                each.accept(made[0]);
                return;
            }
            long now = level.getGameTime();
            queue.removeIf(GameTestInfo::isDone);
            if (freeAt[0] == Long.MAX_VALUE && queue.getFirst() == self) {
                freeAt[0] = now + QUIET_TICKS;
            }
            if (loaded[0] && now >= freeAt[0]) {
                build.run();
            }
        });
    }

    public ServerLevel level() {
        return level;
    }

    public PodEntity badger() {
        return badger;
    }

    /** Ticks since the hall was built. */
    public int ticks() {
        return ticks;
    }

    /** The point {@code dx} blocks east and {@code dz} south of the Badger's middle, on the floor. */
    public Vec3 at(double dx, double dz) {
        return new Vec3(floor.getX() + dx, floor.getY(), floor.getZ() + dz);
    }

    /** The floor's middle block, on which things stand. */
    public BlockPos floor() {
        return floor;
    }

    public PodEntity pod(EntityType<PodEntity> type, double dx, double dz) {
        PodEntity pod = TestEntities.create(type, level);
        pod.setPos(at(dx, dz));
        pod.setFuel(100f);
        level.addFreshEntity(pod);
        pods.add(pod);
        return pod;
    }

    /** Seats {@code pilot} in {@code pod}. */
    public void board(MockPlayer pilot, PodEntity pod) {
        Failures.expect(helper, pilot.player().startRiding(pod), "the pilot boards");
    }

    /** A decoy that sounds at {@code dx}, {@code dz} for {@code lasting} ticks and pulls from anywhere in the hall. */
    public Vec3 decoy(double dx, double dz, int lasting) {
        Vec3 place = at(dx, dz);
        DrawSources.addDecoy(level, place, 40, level.getGameTime() + lasting);
        return place;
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

    /**
     * A player in the Spore Fields over the hall, in the same columns as the fight but another zone. In the rock there
     * and in creative, so that it does not hurt them.
     */
    public MockPlayer personAbove(String name, double dx, double dz) {
        MockPlayer person = person(name, dx, dz);
        person.player().setGameMode(GameType.CREATIVE);
        // arrived-ok: a server GameTest's mock, sent up inside chunks the hall holds entity-ticking
        person.teleportTo(level, above(dx, dz), 0f, 0f);
        return person;
    }

    /** The place in the Spore Fields over {@code dx}, {@code dz}. */
    public Vec3 above(double dx, double dz) {
        Vec3 under = at(dx, dz);
        return new Vec3(under.x, TestLayers.band(level, HushShape.LAYER).minY() + 90, under.z);
    }

    /** Walks {@code person} round a small ring at {@code dx}, {@code dz}: a step a tick, so it is always heard. */
    public void pace(ServerPlayer person, double dx, double dz) {
        double angle = ticks * 0.2;
        Vec3 to = at(dx + Math.cos(angle), dz + Math.sin(angle));
        person.setPos(to.x, to.y, to.z);
    }

    /** Wakes the Hush over the Badger with no growth left on it. */
    public void wake() {
        PodGrowth.set(badger, new PodGrowth.State(0, true));
    }

    public HushShape.Lobe lobe() {
        return Hush.lobe(badger).orElse(HushShape.Lobe.NONE);
    }

    /** Blocks the lobe's tip hangs over the floor. */
    public double tipOverFloor() {
        HushShape.Lobe lobe = lobe();
        return HushShape.restHeight(TestLayers.band(level, HushShape.LAYER))
                + HushShape.sag(lobe.x(), lobe.z())
                - lobe.depth()
                - floor.getY();
    }

    /** Whether the tip hangs within {@code blocks} of {@code place}, across the floor. */
    public boolean isOver(Vec3 place, double blocks) {
        return Math.hypot(lobe().x() - place.x, lobe().z() - place.z) <= blocks;
    }

    /** Takes everyone and every pod out and ends the test. */
    public void succeed() {
        clear();
        // Nothing is left to clear, and a mock is megabytes that would stay for the rest of the run (#2808).
        LAST.values().remove(this);
        helper.succeed();
    }

    public void clear() {
        pods.forEach(pod -> {
            pod.ejectPassengers();
            pod.discard();
        });
        people.forEach(MockPlayer::leave);
    }
}
