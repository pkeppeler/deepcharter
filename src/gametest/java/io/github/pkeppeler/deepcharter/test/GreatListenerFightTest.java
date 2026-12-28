package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.boss.BossData;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListener;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerData;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerTuning;
import io.github.pkeppeler.deepcharter.creature.greatlistener.LairData;
import io.github.pkeppeler.deepcharter.creature.listener.Listener;
import io.github.pkeppeler.deepcharter.creature.listener.Listeners;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodDrill;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSonarBurst;
import io.github.pkeppeler.deepcharter.pod.SonarBurstPayload;
import io.github.pkeppeler.deepcharter.pod.SonarEvents;
import io.github.pkeppeler.deepcharter.pod.SonarKind;
import io.github.pkeppeler.deepcharter.pod.SonarPing;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.LooseCharges;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.repair.ThrownKitEntity;
import io.github.pkeppeler.deepcharter.repair.ThrownKitTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.suit.SuitTicker;
import io.github.pkeppeler.deepcharter.suit.SuitTuning;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ChargeUse;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.SuitScenes;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The Great Listener's fight (#929), in halls of its own size: noise brings its legs down on the place that rang. */
public class GreatListenerFightTest {
    private static final int LAYER = 5;
    private static final GreatListenerTuning TUNING = GreatListenerTuning.DEFAULT;
    private static final int WARNED = TUNING.legs().warnTicks();
    private static final int DOWN = TUNING.legs().downTicks();
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 1200;
    private static final int CREW_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 6000;
    private static final int X = 26456;
    private static final int Z = 31272;
    /** Two lairs, and the noise of each, are out of each other's reach. */
    private static final int STEP = 160;

    private static final int HALF = 26;
    private static final int HEIGHT = 14;
    private static final int CHUNK = 16;
    private static final int FLOOR = TestLayers.worldY(LAYER, 120);
    /** Blocks a tick that a person walks. */
    private static final double WALK = 0.21;
    /** The share of their air at which one alone goes back for more: a stock suit lasts a minute here. */
    private static final float LOW_SUIT = 0.63f;

    private static final float FULL_SUIT = SuitTuning.DEFAULT.capacities().getFirst();

    /** A hall with a lair in it, and who fights there. */
    private static final class Hall {
        final GameTestHelper helper;
        final ServerLevel level;
        final LairData.Lair lair;
        final BlockPos middle;
        final List<MockPlayer> people = new ArrayList<>();
        final List<PodEntity> pods = new ArrayList<>();
        final List<Vec3> decoys = new ArrayList<>();
        /** Ticks since the hall was built. */
        int ticks;

        Hall(GameTestHelper helper, int index) {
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

        void build() {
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

        Vec3 at(double dx, double dz) {
            return Vec3.atBottomCenterOf(middle).add(dx, 0, dz);
        }

        MockPlayer person(String name, double dx, double dz) {
            MockPlayer person = MockPlayers.join(helper, name);
            // arrived-ok: a server GameTest's mock, sent into chunks the hall holds entity-ticking
            person.teleportTo(level, at(dx, dz), 0f, 0f);
            person.player().setGameMode(GameType.SURVIVAL);
            people.add(person);
            return person;
        }

        CharterId found(MockPlayer person) {
            return TestCharters.found(helper, level.getServer(), person.player());
        }

        // seats-pod: adds the pod and seats its rider
        PodEntity pod(double dx, double dz, MockPlayer rider) {
            PodEntity pod = parked(dx, dz);
            expect(helper, rider.player().startRiding(pod), "the pilot boards");
            return pod;
        }

        PodEntity parked(double dx, double dz) {
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(at(dx, dz));
            pod.setFuel(100f);
            pod.setOnGround(true);
            level.addFreshEntity(pod);
            pods.add(pod);
            return pod;
        }

        /** A decoy as the operator throws it, for as long as one sounds. */
        Vec3 decoy(double dx, double dz) {
            Vec3 place = at(dx, dz);
            ThrownKitTuning.Decoy tuning = ThrownKitTuning.DEFAULT.decoy();
            DrawSources.addDecoy(level, place, tuning.pullBlocks(), level.getGameTime() + tuning.noiseTicks());
            decoys.add(place);
            return place;
        }

        List<Vec3> open() {
            return GreatListener.openNodes(level, lair);
        }

        List<Vec3> struckNext() {
            return GreatListener.struckNext(level, lair);
        }

        /** Puts {@code person} two blocks from {@code node}, with their eyes on it. */
        void before(MockPlayer person, Vec3 node) {
            Vec3 in = Vec3.atBottomCenterOf(middle).subtract(node.x, 0, node.z);
            Vec3 to = new Vec3(node.x, middle.getY(), node.z)
                    .add(new Vec3(in.x, 0, in.z).normalize().scale(2.5));
            look(person, to, node);
        }

        void look(MockPlayer person, Vec3 feet, Vec3 to) {
            Aim aim = Aim.from(feet.add(0, person.player().getEyeHeight(), 0), to);
            // arrived-ok: as above
            person.teleportTo(level, feet, aim.yaw(), aim.pitch());
        }

        /** Uses a stick of dynamite as it stands and looks: whether it is set. */
        boolean plants(MockPlayer person) {
            return ChargeUse.use(person.player(), Consumable.DYNAMITE).consumesAction();
        }

        float driven(CharterId charter) {
            return GreatListenerData.of(level.getServer(), charter).driven();
        }

        void clear() {
            GreatListener.forget(level, lair);
            decoys.forEach(place -> DrawSources.removeDecoy(level, place));
            pods.forEach(pod -> {
                pod.ejectPassengers();
                pod.discard();
            });
            people.forEach(MockPlayer::leave);
        }

        /** It is asleep, and its lair is not saved as awake. */
        void clearFight() {
            GreatListener.forget(level, lair);
            level.getServer().getDataStorage().computeIfAbsent(GreatListenerData.TYPE);
            GreatListenerData.sleeps(level.getServer(), lair.middle());
        }

        void succeed() {
            clear();
            helper.succeed();
        }
    }

    private static void start(GameTestHelper helper, int index, Consumer<Hall> begin, Consumer<Hall> each) {
        Hall hall = new Hall(helper, index);
        List<BlockPos> chunks = new ArrayList<>();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                chunks.add(hall.middle.offset(dx * CHUNK, 0, dz * CHUNK));
            }
        }
        boolean[] ready = new boolean[1];
        TestCleanups.onFinish(helper, hall::clear);
        FarChunks.awaitAllEntityTicking(helper, hall.level, chunks, () -> {
            hall.build();
            begin.accept(hall);
            ready[0] = true;
        });
        TestTicks.each(helper, () -> {
            if (ready[0]) {
                hall.ticks++;
                each.accept(hall);
            }
        });
    }

    private static boolean told(MockPlayer person, String line) {
        return person.actionBarMessages().stream()
                .anyMatch(message -> message.toString().contains("great_listener_" + line));
    }

    private static boolean read(MockPlayer person, String line) {
        return person.chatMessages().stream()
                .anyMatch(message -> message.toString().contains("great_listener_" + line));
    }

    /** The key of what {@code person} was last sent on the action bar. */
    private static String last(MockPlayer person) {
        return person.actionBarMessages().getLast().getContents() instanceof TranslatableContents said
                ? said.getKey()
                : "";
    }

    /**
     * It warns, and does nothing while all is quiet: an idle pod does not ring, nor does a person who walks. A decoy
     * brings its legs down with a lit node on each. A charge set on one by hand goes off, folds that leg and counts for
     * the charter, and then a leg strikes where it rang.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aChargeSetByHandOnALitNodeIsABlow(GameTestHelper helper) {
        CharterId[] charter = {null};
        List<Vec3> node = new ArrayList<>();
        int[] blown = {0};
        start(
                helper,
                0,
                hall -> {
                    MockPlayer walker = hall.person("ListenerPlants", 0, 0);
                    charter[0] = hall.found(walker);
                    hall.pod(15, 0, hall.person("ListenerIdles", 15, 3));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer walker = hall.people.getFirst();
                    int since = hall.ticks - WARNED;
                    if (since == 100) {
                        expect(
                                helper,
                                hall.open().isEmpty(),
                                "nothing rings, and no leg is down: ground %s, moves %s",
                                hall.pods.getFirst().onGround(),
                                hall.pods.getFirst().getDeltaMovement());
                        hall.look(walker, hall.at(-7, -7), hall.at(-9, -9).add(0, 2.5, 0));
                        expect(helper, !hall.plants(walker), "there is no node to set it on");
                        hall.decoy(15, 15);
                    }
                    if (since == 100 + DOWN + 5) {
                        expect(
                                helper,
                                hall.open().size() >= 3,
                                "a lit node on each leg that does not strike: %s",
                                hall.open());
                        node.add(hall.open().getFirst());
                        hall.before(walker, node.getFirst());
                        expect(helper, hall.plants(walker), "it is set: %s", walker.actionBarMessages());
                        expect(helper, held(walker) == 0, "and used up");
                        expect(helper, !hall.plants(walker), "a node takes one");
                        expect(helper, held(walker) == 1, "the second stays in the hand");
                        hall.look(walker, hall.at(0, 0), hall.at(1, 0));
                    }
                    if (!node.isEmpty() && blown[0] == 0 && hall.driven(charter[0]) > 0) {
                        blown[0] = hall.ticks;
                        // The pod and the two people there: one is aboard.
                        expect(helper, hall.driven(charter[0]) == 0.25f, "a quarter: %s", hall.driven(charter[0]));
                        expect(helper, !hall.open().contains(node.getFirst()), "that leg folds");
                        hall.decoys.forEach(place -> DrawSources.removeDecoy(hall.level, place));
                    }
                    if (blown[0] > 0
                            && hall.struckNext().stream()
                                    .anyMatch(
                                            at -> at.closerThan(node.getFirst().subtract(0, 2.5, 0), 1))) {
                        hall.succeed();
                    }
                });
    }

    private static int held(MockPlayer person) {
        return person.player().getInventory().countItem(RepairRegistry.item(Consumable.DYNAMITE));
    }

    /**
     * It strikes the place that rang when the leg went up. Who stands there is hurt and lives, a pod there loses a
     * tenth of its hull, and whoever is elsewhere is left alone. Neither is thrown over the edge.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void itStrikesThePlaceAndThrowsNobodyOverTheEdge(GameTestHelper helper) {
        float[] hull = {0};
        int[] struck = {0};
        start(
                helper,
                1,
                hall -> {
                    MockPlayer there = hall.person("ListenerStruck", 16, 1);
                    hall.person("ListenerSpared", 0, 0);
                    PodEntity pod = hall.pod(17, -2, hall.person("ListenerPilot", 17, 4));
                    hull[0] = pod.hull();
                    GreatListener.wake(hall.level, hall.lair);
                    expect(helper, there.player().getHealth() == 20, "whole");
                },
                hall -> {
                    ServerPlayer there = hall.people.getFirst().player();
                    PodEntity pod = hall.pods.getFirst();
                    if (hall.ticks == WARNED) {
                        // Inward of both, so that straight away from it leads over the edge.
                        hall.decoy(15, 0);
                    }
                    for (Vec3 at : List.of(there.position(), pod.position())) {
                        double off = at.subtract(hall.at(0, 0)).horizontalDistance();
                        expect(helper, off < TUNING.lair().radius(), "%s blocks from the middle: over the edge", off);
                    }
                    if (struck[0] == 0 && there.getHealth() < 20) {
                        struck[0] = hall.ticks;
                        // A mock does not move by itself: this is what its client is told.
                        expect(
                                helper,
                                there.getDeltaMovement().x < -0.1,
                                "it is thrown towards the middle: %s",
                                there.getDeltaMovement());
                    }
                    if (struck[0] > 0 && hall.ticks == struck[0] + 40) {
                        expect(helper, there.getHealth() >= 12, "it takes four hearts: %s", there.getHealth());
                        float lost = hull[0] - pod.hull();
                        float share = pod.maxHull() * TUNING.strike().hullShare();
                        expect(helper, Math.abs(lost - share) < 0.01f, "a tenth of the hull, not %s", lost);
                        expect(helper, hall.people.get(1).player().getHealth() == 20, "nobody else is hurt");
                        expect(helper, pod.getX() < hall.at(16, 0).x, "the pod is thrown inward: %s", pod.position());
                        hall.succeed();
                    }
                });
    }

    /**
     * A shot shuts every node for a moment, and a refused charge stays in the hand and says why. A burst of the sonar
     * holds it with its nodes open.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aShotShutsTheNodesAndABurstOpensThem(GameTestHelper helper) {
        start(
                helper,
                2,
                hall -> {
                    hall.person("ListenerShoots", 0, 0);
                    hall.pod(17, 0, hall.person("ListenerBursts", 17, 3));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer shooter = hall.people.getFirst();
                    if (hall.ticks == WARNED) {
                        hall.decoy(15, 15);
                    }
                    if (hall.ticks == WARNED + DOWN + 5) {
                        Vec3 node = hall.open().getFirst();
                        DrawSources.BANG.invoker().onBang(hall.level, hall.at(0, 0));
                        expect(helper, hall.open().isEmpty(), "a shot shuts them all");
                        hall.before(shooter, node);
                        expect(helper, !hall.plants(shooter), "it takes no charge");
                        expect(helper, held(shooter) == 1, "which stays in the hand");
                    }
                    if (hall.ticks == WARNED + DOWN + 8) {
                        expect(helper, told(shooter, "node_shut"), "told why: %s", shooter.actionBarMessages());
                        PodEntity pod = hall.pods.getFirst();
                        int held = PodSonarBurst.BURST
                                .invoker()
                                .onBurst(new SonarPing(pod, hall.level, pod.position(), 32, 32));
                        expect(helper, held == 1, "the burst holds it");
                        expect(helper, hall.open().size() >= 3, "with its nodes open: %s", hall.open());
                    }
                    if (hall.ticks == WARNED + DOWN + 60) {
                        hall.before(shooter, hall.open().getFirst());
                        expect(helper, hall.plants(shooter), "one can be set now");
                        hall.succeed();
                    }
                });
    }

    /** With nobody there it sleeps after a minute; after a restart it warns again, and what was done stays done. */
    @GameTest(maxTicks = MAX_TICKS + 1400)
    public void aRestartWarnsAgainAndAnEmptyLairSleeps(GameTestHelper helper) {
        CharterId[] charter = {null};
        int[] left = {0};
        start(
                helper,
                3,
                hall -> {
                    charter[0] = hall.found(hall.person("ListenerReturns", 0, 0));
                    GreatListenerData.update(
                            hall.level.getServer(), charter[0], was -> new BossData.Record(0.5f, true));
                    GreatListener.wake(hall.level, hall.lair);
                    hall.decoy(15, 15);
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    if (hall.ticks == WARNED + DOWN + 5) {
                        expect(helper, hall.open().size() >= 3, "its legs are down");
                        GreatListener.forget(hall.level, hall.lair);
                        expect(helper, hall.open().isEmpty(), "the server stops");
                        expect(helper, awake(hall), "and has it awake");
                        expect(helper, GreatListener.rouse(hall.level, hall.lair), "it is back");
                    }
                    if (hall.ticks == 2 * WARNED + DOWN) {
                        expect(
                                helper,
                                hall.open().isEmpty() && hall.struckNext().isEmpty(),
                                "it warns again");
                        expect(helper, hall.driven(charter[0]) == 0.5f, "half driven off, as before");
                        person.leave();
                        left[0] = hall.ticks;
                    }
                    if (left[0] > 0 && hall.ticks == left[0] + TUNING.will().sleepTicks() - 20) {
                        expect(helper, awake(hall), "for a minute it waits");
                    }
                    if (left[0] > 0 && hall.ticks == left[0] + TUNING.will().sleepTicks() + 20) {
                        expect(helper, !awake(hall), "then it sleeps");
                        hall.succeed();
                    }
                });
    }

    private static boolean awake(Hall hall) {
        return hall.level
                .getServer()
                .getDataStorage()
                .computeIfAbsent(GreatListenerData.TYPE)
                .isAwakeAt(hall.lair.middle());
    }

    /** A charter's own noise near the lair wakes it once ever; after that only a hand on the Nervium does. */
    @GameTest(maxTicks = MAX_TICKS)
    public void itHearsACharterOnce(GameTestHelper helper) {
        start(
                helper,
                4,
                hall -> {
                    MockPlayer person = hall.person("ListenerHeard", 0, 0);
                    hall.person("ListenerNobody", 3, 0);
                    CharterId charter = hall.found(person);
                    GreatListener.hears(hall.level, hall.lair, hall.at(5, 0));
                    expect(helper, awake(hall), "its noise wakes it");
                    expect(
                            helper,
                            GreatListenerData.of(hall.level.getServer(), charter)
                                    .heard(),
                            "and it has heard them");
                    hall.clear();
                },
                hall -> {
                    if (hall.ticks == 1) {
                        MockPlayer nobody = hall.person("ListenerStray", 0, 0);
                        hall.level.getServer().getDataStorage().computeIfAbsent(GreatListenerData.TYPE);
                        GreatListener.hears(
                                hall.level, hall.lair, nobody.player().position());
                        expect(helper, hall.open().isEmpty(), "one of no charter does not wake it");
                        expect(
                                helper,
                                GreatListener.rouse(hall.level, hall.lair),
                                "it was not awake, or it could not be roused");
                        hall.succeed();
                    }
                });
    }

    /**
     * Crews that make no mistake, by what they see: one throws the decoys, whoever is nearest sets the charge, and all
     * keep off what rings. The log says how long each takes. One alone needs a minute and 20 s at the least, a charge
     * for each blow and a decoy for each time its nodes open; and a leg is always left to strike.
     */
    @GameTest(maxTicks = CREW_TICKS)
    public void aCrewOfOneDrivesItOffWithDecoys(GameTestHelper helper) {
        crew(helper, 5, 1, 0, 4);
    }

    @GameTest(maxTicks = CREW_TICKS)
    public void twoOnFootDriveItOff(GameTestHelper helper) {
        crew(helper, 8, 2, 0, 5);
    }

    @GameTest(maxTicks = CREW_TICKS)
    public void fourOnFootDriveItOff(GameTestHelper helper) {
        crew(helper, 9, 4, 0, 7);
    }

    @GameTest(maxTicks = CREW_TICKS)
    public void fourInTwoPodsDriveItOff(GameTestHelper helper) {
        crew(helper, 10, 2, 2, 7);
    }

    /** Fights it with so many on foot and so many pods that idle, which takes {@code blows}. */
    private static void crew(GameTestHelper helper, int index, int walkers, int pods, int blows) {
        CharterId[] charter = {null};
        int[] charges = {0};
        start(
                helper,
                index,
                hall -> {
                    for (int i = 0; i < walkers; i++) {
                        hall.person("ListenerCrew" + index + "x" + i, 16, 3 * i);
                    }
                    MockPlayer first = hall.people.getFirst();
                    charter[0] = hall.found(first);
                    for (int i = 0; i < pods; i++) {
                        hall.pod(19, 8 - 16 * i, hall.person("ListenerSeat" + index + "x" + i, 19, 11 - 16 * i));
                    }
                    for (MockPlayer other : hall.people) {
                        if (other != first) {
                            TestCharters.join(
                                    helper, hall.level.getServer(), charter[0], first.player(), other.player());
                        }
                    }
                    if (walkers == 1) {
                        // Theirs, which idles by the edge with nobody in it: its seat fills their suit.
                        hall.parked(20, 0);
                    }
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    List<MockPlayer> onFoot = hall.people.subList(0, walkers);
                    expect(helper, GreatListener.folded(hall.level, hall.lair) < 4, "a leg is always left");
                    if (hall.driven(charter[0]) >= 1) {
                        int took = hall.ticks - WARNED;
                        DeepCharter.LOGGER.info(
                                "Great Listener, {} on foot and {} pods: {} s, {} charges, {} decoys",
                                walkers,
                                pods,
                                took / 20,
                                charges[0],
                                hall.decoys.size());
                        expect(helper, charges[0] == blows, "%s blows, not %s", blows, charges[0]);
                        expect(helper, took >= 80 * 20, "it is over in %s s", took / 20);
                        expect(helper, walkers > 1 || hall.decoys.size() <= 4, "%s decoys", hall.decoys.size());
                        PodEntity air = hall.pods.isEmpty() ? null : hall.pods.getFirst();
                        expect(
                                helper,
                                walkers > 1 || (air != null && air.hull() >= air.maxHull() - 0.01f),
                                "the pod they breathe in stands whole");
                        hall.succeed();
                        return;
                    }
                    for (MockPlayer one : onFoot) {
                        expect(helper, one.player().isAlive(), "one died after %s charges", charges[0]);
                    }
                    if (hall.ticks < WARNED) {
                        return;
                    }
                    Optional<Vec3> decoy = hall.decoys.stream()
                            .filter(place -> DrawSources.isSounding(hall.level, place))
                            .findFirst();
                    if (decoy.isEmpty()) {
                        Vec3 off = onFoot.getFirst().player().position().subtract(hall.at(0, 0));
                        hall.decoy(off.x > 0 ? -14 : 14, off.z > 0 ? -4 : 4);
                        return;
                    }
                    for (MockPlayer one : onFoot) {
                        if (walkers > 1) {
                            // How several share the seats of their pods is not played here.
                            SuitScenes.setReserve(one.player(), FULL_SUIT, true);
                        } else if (breathes(hall, one)) {
                            continue;
                        }
                        if (walks(hall, one, decoy.get())) {
                            long up = (long) charges[0] - GreatListener.folded(hall.level, hall.lair);
                            long heard = rises(onFoot.getFirst());
                            expect(helper, heard == up, "%s legs are up again, %s were heard", up, heard);
                            charges[0]++;
                        }
                    }
                });
    }

    /** One tick of a person who goes to their pod for air while the nodes are shut: whether they are at it. */
    private static boolean breathes(Hall hall, MockPlayer one) {
        PodEntity pod = hall.pods.getFirst();
        float left = SuitScenes.state(one.player()).reserve() / FULL_SUIT;
        if (one.player().isPassenger()) {
            if (left >= 0.98f) {
                one.player().stopRiding();
                hall.look(one, hall.at(17, 0), hall.at(0, 0));
            }
            return true;
        }
        if (left > LOW_SUIT || !hall.open().isEmpty()) {
            return false;
        }
        Vec3 here = one.player().position();
        Vec3 step = pod.position().subtract(here).multiply(1, 0, 1);
        if (step.length() < 3) {
            expect(hall.helper, one.player().startRiding(pod), "they sit down in their pod");
        } else {
            hall.look(one, here.add(step.normalize().scale(WALK)), pod.position());
        }
        return true;
    }

    /** One tick of somebody on foot: off what is about to be struck, else to a node and a charge on it. */
    private static boolean walks(Hall hall, MockPlayer one, Vec3 decoy) {
        Vec3 here = one.player().position();
        Optional<Vec3> under =
                hall.struckNext().stream().filter(at -> at.closerThan(here, 6)).findFirst();
        Optional<Vec3> node = hall.open().stream()
                .filter(at -> at.distanceTo(decoy) > 9)
                .min(Comparator.comparingDouble(at -> at.distanceToSqr(here)));
        Vec3 to = under.map(at -> here.add(here.subtract(at).multiply(1, 0, 1).normalize()))
                .orElseGet(() -> node.map(at -> new Vec3(at.x, here.y, at.z)).orElse(here));
        if (under.isEmpty() && node.isPresent() && to.distanceTo(here) <= 2.6) {
            hall.look(one, here, node.get());
            return hall.plants(one);
        }
        Vec3 step = to.subtract(here).multiply(1, 0, 1);
        if (step.length() > 0.01) {
            hall.look(one, here.add(step.normalize().scale(Math.min(WALK, step.length()))), to.add(0, 1, 0));
        }
        return false;
    }

    /**
     * Whoever sets a charge is told to walk away, and may: it goes off with nobody there and is their charter's blow.
     * So it is where the server stops first. A step out of the lair and back changes nothing else.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aChargeCountsWhoeverIsThere(GameTestHelper helper) {
        CharterId[] charter = {null};
        int down = WARNED + DOWN + 5;
        start(
                helper,
                11,
                hall -> {
                    charter[0] = hall.found(hall.person("ListenerLeaves", 0, 0));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    if (hall.ticks == WARNED) {
                        hall.decoy(15, 15);
                    }
                    if (hall.ticks == down) {
                        hall.look(person, hall.at(25.5, 0), hall.at(0, 0));
                    }
                    if (hall.ticks == down + 2) {
                        hall.look(person, hall.at(0, 0), hall.at(1, 0));
                    }
                    if (hall.ticks == down + 4) {
                        expect(helper, hall.open().size() >= 3, "a moment outside changes nothing: %s", hall.open());
                        hall.before(person, hall.open().getFirst());
                        expect(helper, hall.plants(person), "it is set: %s", person.actionBarMessages());
                        hall.look(person, hall.at(25.5, 0), hall.at(0, 0));
                    }
                    if (hall.ticks == down + 4 + TUNING.legs().fuseTicks() + 5) {
                        expect(helper, hall.driven(charter[0]) == 0.25f, "a blow: %s", hall.driven(charter[0]));
                        GreatListener.forget(hall.level, hall.lair);
                        GreatListener.rouse(hall.level, hall.lair);
                        hall.look(person, hall.at(0, 0), hall.at(1, 0));
                    }
                    if (hall.ticks == 2 * down + TUNING.legs().fuseTicks() + 20) {
                        hall.before(person, hall.open().getFirst());
                        expect(helper, hall.plants(person), "another: %s", person.actionBarMessages());
                        GreatListenerData.update(
                                hall.level.getServer(), charter[0], was -> new BossData.Record(0.75f, true));
                        GreatListener.settle(hall.level.getServer());
                        expect(helper, hall.driven(charter[0]) == 1f, "it counts as the server stops");
                        expect(helper, !awake(hall), "and it was the last: a restart finds it gone");
                        UUID who = person.player().getUUID();
                        person.leave();
                        hall.people.add(MockPlayers.join(helper, "ListenerLeaves", who));
                    }
                    if (hall.ticks == 2 * down + TUNING.legs().fuseTicks() + 25) {
                        expect(helper, read(hall.people.getLast(), "gone"), "they are told as they come back");
                        hall.succeed();
                    }
                });
    }

    /** A leg stays folded for 75 s, a blow shuts every node for its rounds, and says how many are left. */
    @GameTest(maxTicks = MAX_TICKS + 1200)
    public void aBlowShutsItTightAndFoldsALeg(GameTestHelper helper) {
        int[] blown = {0};
        int[] rounds = {0};
        boolean[] over = {false};
        start(
                helper,
                12,
                hall -> {
                    hall.found(hall.person("ListenerCounts", 0, 0));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    if (hall.ticks >= WARNED
                            && hall.decoys.stream().noneMatch(at -> DrawSources.isSounding(hall.level, at))) {
                        hall.decoy(15, 15);
                    }
                    if (hall.ticks == WARNED + DOWN + 5) {
                        hall.before(person, hall.at(-9, -9).add(0, 2.5, 0));
                        expect(helper, hall.plants(person), "it is set: %s", person.actionBarMessages());
                        expect(helper, hall.open().isEmpty(), "and the others are shut meanwhile: %s", hall.open());
                    }
                    boolean lifted = !hall.struckNext().isEmpty();
                    if (blown[0] == 0 && GreatListener.folded(hall.level, hall.lair) == 1) {
                        blown[0] = hall.ticks;
                        over[0] = lifted;
                    }
                    if (blown[0] == 0) {
                        return;
                    }
                    if (over[0] && !lifted) {
                        rounds[0]++;
                        if (rounds[0] < 4) {
                            expect(helper, hall.open().isEmpty(), "open after %s rounds", rounds[0]);
                        } else if (rounds[0] == 4) {
                            expect(helper, hall.open().size() >= 2, "shut after four: %s", hall.open());
                        }
                    }
                    over[0] = lifted;
                    if (hall.ticks == blown[0] + 1400) {
                        expect(helper, GreatListener.folded(hall.level, hall.lair) == 1, "folded for 72 s");
                        expect(helper, rises(person) == 0, "and still");
                    }
                    if (hall.ticks == blown[0] + 1480) {
                        expect(helper, rises(person) == 1, "it is heard as it comes up");
                        expect(
                                helper,
                                hall.open().stream().noneMatch(node -> node.closerThan(hall.at(-9, -9), 4)),
                                "for three seconds it has no node: %s",
                                hall.open());
                    }
                    if (hall.ticks == blown[0] + 1550) {
                        expect(helper, GreatListener.folded(hall.level, hall.lair) == 0, "and stands again");
                        expect(helper, rounds[0] >= 4, "only %s rounds", rounds[0]);
                        expect(helper, told(person, "tight"), "it counted down: %s", person.actionBarMessages());
                        expect(helper, told(person, "opens"), "and said that they open");
                        hall.succeed();
                    }
                });
    }

    /** How often {@code person} has heard a folded leg come up again. */
    private static long rises(MockPlayer person) {
        return person.soundsInTheWorld().stream()
                .filter(DeepSound.CREATURE_GREAT_LISTENER_RISE.event().location()::equals)
                .count();
    }

    /**
     * A pod that works rings, and shuts the nodes near it for as long as it does, which whoever tries one is told. Two
     * side by side are one place: neither is struck twice.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aWorkingPodRingsAndShutsTheNodesNearIt(GameTestHelper helper) {
        float[] hull = {0, 0};
        int[] struck = {0, 0};
        start(
                helper,
                13,
                hall -> {
                    hall.person("ListenerTries", 0, 0);
                    hall.pod(12, 12, hall.person("ListenerFlies", 12, 15));
                    hall.pod(15, 12, hall.person("ListenerBeside", 15, 15));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    if (hall.ticks >= WARNED && struck[0] == 0) {
                        for (int i = 0; i < 2; i++) {
                            PodEntity pod = hall.pods.get(i);
                            pod.setPos(hall.at(12 + 3 * i + 0.1 * (hall.ticks % 2), 12));
                            hull[i] = pod.hull();
                        }
                    }
                    if (hall.ticks == WARNED + DOWN + 5) {
                        expect(helper, hall.struckNext().size() == 1, "one leg: %s", hall.struckNext());
                        expect(helper, hall.struckNext().getFirst().closerThan(hall.at(13, 12), 4), "over the pods");
                        expect(
                                helper,
                                hall.open().stream().allMatch(node -> node.distanceTo(hall.at(12, 12)) > 12)
                                        && !hall.open().isEmpty(),
                                "only the far nodes are open: %s",
                                hall.open());
                        // The leg nearest the pods is the one that strikes: this one stands, 12 blocks from them.
                    }
                    if (struck[0] == 0
                            && hall.pods.getFirst().hull()
                                    < hall.pods.getFirst().maxHull() - 1) {
                        struck[0] = 1;
                        float lost = hull[0] - hall.pods.getFirst().hull();
                        float share =
                                hall.pods.getFirst().maxHull() * TUNING.strike().hullShare();
                        expect(helper, lost < share + 0.01f, "one strike, not %s", lost);
                        hall.look(person, hall.at(7, 7), hall.at(9, 9).add(0, 2.5, 0));
                        expect(helper, !hall.plants(person), "the node by the pods is shut");
                        struck[1] = hall.ticks;
                    }
                    // What a person reads is on its way for a tick.
                    if (struck[1] > 0 && hall.ticks == struck[1] + 3) {
                        expect(helper, told(person, "node_pod"), "and says why: %s", person.actionBarMessages());
                        hall.succeed();
                    }
                });
    }

    /** Crystal broken by hand rings all over the lair, though a decoy sounds down in a well under it. */
    @GameTest(maxTicks = MAX_TICKS)
    public void crystalBrokenByHandRings(GameTestHelper helper) {
        BlockPos[] crystal = {BlockPos.ZERO};
        start(
                helper,
                14,
                hall -> {
                    MockPlayer person = hall.person("ListenerBreaks", 19, 0);
                    crystal[0] = hall.middle.offset(20, 0, 0);
                    hall.level.setBlock(crystal[0], LayerBlocks.LATTICE_CRYSTAL.defaultBlockState(), Block.UPDATE_ALL);
                    expect(helper, person.player().isAlive(), "there");
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    if (hall.ticks == WARNED) {
                        Vec3 well = hall.at(0, 0).subtract(0, 20, 0);
                        DrawSources.addDecoy(hall.level, well, 40, hall.level.getGameTime() + 400);
                        hall.decoys.add(well);
                        hall.people.getFirst().player().gameMode.destroyBlock(crystal[0]);
                    }
                    if (hall.ticks > WARNED
                            && hall.struckNext().stream()
                                    .anyMatch(at -> at.closerThan(Vec3.atCenterOf(crystal[0]), 2))) {
                        hall.succeed();
                    }
                    expect(helper, hall.ticks < WARNED + 200, "it has not heard the crystal");
                });
    }

    /**
     * A thrown charge that lands by a node shuts it, does nothing to it and opens no hole in the floor, and whoever
     * threw it is told how it is done. One set by hand beside a node stays in the hand.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void onlyAHandOnTheNodeHurtsIt(GameTestHelper helper) {
        CharterId[] charter = {null};
        int down = WARNED + DOWN + 5;
        start(
                helper,
                15,
                hall -> {
                    charter[0] = hall.found(hall.person("ListenerThrows", 0, 0));
                    GreatListener.wake(hall.level, hall.lair);
                    BlockPos floor = hall.middle.below();
                    // A thrown charge clears rock only where there is Company rock in it.
                    BlockPos.betweenClosed(hall.middle.offset(-12, -1, -12), hall.middle.offset(-6, -1, -6))
                            .forEach(at -> hall.level.setBlock(
                                    at, HazardBlocks.COMPANY_ROCK.defaultBlockState(), Block.UPDATE_ALL));
                    MockPlayer person = hall.people.getFirst();
                    expect(
                            helper,
                            !ChargeUse.useOn(person.player(), Consumable.DYNAMITE, floor, Direction.UP)
                                    .consumesAction(),
                            "no charge on the floor while it warns");
                    expect(helper, held(person) == 1, "it stays in the hand");
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    if (hall.ticks == 2) {
                        expect(helper, told(person, "not_yet"), "told why: %s", person.actionBarMessages());
                    }
                    if (hall.ticks == WARNED) {
                        hall.decoy(15, 15);
                    }
                    if (hall.ticks == down) {
                        hall.look(person, hall.at(0, 0), hall.at(3, 0));
                        expect(helper, inHand(person) == LooseCharges.InHand.Does.REFUSES, "none on the floor");
                        for (Vec3 off : List.of(
                                hall.at(0, 0).subtract(0, 8, 0),
                                hall.at(23, 0),
                                hall.at(0, 0).add(0, 20, 0))) {
                            hall.look(person, off, off.add(1, 0, 0));
                            expect(
                                    helper,
                                    inHand(person) == LooseCharges.InHand.Does.NOTHING,
                                    "its floor ends before %s",
                                    off);
                        }
                        expect(helper, spares(hall, 20, -1), "no blast opens its floor, to the edge");
                        expect(helper, !spares(hall, 23, -1) && !spares(hall, 20, -2), "nor is anything else spared");
                        ThrownKitEntity.LANDED.invoker().onLanded(hall.level, hall.at(-9, -9), person.player(), false);
                    }
                    if (hall.ticks == down + 3) {
                        expect(helper, told(person, "not_here"), "told why: %s", person.actionBarMessages());
                        expect(helper, !told(person, "by_hand"), "a flare that lands there is no charge");
                        hall.look(person, hall.at(-6, -6), hall.at(-9, -9));
                        expect(
                                helper,
                                ChargeUse.use(person.player(), Consumable.THROWN_CHARGE)
                                        .consumesAction(),
                                "it is thrown: %s",
                                person.actionBarMessages());
                    }
                    if (hall.ticks == down + 23) {
                        expect(
                                helper,
                                hall.open().stream().noneMatch(node -> node.closerThan(hall.at(-9, -9), 4)),
                                "its landing shuts the node: %s",
                                hall.open());
                        expect(helper, told(person, "by_hand"), "told how: %s", person.actionBarMessages());
                    }
                    if (hall.ticks == down + 120) {
                        expect(helper, hall.driven(charter[0]) == 0, "it is no blow");
                        expect(
                                helper,
                                BlockPos.betweenClosedStream(
                                                hall.middle.offset(-14, -1, -14), hall.middle.offset(-4, -1, -4))
                                        .noneMatch(at ->
                                                hall.level.getBlockState(at).isAir()),
                                "it opens no hole in the floor");
                        hall.succeed();
                    }
                });
    }

    private static LooseCharges.InHand.Does inHand(MockPlayer person) {
        return LooseCharges.IN_HAND.invoker().onUse(person.player());
    }

    private static boolean spares(Hall hall, int east, int up) {
        return PodCharge.SPARES.invoker().spares(hall.level, hall.middle.offset(east, up, 0));
    }

    /** What rings within 48 blocks of the world's lair wakes it: a charge, and a drill in crystal. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aChargeOrADrillNearWakesIt(GameTestHelper helper) {
        start(
                helper,
                16,
                hall -> {
                    MinecraftServer server = hall.level.getServer();
                    Vec3 far = hall.at(35, 0);
                    MockPlayer blaster = hall.person("ListenerBlasts", 35, 0);
                    MockPlayer driller = hall.person("ListenerDrills", 35, 3);
                    MockPlayer watcher = hall.person("ListenerWatches", 35, 6);
                    watcher.player().setGameMode(GameType.SPECTATOR);
                    hall.found(blaster);
                    CharterId drills = hall.found(driller);
                    PodEntity pod = hall.pod(35, 5, driller);
                    WorldData.with(server, LairData.TYPE, LairData.of(hall.lair), () -> {
                        PodDrill.CUTTING.invoker().onCutting(pod, hall.level, false);
                        expect(helper, !awake(hall), "a drill in plain rock does not wake it");
                        PodCharge.BLASTED.invoker().onBlasted(hall.level, AABB.ofSize(far, 3, 3, 3), false);
                        expect(helper, awake(hall), "a charge wakes it");
                    });
                    hall.clearFight();
                    // Both were near and are heard, the first by its waking; the second is not yet.
                    expect(
                            helper,
                            !GreatListenerData.of(server, drills).heard(),
                            "awake already, it has not come for this one's noise");
                    WorldData.with(server, LairData.TYPE, LairData.of(hall.lair), () -> {
                        PodDrill.CUTTING.invoker().onCutting(pod, hall.level, true);
                        expect(helper, awake(hall), "a drill in crystal wakes it");
                        hall.clearFight();
                        PodDrill.CUTTING.invoker().onCutting(pod, hall.level, true);
                        expect(helper, !awake(hall), "but only once for each charter");
                        // As the server that stops with it awake finds it.
                        GreatListener.wake(hall.level, hall.lair);
                        GreatListener.forget(hall.level, hall.lair);
                        GreatListener.wakeAgain(server);
                        expect(helper, !GreatListener.rouse(hall.level, hall.lair), "it is awake after a restart");
                    });
                },
                hall -> {
                    if (hall.ticks == 2) {
                        expect(
                                helper,
                                hall.people.getFirst().chatMessages().stream()
                                        .anyMatch(line -> line.toString().contains("great_listener_heard")),
                                "they are told that it has heard them: %s",
                                hall.people.getFirst().chatMessages());
                        expect(helper, !read(hall.people.getLast(), "heard"), "but not one who only watches");
                        hall.succeed();
                    }
                });
    }

    /** Whoever was there in the last minute counts for what it takes; one of no charter does not keep it going. */
    @GameTest(maxTicks = MAX_TICKS)
    public void whoWasThereCountsAndAStrayKeepsNothingGoing(GameTestHelper helper) {
        CharterId[] charter = {null};
        int down = WARNED + DOWN + 5;
        int second = down + 600;
        int[] over = {0};
        start(
                helper,
                17,
                hall -> {
                    charter[0] = hall.found(hall.person("ListenerStays", 0, 0));
                    hall.person("ListenerGoes", 0, 3);
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    MockPlayer stray = hall.people.getLast();
                    if (hall.ticks >= WARNED
                            && hall.decoys.stream().noneMatch(at -> DrawSources.isSounding(hall.level, at))) {
                        hall.decoy(15, 15);
                    }
                    if (hall.ticks == WARNED + 5) {
                        // arrived-ok: out of the lair, in chunks the test holds
                        stray.teleportTo(hall.level, hall.at(25.5, 0), 0f, 0f);
                    }
                    if (hall.ticks == down) {
                        hall.before(person, hall.at(-9, -9).add(0, 2.5, 0));
                        expect(helper, hall.plants(person), "it is set: %s", person.actionBarMessages());
                        hall.look(person, hall.at(0, 0), hall.at(1, 0));
                    }
                    if (hall.ticks == down + TUNING.legs().fuseTicks() + 5) {
                        expect(helper, hall.driven(charter[0]) == 0.2f, "one of five: %s", hall.driven(charter[0]));
                        GreatListenerData.update(
                                hall.level.getServer(), charter[0], was -> new BossData.Record(0.9f, true));
                        // arrived-ok: as above
                        stray.teleportTo(hall.level, hall.at(0, 3), 0f, 0f);
                    }
                    if (hall.ticks >= second
                            && hall.driven(charter[0]) < 1
                            && !hall.open().isEmpty()) {
                        hall.before(person, hall.open().getFirst());
                        hall.plants(person);
                        hall.look(person, hall.at(25.5, 0), hall.at(0, 0));
                    }
                    if (over[0] == 0 && hall.driven(charter[0]) >= 1) {
                        expect(helper, !awake(hall), "it goes, though one of no charter is there");
                        over[0] = hall.ticks;
                    }
                    if (over[0] > 0 && hall.ticks == over[0] + 3) {
                        expect(helper, read(stray, "over"), "whoever is there is told");
                        expect(helper, read(person, "over"), "and whose blow it was, 25 blocks off");
                        hall.succeed();
                    }
                });
    }

    /** A decoy lasts four strikes, and nobody past the edge of the floor is thrown at all. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aDecoyLastsFourStrikesAndWhoIsPastTheEdgeStays(GameTestHelper helper) {
        int[] rounds = {0};
        boolean[] over = {false};
        start(
                helper,
                18,
                hall -> {
                    hall.pod(21.5, 0, hall.person("ListenerEdge", 21.5, 3));
                    hall.pods.getFirst().setHull(hall.pods.getFirst().maxHull());
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    PodEntity pod = hall.pods.getFirst();
                    if (hall.ticks == WARNED) {
                        hall.decoy(19, 0);
                    }
                    boolean lifted = !hall.struckNext().isEmpty();
                    if (over[0] && !lifted) {
                        rounds[0]++;
                        expect(helper, pod.hull() < pod.maxHull(), "it strikes the pod");
                        boolean sounds = DrawSources.isSounding(hall.level, hall.decoys.getFirst());
                        expect(helper, sounds == (rounds[0] < 4), "after %s strikes it sounds: %s", rounds[0], sounds);
                    }
                    over[0] = lifted;
                    expect(helper, Math.abs(pod.getX() - hall.at(21.5, 0).x) < 0.3, "it stays: %s", pod.position());
                    if (rounds[0] == 4) {
                        hall.succeed();
                    }
                });
    }

    /** A burst while its legs are on their way brings them down whole, with their nodes open. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aBurstBringsHalfLoweredLegsDown(GameTestHelper helper) {
        start(
                helper,
                19,
                hall -> {
                    hall.pod(17, 0, hall.person("ListenerHalf", 17, 3));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    if (hall.ticks == WARNED) {
                        hall.decoy(15, 15);
                    }
                    if (hall.ticks == WARNED + DOWN / 2) {
                        expect(helper, hall.open().isEmpty(), "they are on their way");
                        PodEntity pod = hall.pods.getFirst();
                        PodSonarBurst.BURST.invoker().onBurst(new SonarPing(pod, hall.level, pod.position(), 32, 32));
                        expect(helper, hall.open().size() == 4, "four nodes: %s", hall.open());
                        hall.succeed();
                    }
                });
    }

    /** A ping marks the nodes of the legs that stand, and nothing of it while none does. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPingMarksTheNodesThatStand(GameTestHelper helper) {
        start(
                helper,
                6,
                hall -> {
                    hall.pod(17, 0, hall.person("ListenerPings", 17, 3));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    if (hall.ticks == WARNED + 5) {
                        // One ping in four has a false contact somewhere: what is there is in every one.
                        List<BlockPos> marks = new ArrayList<>(marks(hall));
                        for (int ping = 0; ping < 7; ping++) {
                            marks.retainAll(marks(hall));
                        }
                        expect(
                                helper,
                                hall.lair.feet().stream()
                                        .noneMatch(foot -> marks.stream().anyMatch(at -> at.closerThan(foot, 4))),
                                "no leg stands: %s",
                                marks);
                        hall.decoy(15, 15);
                    }
                    if (hall.ticks == WARNED + 5 + DOWN + 5) {
                        List<BlockPos> nodes =
                                hall.open().stream().map(BlockPos::containing).toList();
                        expect(helper, nodes.size() >= 3, "its legs are down: %s", nodes);
                        expect(helper, marks(hall).containsAll(nodes), "%s are marked, not %s", marks(hall), nodes);
                        hall.succeed();
                    }
                });
    }

    /** What a ping of the hall's pod shows that moved. */
    private static List<BlockPos> marks(Hall hall) {
        PodEntity pod = hall.pods.getFirst();
        List<BlockPos> marks = new ArrayList<>();
        SonarEvents.COLLECT.invoker().collect(new SonarPing(pod, hall.level, pod.position(), 48, 0), (kind, at) -> {
            if (kind == SonarKind.MOVED) {
                marks.add(at);
            }
        });
        return marks;
    }

    /** One danger at a time: no small Listener wakes in its lair while it is awake, and one does once it is gone. */
    @GameTest(maxTicks = MAX_TICKS)
    public void noSmallListenerWakesBesideIt(GameTestHelper helper) {
        List<Listener> small = new ArrayList<>();
        int asleep = WARNED + 200;
        start(
                helper,
                7,
                hall -> {
                    hall.person("ListenerSmall", 0, 0);
                    small.add(Listeners.stage(hall.level, hall.at(5, 0)));
                    TestCleanups.onFinish(helper, () -> small.forEach(Listener::discard));
                    GreatListener.wake(hall.level, hall.lair);
                    hall.decoy(-12, 0);
                },
                hall -> {
                    Listener listener = small.getFirst();
                    if (hall.ticks <= asleep) {
                        expect(helper, listener.phase() == Listener.Phase.STAND, "it wakes beside the Great Listener");
                    }
                    if (hall.ticks == asleep) {
                        GreatListener.forget(hall.level, hall.lair);
                        hall.decoy(-12, 0);
                    }
                    if (hall.ticks > asleep && listener.phase() != Listener.Phase.STAND) {
                        hall.succeed();
                    }
                });
    }

    /** What it takes grows with who is there, and ends at a dozen. */
    @GameTest
    public void whatItTakesGrowsWithTheCrew(GameTestHelper helper) {
        GreatListenerTuning.Will will = TUNING.will();
        expect(helper, will.whole(1, 1) == 4, "a crew of one: %s", will.whole(1, 1));
        expect(helper, will.whole(0, 1) == 4, "one on foot: %s", will.whole(0, 1));
        expect(helper, will.whole(1, 3) == 6, "a pod and three on foot: %s", will.whole(1, 3));
        expect(helper, will.whole(2, 2) == 7, "two of each: %s", will.whole(2, 2));
        expect(helper, will.whole(8, 8) == 12, "a full server: %s", will.whole(8, 8));
        helper.succeed();
    }

    /**
     * While a blow has it shut a burst does nothing to it, and is not spent: the navigator is told why. Whom a leg hits
     * in such a round reads that it was not after them, which comes last.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aBurstDoesNothingWhileItIsShut(GameTestHelper helper) {
        int[] blown = {0};
        int[] hit = {0};
        start(
                helper,
                20,
                hall -> {
                    hall.found(hall.person("ListenerHit", 0, 0));
                    PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, hall.level);
                    pod.setPos(hall.at(17, 0));
                    pod.setFuel(100f);
                    pod.setOnGround(true);
                    hall.level.addFreshEntity(pod);
                    hall.pods.add(pod);
                    // The pilot, and the navigator, who bursts.
                    for (String name : List.of("ListenerDrives", "ListenerWastes")) {
                        expect(helper, hall.person(name, 17, 3).player().startRiding(pod), "they board");
                    }
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    MockPlayer navigator = hall.people.getLast();
                    if (hall.ticks == WARNED) {
                        hall.decoy(-12, 0);
                    }
                    if (hall.ticks == WARNED + DOWN + 5) {
                        hall.before(person, hall.at(9, 9).add(0, 2.5, 0));
                        expect(helper, hall.plants(person), "it is set: %s", person.actionBarMessages());
                    }
                    if (blown[0] == 0 && GreatListener.folded(hall.level, hall.lair) == 1) {
                        blown[0] = hall.ticks;
                        expect(helper, burst(hall) == 0, "the burst holds nothing");
                        expect(helper, hall.open().isEmpty(), "and opens nothing: %s", hall.open());
                        navigator.send(new SonarBurstPayload());
                        hall.look(person, hall.at(-11, 0), hall.at(0, 0));
                    }
                    if (blown[0] > 0 && hall.ticks == blown[0] + 3) {
                        expect(helper, told(navigator, "burst_tight"), "told why: %s", navigator.actionBarMessages());
                    }
                    if (hit[0] == 0 && person.player().getHealth() < 20) {
                        hit[0] = hall.ticks;
                    }
                    if (hit[0] > 0 && hall.ticks == hit[0] + 3) {
                        expect(helper, told(person, "tight"), "it is one of the shut rounds");
                        expect(helper, last(person).endsWith("strikes_foot"), "the last they read: %s", last(person));
                        hall.succeed();
                    }
                });
    }

    private static int burst(Hall hall) {
        PodEntity pod = hall.pods.getFirst();
        return PodSonarBurst.BURST.invoker().onBurst(new SonarPing(pod, hall.level, pod.position(), 32, 32));
    }

    /** A leg that hangs when a burst goes off does not fall while that holds it, and then does. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aBurstHoldsALegThatIsAboutToStrike(GameTestHelper helper) {
        int[] held = {0};
        start(
                helper,
                21,
                hall -> {
                    hall.pod(17, 0, hall.person("ListenerHolds", 17, 3));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    if (hall.ticks == WARNED) {
                        hall.decoy(-12, 0);
                    }
                    if (held[0] == 0 && !hall.struckNext().isEmpty()) {
                        held[0] = hall.ticks;
                        expect(helper, burst(hall) == 1, "it is held");
                    }
                    if (held[0] > 0 && hall.ticks <= held[0] + TUNING.will().stunTicks()) {
                        expect(helper, hall.struckNext().size() == 1, "it falls after %s ticks", hall.ticks - held[0]);
                    }
                    if (held[0] > 0
                            && hall.ticks
                                    == held[0]
                                            + TUNING.will().stunTicks()
                                            + TUNING.strike().liftTicks()
                                            + 5) {
                        expect(helper, hall.struckNext().isEmpty(), "it never falls");
                        hall.succeed();
                    }
                });
    }

    /** To it a burst is a noise: legs that were about to lift stay down for as long as after any other. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aBurstKeepsItsLegsDown(GameTestHelper helper) {
        int quiet = WARNED + DOWN + 10;
        int burst = quiet + TUNING.legs().quietTicks() - 40;
        start(
                helper,
                22,
                hall -> {
                    hall.pod(17, 0, hall.person("ListenerKeeps", 17, 3));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    if (hall.ticks == WARNED) {
                        hall.decoy(-12, 0);
                    }
                    if (hall.ticks == quiet) {
                        hall.decoys.forEach(at -> DrawSources.removeDecoy(hall.level, at));
                    }
                    if (hall.ticks == burst) {
                        expect(helper, burst(hall) == 1, "it is held");
                    }
                    if (hall.ticks == burst + TUNING.legs().quietTicks() - 20) {
                        expect(helper, hall.open().size() >= 3, "its legs are down: %s", hall.open());
                    }
                    if (hall.ticks == burst + TUNING.legs().quietTicks() + 20) {
                        expect(helper, hall.open().isEmpty(), "and lift after ten seconds of quiet");
                        hall.succeed();
                    }
                });
    }

    /** A charge of somebody of no charter who has gone is nobody's blow: it does not end the fight. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aStrangersChargeWithNobodyThereEndsNothing(GameTestHelper helper) {
        int down = WARNED + DOWN + 5;
        start(
                helper,
                23,
                hall -> {
                    hall.person("ListenerStranger", 0, 0);
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    if (hall.ticks == WARNED) {
                        hall.decoy(-12, 0);
                    }
                    if (hall.ticks == down) {
                        hall.before(person, hall.at(9, 9).add(0, 2.5, 0));
                        expect(helper, hall.plants(person), "it is set: %s", person.actionBarMessages());
                        hall.look(person, hall.at(25.5, 0), hall.at(0, 0));
                    }
                    if (hall.ticks == down + TUNING.legs().fuseTicks() + 5) {
                        expect(helper, GreatListener.folded(hall.level, hall.lair) == 1, "it has gone off");
                        expect(helper, awake(hall), "and it is still there");
                        expect(helper, !read(person, "over"), "nobody is told that it is over");
                        hall.succeed();
                    }
                });
    }

    /** Whoever leaves after a blow and comes back finds it as shut as it was, though it warns again. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aNewWarningOpensNothing(GameTestHelper helper) {
        int down = WARNED + DOWN + 5;
        int back = down + TUNING.legs().fuseTicks() + TUNING.legs().emptyTicks() + 20;
        start(
                helper,
                24,
                hall -> {
                    hall.found(hall.person("ListenerSneaks", 0, 0));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    if (hall.ticks == WARNED) {
                        hall.decoy(-12, 0);
                    }
                    if (hall.ticks == down) {
                        hall.before(person, hall.at(9, 9).add(0, 2.5, 0));
                        expect(helper, hall.plants(person), "it is set: %s", person.actionBarMessages());
                        hall.look(person, hall.at(25.5, 0), hall.at(0, 0));
                    }
                    if (hall.ticks == down + TUNING.legs().fuseTicks() + 5) {
                        hall.decoys.forEach(at -> DrawSources.removeDecoy(hall.level, at));
                    }
                    if (hall.ticks == back) {
                        hall.look(person, hall.at(0, 0), hall.at(1, 0));
                    }
                    if (hall.ticks == back + WARNED) {
                        hall.decoy(-12, 0);
                    }
                    if (hall.ticks == back + WARNED + DOWN + 5) {
                        expect(helper, hall.struckNext().size() == 1, "its legs are down");
                        expect(helper, hall.open().isEmpty(), "and as shut as before: %s", hall.open());
                        hall.succeed();
                    }
                });
    }

    /**
     * The fight at its loudest, under the very leg, with ten seconds of air left: the suit's line is the last on the
     * action bar, and what the fight has to say stands in the chat.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aSuitThatRunsOutIsReadOverTheFight(GameTestHelper helper) {
        int[] low = {0};
        start(
                helper,
                25,
                hall -> {
                    hall.found(hall.person("ListenerGasps", -11, 0));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer person = hall.people.getFirst();
                    if (hall.ticks == WARNED) {
                        hall.decoy(-12, 0);
                    }
                    float left = SuitTicker.secondsLeft(person.player());
                    if (low[0] == 0
                            && hall.ticks > WARNED + 5
                            && !hall.struckNext().isEmpty()) {
                        low[0] = hall.ticks;
                        float rate = SuitScenes.state(person.player()).reserve() / left;
                        SuitScenes.setReserve(
                                person.player(), rate * (SuitTuning.DEFAULT.urgentSeconds() + 0.5f), true);
                    }
                    if (low[0] > 0 && hall.ticks == low[0] + 90) {
                        expect(helper, person.player().getHealth() < 20, "the leg has hit them");
                        expect(helper, read(person, "strikes_foot"), "which they read in the chat");
                        expect(helper, last(person).endsWith("suit.critical"), "not over their air: %s", last(person));
                        hall.succeed();
                    }
                });
    }
}
