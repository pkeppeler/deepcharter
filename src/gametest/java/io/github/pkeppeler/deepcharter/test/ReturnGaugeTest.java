package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.fuel.ClimbHomeHint;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.fuel.ReturnGauge;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.Arrival;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The return gauge (#1275) tells the truth: the fuel its mark says the climb home takes is what the real pod burns
 * climbing, measured as {@code PodFuelTripTest} measures a trip. A stock Mole rests at the foot of an open shaft at
 * three depths, with three cargo loads, and holds the rotor until it reaches the top; the mark read at the foot must be
 * within {@value #TOLERANCE} of the litres burned. Each test prints its numbers on lines that start with {@code
 * [return-gauge]}.
 */
public class ReturnGaugeTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(ReturnGaugeTest.class);

    /** The issue's bar (#1275): the mark is within ten percent of the fuel the climb burns. */
    private static final double TOLERANCE = 0.10;
    /** Blocks from each shaft's foot to its top: a short climb, a middling one and most of layer 1. */
    private static final List<Integer> DEPTHS = List.of(30, 90, 170);
    /** The top of every shaft, in layer 1's own Y: under the crust above it. */
    private static final int TOP = TestLayers.worldY(1, 186);
    /** Ticks the pod stands at the foot before the climb, so it has settled on the floor. */
    private static final int SETTLE_TICKS = 10;
    /**
     * A climb of 170 blocks at the stock rotor's 7 blocks a second takes about 500 ticks; the slack covers a slow one.
     */
    private static final int CLIMB_TICKS = 3_000;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + CLIMB_TICKS;
    /** Ticks between the hint test's steps: a pod tick or two for the line to be sent. */
    private static final int HINT_TICKS = 5;
    /** How far under the colony's ground the synced mark's pod stands: a climb home of that many blocks and one. */
    private static final int MARK_BELOW_PAD = 40;
    /** The least share of the climb limit the near-limit test's load must reach, so a retune cannot lighten it. */
    private static final double NEAR_LIMIT = 0.85;
    /** Shafts {@value #STEP} blocks apart along X: each test takes three. */
    private static final int STEP = 16;

    private static final int Z = 52000;
    private static final int EMPTY_X = 52000;
    private static final int HALF_X = EMPTY_X + DEPTHS.size() * STEP;
    private static final int HEAVY_X = HALF_X + DEPTHS.size() * STEP;
    private static final int MARK_X = HEAVY_X + DEPTHS.size() * STEP;

    /** An empty bay. */
    @GameTest(maxTicks = MAX_TICKS)
    public void theMarkMatchesTheClimbOfAnEmptyPod(GameTestHelper helper) {
        climbs(helper, EMPTY_X, List.of(), 0);
    }

    /** About half the climb limit: an einsteinium and an ironium. */
    @GameTest(maxTicks = MAX_TICKS)
    public void theMarkMatchesTheClimbOfAHalfLoadedPod(GameTestHelper helper) {
        climbs(helper, HALF_X, List.of(OreType.EINSTEINIUM, OreType.IRONIUM), 0);
    }

    /**
     * Nine tenths of a stock Mole's climb limit, the most ore it can still climb with: the rotor has little lift left,
     * so the pod takes seconds to reach its full climb speed and the climb costs more.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void theMarkMatchesTheClimbOfAPodNearItsClimbLimit(GameTestHelper helper) {
        climbs(helper, HEAVY_X, List.of(OreType.EINSTEINIUM, OreType.EINSTEINIUM, OreType.IRONIUM), NEAR_LIMIT);
    }

    /** One shaft's climb: its pod and pilot, and the mark and fuel when the climb began. */
    private static final class Climb {
        final int depth;
        final PodEntity pod;
        final MockPlayer pilot;
        int settled;
        OptionalDouble predicted = OptionalDouble.empty();
        double startLitres;
        boolean done;

        Climb(int depth, PodEntity pod, MockPlayer pilot) {
            this.depth = depth;
            this.pod = pod;
            this.pilot = pilot;
        }
    }

    private static void climbs(GameTestHelper helper, int firstX, List<OreType> ores, double leastLoadShare) {
        ServerLevel level = TestLayers.level(helper, 1);
        List<Arrival<Climb>> climbs = new ArrayList<>();
        for (int i = 0; i < DEPTHS.size(); i++) {
            int depth = DEPTHS.get(i);
            int x = firstX + i * STEP;
            int floor = TOP - depth;
            RoomCarver.carve(level, x - 3, x + 3, floor - 3, floor - 1, Z - 3, Z + 3, Blocks.STONE);
            RoomCarver.carve(level, x - 3, x + 3, floor, TOP + 3, Z - 3, Z + 3, Blocks.AIR);
            Vec3 foot = new Vec3(x + 0.5, floor, Z + 0.5);
            MockPlayer pilot = MockPlayers.join(helper, "return-gauge-" + x);
            pilot.teleportTo(level, foot, -90f, 0f);
            Arrival<Climb> climb = new Arrival<>("the pod at " + depth + " blocks", "its chunk ticks");
            climbs.add(climb);
            FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(foot), () -> {
                PodEntity pod = TestEntities.create(PodRegistry.POD, level);
                pod.setPos(foot);
                pod.setYRot(-90f);
                level.addFreshEntity(pod);
                if (!pilot.player().startRiding(pod)) {
                    throw helper.assertionException("the pilot could not mount the pod");
                }
                fit(helper, pod, pilot, 1);
                for (OreType ore : ores) {
                    pod.cargo().tryAdd(pod, OreRegistry.stack(ore));
                }
                climb.set(new Climb(depth, pod, pilot));
            });
        }
        TestTicks.each(helper, () -> {
            if (climbs.stream().anyMatch(climb -> !climb.isPresent())) {
                return;
            }
            for (Arrival<Climb> arrival : climbs) {
                step(helper, arrival.get(), leastLoadShare);
            }
            if (climbs.stream().allMatch(climb -> climb.get().done)) {
                helper.succeed();
            }
        });
    }

    private static void step(GameTestHelper helper, Climb climb, double leastLoadShare) {
        if (climb.done) {
            return;
        }
        PodEntity pod = climb.pod;
        if (climb.settled < SETTLE_TICKS) {
            climb.pilot.setInput(Input.EMPTY);
            if (pod.onGround()) {
                climb.settled++;
            }
            if (climb.settled == SETTLE_TICKS) {
                PodLoad start = PodLoad.of(pod);
                expect(
                        helper,
                        start.load() >= leastLoadShare * start.climbLimit(),
                        "the load %.1f is under %.2f of the climb limit %.1f",
                        start.load(),
                        leastLoadShare,
                        start.climbLimit());
                climb.predicted = ReturnGauge.litresToClimb(pod, TOP - pod.getY());
                climb.startLitres = litres(pod);
                climb.pilot.setInput(Inputs.JUMP);
            }
            return;
        }
        if (pod.getY() < TOP) {
            if (pod.stranded()) {
                throw failure(helper, "the pod at %d blocks ran dry on the climb", climb.depth);
            }
            return;
        }
        climb.pilot.setInput(Input.EMPTY);
        climb.done = true;
        double burned = climb.startLitres - litres(pod);
        PodLoad load = PodLoad.of(pod);
        LOGGER.info(
                "[return-gauge] {} blocks, load {} of climb limit {}: mark {} L, burned {} L",
                climb.depth,
                load.load(),
                load.climbLimit(),
                climb.predicted,
                burned);
        if (climb.predicted.isEmpty()) {
            throw failure(helper, "the mark at %d blocks said the pod cannot climb, and it climbed", climb.depth);
        }
        double predicted = climb.predicted.getAsDouble();
        expect(
                helper,
                Math.abs(predicted - burned) <= TOLERANCE * burned,
                "the mark at %d blocks with a load of %.1f said %.3f L, the climb burned %.3f L: more than %.0f%% out",
                climb.depth,
                load.load(),
                predicted,
                burned,
                TOLERANCE * 100);
    }

    /**
     * The synced mark is the climb to the colony's pad, in percent of the tank: a pod with no gauge has none, tier 1
     * has the mark with no chime, and tier 2 adds the chime. The pilot's client reads it, so the server works it out.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void theSyncedMarkIsTheClimbToTheColonyPad(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        // The colony's level: a campaign level of the test server may be another dimension, with no pad to climb to.
        ServerLevel level = server.overworld();
        ColonySite.Placed colony = Colony.placed(server)
                .orElseThrow(() -> failure(helper, "the colony was not built when the server started"));
        int floor = colony.groundY() - MARK_BELOW_PAD;
        RoomCarver.carve(level, MARK_X - 3, MARK_X + 3, floor - 3, floor - 1, Z - 3, Z + 3, Blocks.STONE);
        RoomCarver.carve(level, MARK_X - 3, MARK_X + 3, floor, floor + 4, Z - 3, Z + 3, Blocks.AIR);
        Vec3 foot = new Vec3(MARK_X + 0.5, floor, Z + 0.5);
        MockPlayer pilot = MockPlayers.join(helper, "return-gauge-mark");
        pilot.teleportTo(level, foot, -90f, 0f);
        Arrival<PodEntity> arrived = new Arrival<>("the pod", "its chunk ticks");
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(foot), () -> {
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(foot);
            level.addFreshEntity(pod);
            if (!pilot.player().startRiding(pod)) {
                throw helper.assertionException("the pilot could not mount the pod");
            }
            arrived.set(pod);
        });
        int[] stage = {0};
        long[] since = {0};
        TestTicks.each(helper, () -> {
            if (!arrived.isPresent()) {
                return;
            }
            PodEntity pod = arrived.get();
            since[0]++;
            // A few ticks for the mark to be worked out and the pod to settle after each change.
            if (since[0] < ReturnGauge.REFRESH_TICKS + 2) {
                return;
            }
            since[0] = 0;
            switch (stage[0]) {
                case 0 -> {
                    expect(
                            helper,
                            ReturnGauge.mark(pod).isEmpty(),
                            "a pod with no return gauge has no mark, it has %s",
                            ReturnGauge.mark(pod));
                    fit(helper, pod, pilot, 1);
                }
                case 1 -> {
                    ReturnGauge.Mark mark = ReturnGauge.mark(pod)
                            .orElseThrow(() -> failure(helper, "a pod with a tier 1 return gauge has no mark"));
                    double blocks = colony.groundY() + 1 - pod.getY();
                    double expected = ReturnGauge.litresToClimb(pod, blocks).orElseThrow()
                            / PodStats.of(pod).tankLitres()
                            * PodTuning.DEFAULT.shell().fullFuel();
                    LOGGER.info("[return-gauge] synced mark {} for {} blocks to the pad, {} %", mark, blocks, expected);
                    expect(
                            helper,
                            mark.climbs() && Math.abs(mark.percent() - expected) < 0.01,
                            "the mark should be %.3f%% of the tank, the climb of %.0f blocks to the pad, it is %s",
                            expected,
                            blocks,
                            mark);
                    expect(helper, !mark.chimes(), "a tier 1 return gauge does not chime: %s", mark);
                    fit(helper, pod, pilot, 2);
                }
                case 2 -> {
                    ReturnGauge.Mark mark = ReturnGauge.mark(pod)
                            .orElseThrow(() -> failure(helper, "a pod with a tier 2 return gauge has no mark"));
                    expect(helper, mark.chimes(), "a tier 2 return gauge chimes: %s", mark);
                    helper.succeed();
                }
                default -> throw failure(helper, "no stage %d", stage[0]);
            }
            stage[0]++;
        });
    }

    /**
     * The by-hand rung (#1275): the first time a rider's pod runs low on fuel in a layer, one chat line names the cause
     * with the depth and what a climb of 100 m costs this pod, and says to turn back. It comes once per player: a
     * second low tank says nothing.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void theFirstLowTankInALayerSaysWhatTheClimbHomeCostsOnce(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        int floor = TestLayers.worldY(1, 100);
        RoomCarver.carve(level, MARK_X - 3, MARK_X + 3, floor - 3, floor - 1, Z - 3, Z + 3, Blocks.STONE);
        RoomCarver.carve(level, MARK_X - 3, MARK_X + 3, floor, floor + 4, Z - 3, Z + 3, Blocks.AIR);
        Vec3 foot = new Vec3(MARK_X + 0.5, floor, Z + 0.5);
        MockPlayer pilot = MockPlayers.join(helper, "return-gauge-hint");
        // A creative player is never told (as for the other one-time hints): the line is for a survival pilot.
        pilot.player().setGameMode(GameType.SURVIVAL);
        pilot.teleportTo(level, foot, -90f, 0f);
        Arrival<PodEntity> arrived = new Arrival<>("the pod", "its chunk ticks");
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(foot), () -> {
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(foot);
            level.addFreshEntity(pod);
            if (!pilot.player().startRiding(pod)) {
                throw helper.assertionException("the pilot could not mount the pod");
            }
            arrived.set(pod);
        });
        float low = PodTuning.DEFAULT.fuel().lowFuelPercent() - 1f;
        long[] since = {0};
        int[] stage = {0};
        TestTicks.each(helper, () -> {
            if (!arrived.isPresent()) {
                return;
            }
            PodEntity pod = arrived.get();
            since[0]++;
            if (since[0] < HINT_TICKS) {
                return;
            }
            since[0] = 0;
            List<String> lines = pilot.chatMessages().stream()
                    .map(ReturnGaugeTest::keyOf)
                    .filter(key -> key.startsWith(ClimbHomeHint.LINE))
                    .toList();
            switch (stage[0]) {
                case 0 -> {
                    expect(helper, lines.isEmpty(), "a full tank says nothing, it said %s", lines);
                    pod.setFuel(low);
                }
                case 1 -> {
                    expect(
                            helper,
                            lines.equals(List.of(ClimbHomeHint.LINE)),
                            "the first low tank in a layer says the climb line once, it said %s",
                            lines);
                    Component line = pilot.chatMessages().stream()
                            .filter(message -> keyOf(message).equals(ClimbHomeHint.LINE))
                            .findFirst()
                            .orElseThrow();
                    double per100 = ReturnGauge.litresToClimb(pod, ClimbHomeHint.PER_METRES)
                            .orElseThrow();
                    List<Object> args = List.of(((TranslatableContents) line.getContents()).getArgs());
                    expect(
                            helper,
                            args.equals(List.of(
                                    Depth.of(level, pod.getBlockY()),
                                    ClimbHomeHint.litres(per100),
                                    ClimbHomeHint.PER_METRES)),
                            "the line names the depth and the climb's litres for each 100 m, it has %s",
                            args);
                    pod.setFuel(PodTuning.DEFAULT.shell().fullFuel());
                }
                case 2 -> pod.setFuel(low);
                case 3 -> {
                    expect(helper, lines.size() == 1, "a second low tank says nothing more, the lines are %s", lines);
                    helper.succeed();
                }
                default -> throw failure(helper, "no stage %d", stage[0]);
            }
            stage[0]++;
        });
    }

    private static String keyOf(Component message) {
        return message.getContents() instanceof TranslatableContents contents ? contents.getKey() : "";
    }

    /**
     * The tier 2 chime (#1275) sounds once as the tank falls to a quarter over the mark, stays quiet while the tank
     * wavers about it, and sounds again only after the tank was back well clear of it. Tier 1 never chimes, nor does a
     * pod at the pad or one too heavy to climb.
     */
    @GameTest
    public void theChimeSoundsOnceNearTheMarkAndAgainOnlyAfterTheTankWasClear(GameTestHelper helper) {
        FuelTuning.Return tuning = FuelTuning.DEFAULT.returnGauge();
        ReturnGauge.Mark mark = new ReturnGauge.Mark(true, 20f, true, true);
        float near = 20f * (1f + tuning.chimeHeadroom());
        float clear = 20f * (1f + tuning.rearmHeadroom());
        expect(helper, !ReturnGauge.chimes(true, near + 0.1f, mark), "no chime above the headroom");
        expect(helper, ReturnGauge.chimes(true, near, mark), "a chime at a quarter over the mark");
        expect(helper, !ReturnGauge.chimes(false, near - 1f, mark), "no second chime while it is spent");
        expect(helper, !ReturnGauge.rearms(near + 1f, mark), "a tank a little over the line does not re-arm it");
        expect(helper, ReturnGauge.rearms(clear + 0.1f, mark), "a tank well clear of the mark re-arms it");
        expect(
                helper,
                !ReturnGauge.chimes(true, 1f, new ReturnGauge.Mark(true, 20f, true, false)),
                "a tier 1 gauge never chimes");
        expect(
                helper,
                !ReturnGauge.chimes(true, 0f, new ReturnGauge.Mark(true, 0f, true, true)),
                "a pod at the pad has no climb to chime for");
        expect(
                helper,
                !ReturnGauge.chimes(true, 0f, new ReturnGauge.Mark(true, 0f, false, true)),
                "a pod too heavy to climb is the OVERLOADED lamp's, not the chime's");
        helper.succeed();
    }

    /**
     * Fits a return gauge of {@code tier}, stamped for a charter the pilot founds the first time and that owns the pod.
     */
    private static void fit(GameTestHelper helper, PodEntity pod, MockPlayer pilot, int tier) {
        MinecraftServer server = helper.getLevel().getServer();
        CharterId charter = PodComponents.registration(pod)
                .map(PodComponents.Registration::owner)
                .orElseGet(() -> {
                    CharterId founded = TestCharters.found(helper, server, pilot.player());
                    PodComponents.register(pod, founded);
                    return founded;
                });
        PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.RETURN_GAUGE, tier, charter));
    }

    private static double litres(PodEntity pod) {
        return pod.fuel()
                / PodTuning.DEFAULT.shell().fullFuel()
                * PodStats.of(pod).tankLitres();
    }
}
