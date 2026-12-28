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
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSonarBurst;
import io.github.pkeppeler.deepcharter.pod.SonarEvents;
import io.github.pkeppeler.deepcharter.pod.SonarKind;
import io.github.pkeppeler.deepcharter.pod.SonarPing;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.repair.ThrownKitTuning;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ChargeUse;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** The Great Listener's fight (#929), in halls of its own size: noise brings its legs down on the place that rang. */
public class GreatListenerFightTest {
    private static final int LAYER = 5;
    private static final GreatListenerTuning TUNING = GreatListenerTuning.DEFAULT;
    private static final int WARNED = TUNING.legs().warnTicks();
    private static final int DOWN = TUNING.legs().downTicks();
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 1200;
    private static final int SOLO_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 6000;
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
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(at(dx, dz));
            pod.setFuel(100f);
            pod.setOnGround(true);
            level.addFreshEntity(pod);
            pods.add(pod);
            expect(helper, rider.player().startRiding(pod), "the pilot boards");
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
                        expect(helper, hall.struckNext().size() <= 1, "nothing new lifts");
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
     * One person alone, with a pod that idles at the edge, ends it with decoys: they walk, set a charge where it is
     * quiet, and walk off. The log says what it took.
     */
    @GameTest(maxTicks = SOLO_TICKS)
    public void aCrewOfOneDrivesItOffWithDecoys(GameTestHelper helper) {
        CharterId[] charter = {null};
        int[] charges = {0};
        @Nullable Vec3[] goal = {null};
        start(
                helper,
                5,
                hall -> {
                    charter[0] = hall.found(hall.person("ListenerSolo", 16, 0));
                    GreatListener.wake(hall.level, hall.lair);
                },
                hall -> {
                    MockPlayer solo = hall.people.getFirst();
                    ServerPlayer player = solo.player();
                    expect(helper, player.isAlive(), "the crew of one died after %s charges", charges[0]);
                    if (hall.driven(charter[0]) >= 1) {
                        DeepCharter.LOGGER.info(
                                "Great Listener, a crew of one: {} s, {} charges, {} decoys, {} health left",
                                (hall.ticks - WARNED) / 20,
                                charges[0],
                                hall.decoys.size(),
                                player.getHealth());
                        expect(helper, charges[0] == 4, "four blows, not %s", charges[0]);
                        expect(helper, hall.decoys.size() <= 6, "%s decoys", hall.decoys.size());
                        hall.succeed();
                        return;
                    }
                    if (hall.ticks < WARNED) {
                        return;
                    }
                    Vec3 here = player.position();
                    Optional<Vec3> decoy = hall.decoys.stream()
                            .filter(place -> DrawSources.isSounding(hall.level, place))
                            .findFirst();
                    if (decoy.isEmpty()) {
                        // To the side away from where they stand.
                        Vec3 off = here.subtract(hall.at(0, 0));
                        hall.decoy(off.x > 0 ? -14 : 14, off.z > 0 ? -4 : 4);
                        goal[0] = null;
                        return;
                    }
                    if (goal[0] == null || !hall.open().contains(goal[0])) {
                        goal[0] = hall.open().stream()
                                .filter(node -> node.distanceTo(decoy.get()) > 9)
                                .min(Comparator.comparingDouble(node -> node.distanceToSqr(here)))
                                .orElse(null);
                    }
                    // Off a place that is about to be struck, before anything else.
                    Optional<Vec3> under = hall.struckNext().stream()
                            .filter(at -> at.closerThan(here, 5.5))
                            .findFirst();
                    Vec3 to = under.map(at ->
                                    here.add(here.subtract(at).multiply(1, 0, 1).normalize()))
                            .orElse(goal[0] == null ? here : new Vec3(goal[0].x, here.y, goal[0].z));
                    if (under.isEmpty() && goal[0] != null && to.distanceTo(here) <= 2.6) {
                        hall.look(solo, here, goal[0]);
                        if (hall.plants(solo)) {
                            charges[0]++;
                        }
                        goal[0] = null;
                    } else if (to.distanceTo(here) > 0.01) {
                        Vec3 step = to.subtract(here).multiply(1, 0, 1);
                        hall.look(
                                solo, here.add(step.normalize().scale(Math.min(WALK, step.length()))), to.add(0, 1, 0));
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
                        expect(helper, marks(hall).isEmpty(), "no leg stands: %s", marks(hall));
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
}
