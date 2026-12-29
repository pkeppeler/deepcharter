package io.github.pkeppeler.deepcharter.test.support;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListener;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerData;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerTuning;
import io.github.pkeppeler.deepcharter.creature.greatlistener.LairData;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.ThrownKitTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * A hall in the Singing Halls with a Great Listener's lair in it (#929), and who fights there. Tests take turns in one:
 * a hall for each would have the batch wait minutes for its rock.
 */
public final class GreatListenerHall {
    private static final int LAYER = 5;
    private static final int X = 26456;
    private static final int Z = 31272;
    /** Two lairs, and the noise of each, are out of each other's reach. */
    private static final int STEP = 160;

    private static final int HALF = 26;
    private static final int HEIGHT = 14;
    private static final int CHUNK = 16;
    private static final int FLOOR = TestLayers.worldY(LAYER, 120);
    /** Ticks a hall rests between two tests, in which the last ring of the one is over. */
    private static final int QUIET = 100;
    /** The tests that wait for each hall, the one in it first. */
    private static final Map<Integer, List<GameTestInfo>> QUEUES = new HashMap<>();
    /** The most ticks that a test waits for those before it in its hall. */
    public static final int TURNS = 12_000;

    public static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + TURNS + 1200;

    public final GameTestHelper helper;
    public final ServerLevel level;
    public final LairData.Lair lair;
    public final BlockPos middle;
    public final List<MockPlayer> people = new ArrayList<>();
    public final List<PodEntity> pods = new ArrayList<>();
    public final List<Vec3> decoys = new ArrayList<>();
    /** Ticks since the hall was built. */
    public int ticks;

    private GreatListenerHall(GameTestHelper helper, int index) {
        this.helper = helper;
        this.level = TestLayers.level(helper, LAYER);
        this.middle = new BlockPos(X + index * STEP, FLOOR, Z);
        this.lair = new LairData.Lair(
                GlobalPos.of(level.dimension(), middle),
                List.of(
                        middle.offset(-9, 0, -9),
                        middle.offset(9, 0, -9),
                        middle.offset(-9, 0, 9),
                        middle.offset(9, 0, 9)),
                middle.north(2));
    }

    public void build() {
        RoomCarver.carve(
                level,
                middle.offset(-HALF - 1, -2, -HALF - 1),
                middle.offset(HALF + 1, -1, HALF + 1),
                LayerBlocks.CHALCEDONY.defaultBlockState());
        RoomCarver.carve(
                level,
                middle.offset(-HALF, 0, -HALF),
                middle.offset(HALF, HEIGHT, HALF),
                Blocks.AIR.defaultBlockState());
    }

    public Vec3 at(double dx, double dz) {
        return Vec3.atBottomCenterOf(middle).add(dx, 0, dz);
    }

    /** Where the node is of a leg whose foot stands there. */
    public Vec3 node(double dx, double dz) {
        return at(dx, dz).add(0, GreatListenerTuning.DEFAULT.legs().nodeUp(), 0);
    }

    public MockPlayer person(String name, double dx, double dz) {
        MockPlayer person = MockPlayers.join(helper, name);
        // arrived-ok: a server GameTest's mock, sent into chunks the hall holds entity-ticking
        person.teleportTo(level, at(dx, dz), 0f, 0f);
        person.player().setGameMode(GameType.SURVIVAL);
        people.add(person);
        return person;
    }

    public CharterId found(MockPlayer person) {
        return TestCharters.found(helper, level.getServer(), person.player());
    }

    // seats-pod: adds the pod and seats its rider
    public PodEntity pod(double dx, double dz, MockPlayer rider) {
        PodEntity pod = parked(dx, dz);
        expect(helper, rider.player().startRiding(pod), "the pilot boards");
        return pod;
    }

    public PodEntity parked(double dx, double dz) {
        return parked(PodRegistry.POD, dx, dz);
    }

    public PodEntity parked(EntityType<PodEntity> type, double dx, double dz) {
        PodEntity pod = TestEntities.create(type, level);
        pod.setPos(at(dx, dz));
        pod.setFuel(100f);
        pod.setOnGround(true);
        level.addFreshEntity(pod);
        pods.add(pod);
        return pod;
    }

    /** A decoy as the operator throws it, for as long as one sounds. */
    public Vec3 decoy(double dx, double dz) {
        Vec3 place = at(dx, dz);
        ThrownKitTuning.Decoy tuning = ThrownKitTuning.DEFAULT.decoy();
        DrawSources.addDecoy(level, place, tuning.pullBlocks(), level.getGameTime() + tuning.noiseTicks());
        decoys.add(place);
        return place;
    }

    /** The first of the hall's decoys that still sounds. */
    public Optional<Vec3> soundingDecoy() {
        return decoys.stream()
                .filter(place -> DrawSources.isSounding(level, place))
                .findFirst();
    }

    public List<Vec3> open() {
        return GreatListener.openNodes(level, lair);
    }

    public List<Vec3> struckNext() {
        return GreatListener.struckNext(level, lair);
    }

    /** Puts {@code person} two blocks from {@code node}, with their eyes on it. */
    public void before(MockPlayer person, Vec3 node) {
        Vec3 in = Vec3.atBottomCenterOf(middle).subtract(node.x, 0, node.z);
        Vec3 to = new Vec3(node.x, middle.getY(), node.z)
                .add(new Vec3(in.x, 0, in.z).normalize().scale(2.5));
        look(person, to, node);
    }

    public void look(MockPlayer person, Vec3 feet, Vec3 to) {
        Aim aim = Aim.from(feet.add(0, person.player().getEyeHeight(), 0), to);
        // arrived-ok: as above
        person.teleportTo(level, feet, aim.yaw(), aim.pitch());
    }

    /** Uses a stick of dynamite as it stands and looks: whether it is set. */
    public boolean plants(MockPlayer person) {
        return ChargeUse.use(person.player(), Consumable.DYNAMITE).consumesAction();
    }

    public float driven(CharterId charter) {
        return GreatListenerData.of(level.getServer(), charter).driven();
    }

    public void clear() {
        GreatListener.forget(level, lair);
        decoys.forEach(place -> DrawSources.removeDecoy(level, place));
        pods.forEach(pod -> {
            pod.ejectPassengers();
            pod.discard();
        });
        people.forEach(MockPlayer::leave);
    }

    /** It is asleep, and its lair is not saved as awake. */
    public void clearFight() {
        GreatListener.forget(level, lair);
        GreatListenerData.sleeps(level.getServer(), lair.middle());
    }

    public void succeed() {
        clear();
        helper.succeed();
    }

    /**
     * Builds the hall once its chunks tick and it is this test's turn, runs {@code begin} in it, then {@code each} on
     * every tick after. Tests of one {@code index} take turns in it.
     */
    public static void start(
            GameTestHelper helper, int index, Consumer<GreatListenerHall> begin, Consumer<GreatListenerHall> each) {
        GreatListenerHall hall = new GreatListenerHall(helper, index);
        List<BlockPos> chunks = new ArrayList<>();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                chunks.add(hall.middle.offset(dx * CHUNK, 0, dz * CHUNK));
            }
        }
        GameTestInfo self = MockPlayers.testInfo(helper);
        List<GameTestInfo> queue = QUEUES.computeIfAbsent(index, key -> new ArrayList<>());
        queue.removeIf(GameTestInfo::isDone);
        queue.add(self);
        long[] freeAt = {queue.size() > 1 ? Long.MAX_VALUE : 0};
        boolean[] is = new boolean[2];
        TestCleanups.onFinish(helper, () -> {
            // One that ends before its turn has nothing there: the hall is another's.
            if (is[1]) {
                hall.clear();
            }
        });
        FarChunks.awaitAllEntityTicking(helper, hall.level, chunks, () -> is[0] = true);
        TestTicks.each(helper, () -> {
            if (is[1]) {
                hall.ticks++;
                each.accept(hall);
                return;
            }
            long now = hall.level.getGameTime();
            queue.removeIf(GameTestInfo::isDone);
            if (freeAt[0] == Long.MAX_VALUE && queue.getFirst() == self) {
                freeAt[0] = now + QUIET;
            }
            if (is[0] && now >= freeAt[0]) {
                hall.build();
                // The one before may have stopped with it awake there.
                hall.clearFight();
                begin.accept(hall);
                is[1] = true;
            }
        });
    }

    /** How often {@code person} has heard a folded leg come up again. */
    public static long rises(MockPlayer person) {
        return heard(person, DeepSound.CREATURE_GREAT_LISTENER_RISE);
    }

    /** How often {@code person} has heard {@code sound}. */
    public static long heard(MockPlayer person, DeepSound sound) {
        return person.soundsInTheWorld().stream()
                .filter(sound.event().location()::equals)
                .count();
    }
}
