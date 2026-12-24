package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.JUMP;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.outpost.RatingTuning;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeals;
import io.github.pkeppeler.deepcharter.pod.PodWaterTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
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
import java.util.OptionalInt;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the pod under water (#2163). A pod and its seated pilot in a carved water room beside a dry
 * twin, driven through the same steps, measure what water changes: the fall, the drive, the rotor, the drill, the fuel,
 * the hull, the lights and the pilot's air; each rule is asserted against the twin. Then the cab's seals: a cab whose
 * hull is low leaks, and so does one deeper than its hull seals, and a leaking cab lets every rider's air run down at
 * the tuned share of open water's rate.
 */
public class PodUnderWaterTest {
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 600;
    private static final String SAMPLE = "deepcharter:campaign_sample";
    /** Layer 1 columns of the claim; one room every {@link #ROW} blocks of z. */
    private static final int X = 21640;

    private static final int Z = 27520;
    private static final int ROW = 24;
    /** The unbuilt depth's columns of the claim. */
    private static final int DEEP_X = 21776;
    /** Layer 3's columns of the claim, chunk columns of their own. */
    private static final int LAYER_3_X = 21704;
    /** The column of the room in the Quiet that warns of the flood below, inside layer 3's claim beside the other. */
    private static final int WARN_X = 21720;

    private static final int FLOOR = TestLayers.worldY(1, 60);
    /** How high over the floor a pod is let go, so its fall reaches a steady sink in water. */
    private static final int DROP = 6;
    /** Rows of stone under each floor: more than the drill bores in {@link #DRILL_TICKS}. */
    private static final int BED = 14;

    private static final int DRIVE_TICKS = 20;
    private static final int JUMP_TICKS = 20;
    private static final int DRILL_TICKS = 200;
    private static final double EPSILON = 1e-3;
    /**
     * Blocks the wet and dry drill may differ by in {@link #DRILL_TICKS}: half a slab. Measured 3.9 against 3.8 on
     * main; the slab timing makes the two differ by a fraction of a slab.
     */
    private static final double DRILL_MARGIN = 0.5;
    /** The fewest ticks the sealed-air check must see the wet pilot's head under water, of the run's 330. */
    private static final int SUBMERGED = 200;
    /** Block update flags that wake no neighbour: clients told, no shape update, so still water stays still. */
    private static final int STILL = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /** What one pod of the pair did, step by step. */
    private static final class Run {
        final PodEntity pod;
        final MockPlayer pilot;
        double fastestSink;
        float hullAfterLanding;
        double driven;
        double risen;
        double bored;
        float fuelSpent;
        int leastAir = Integer.MAX_VALUE;
        int submerged;
        boolean lit;

        Run(PodEntity pod, MockPlayer pilot) {
            this.pod = pod;
            this.pilot = pilot;
        }

        String facts(String name) {
            return ("%s: fastest sink %.3f b/t, hull after the drop %.1f, drove %.3f in %s ticks, rose %.3f in %s ticks,"
                            + " bored %.1f blocks in %s ticks, fuel spent %.3f%%, least air %s of %s, health %.1f,"
                            + " light block %s")
                    .formatted(
                            name,
                            fastestSink,
                            hullAfterLanding,
                            driven,
                            DRIVE_TICKS,
                            risen,
                            JUMP_TICKS,
                            bored,
                            DRILL_TICKS,
                            fuelSpent,
                            leastAir,
                            pilot.player().getMaxAirSupply(),
                            pilot.player().getHealth(),
                            lit);
        }
    }

    /**
     * The measure (#2163): a wet pod and a dry twin, each with a lights part and a seated pilot, dropped {@link #DROP}
     * blocks onto a stone bed, then driven, flown and drilled through the same steps. Water caps the sink under the
     * hard-landing speed, keeps 60% of the drive and drags the rotor's climb a little; the drill keeps its pace (the
     * slower sink into each slab costs less than one), the fuel burns the same, the lights burn and the sealed cab
     * keeps the pilot's air full.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodInWaterAgainstADryTwin(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        List<Integer> rows = List.of(Z, Z + ROW);
        List<MockPlayer> pilots = new ArrayList<>();
        for (int z : rows) {
            MockPlayer pilot = MockPlayers.join(helper, "water-pilot-" + z);
            pilot.teleportTo(level, new Vec3(X + 0.5, FLOOR + DROP, z + 0.5), 0f, 0f);
            pilots.add(pilot);
        }
        CharterId charter =
                TestCharters.found(helper, level.getServer(), pilots.getFirst().player());
        Run[] runs = new Run[2];
        List<BlockPos> corners = new ArrayList<>();
        rows.forEach(z -> corners.addAll(corners(X, z, FLOOR)));
        FarChunks.awaitAllEntityTicking(helper, level, corners, () -> {
            for (int i = 0; i < 2; i++) {
                int z = rows.get(i);
                room(level, X, z, FLOOR, i == 0 ? Blocks.WATER : Blocks.AIR);
                PodEntity pod =
                        seat(helper, level, PodRegistry.POD, new Vec3(X + 0.5, FLOOR + DROP, z + 0.5), pilots.get(i));
                PodComponents.register(pod, charter);
                PodComponents.install(pod, ComponentItems.mint(level.getServer(), ComponentTrack.LIGHTS, 2, charter));
                runs[i] = new Run(pod, pilots.get(i));
            }
        });
        drive(helper, runs);
    }

    /** Both runs through the steps at once, from the tick both are seated. Call from the test method. */
    private static void drive(GameTestHelper helper, Run[] runs) {
        long[] start = {-1};
        float[] fuel = new float[2];
        Vec3[] mark = new Vec3[2];
        int land = 40;
        int jumpAt = land + DRIVE_TICKS + 10;
        int drillAt = jumpAt + JUMP_TICKS + 40;
        int end = drillAt + DRILL_TICKS;
        TestTicks.each(helper, () -> {
            Run wet = runs[0];
            Run dry = runs[1];
            if (wet == null || dry == null) {
                return;
            }
            List<Run> both = List.of(wet, dry);
            if (start[0] < 0) {
                start[0] = helper.getTick();
                fuel[0] = wet.pod.fuel();
                fuel[1] = dry.pod.fuel();
            }
            long t = helper.getTick() - start[0];
            for (int i = 0; i < 2; i++) {
                Run run = both.get(i);
                run.fastestSink = Math.max(run.fastestSink, -run.pod.getDeltaMovement().y);
                run.leastAir = Math.min(run.leastAir, run.pilot.player().getAirSupply());
                run.submerged += run.pilot.player().isUnderWater() ? 1 : 0;
                if (t == land) {
                    // At rest on the floor, the whole box in the room's fill: no bore cell is open yet.
                    run.lit = lightInColumn(run.pod);
                    run.hullAfterLanding = run.pod.hull();
                    mark[i] = run.pod.position();
                    run.pilot.setInput(FORWARD);
                } else if (t == land + DRIVE_TICKS) {
                    run.driven = run.pod.position().subtract(mark[i]).horizontalDistance();
                    run.pilot.releaseInput();
                } else if (t == jumpAt) {
                    mark[i] = run.pod.position();
                    run.pilot.setInput(JUMP);
                } else if (t == jumpAt + JUMP_TICKS) {
                    run.risen = run.pod.getY() - mark[i].y;
                    run.pilot.releaseInput();
                } else if (t == drillAt) {
                    mark[i] = run.pod.position();
                    run.pilot.setInput(SPRINT);
                } else if (t == end) {
                    run.bored = mark[i].y - run.pod.getY();
                    run.fuelSpent = fuel[i] - run.pod.fuel();
                    run.pilot.releaseInput();
                }
            }
            if (t < end) {
                return;
            }
            DeepCharter.LOGGER.info("[pod-water] {}", wet.facts("wet"));
            DeepCharter.LOGGER.info("[pod-water] {}", dry.facts("dry"));
            PodWaterTuning water = PodWaterTuning.DEFAULT;
            expect(
                    helper,
                    Math.abs(wet.fastestSink - dry.fastestSink) < EPSILON,
                    "water adds no buoyancy and no drag to the fall, the wet pod sank at most %s and the dry one %s",
                    wet.fastestSink,
                    dry.fastestSink);
            expect(
                    helper,
                    wet.hullAfterLanding == wet.pod.maxHull() && dry.hullAfterLanding < dry.pod.maxHull(),
                    "a drop into water never lands hard, as vanilla clears a fall in water: the wet pod's hull is %s,"
                            + " the dry one's %s",
                    wet.hullAfterLanding,
                    dry.hullAfterLanding);
            expect(
                    helper,
                    dry.driven > 0 && Math.abs(wet.driven - dry.driven * water.driveShare()) < 0.05,
                    "in water the drive keeps %s of its distance, it drove %s against %s",
                    water.driveShare(),
                    wet.driven,
                    dry.driven);
            expect(
                    helper,
                    dry.risen > 0 && Math.abs(wet.risen - dry.risen) < EPSILON,
                    "the rotor climbs in water as in air, it rose %s against %s",
                    wet.risen,
                    dry.risen);
            expect(
                    helper,
                    dry.bored >= 2 && Math.abs(wet.bored - dry.bored) <= DRILL_MARGIN,
                    "the drill bores as deep under water, within %s block, it bored %s against %s",
                    DRILL_MARGIN,
                    wet.bored,
                    dry.bored);
            expect(
                    helper,
                    Math.abs(wet.fuelSpent - dry.fuelSpent) < 0.1f,
                    "water changes no fuel burn, the wet pod spent %s against %s",
                    wet.fuelSpent,
                    dry.fuelSpent);
            expect(
                    helper,
                    wet.lit && dry.lit,
                    "the lights burn under water as in air, wet %s dry %s",
                    wet.lit,
                    dry.lit);
            expect(
                    helper,
                    wet.pilot.player().isUnderWater()
                            && wet.submerged > SUBMERGED
                            && wet.leastAir >= wet.pilot.player().getMaxAirSupply() - 1
                            && wet.pilot.player().getHealth()
                                    == wet.pilot.player().getMaxHealth(),
                    "a sealed cab keeps a submerged pilot's air full over more than %s ticks under water, its least was"
                            + " %s in %s ticks",
                    SUBMERGED,
                    wet.leastAir,
                    wet.submerged);
            for (Run run : both) {
                run.pilot.leave();
                run.pod.discard();
            }
            helper.succeed();
        });
    }

    /**
     * A hull under the leak share leaks the cab at any depth: every rider whose head is under water loses air at the
     * tuned share of open water's rate, the crew seat's as well as the pilot's, and each is told once why and what
     * fixes it.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aLowHullLeaksTheCabAndEveryRidersAirRunsDown(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        int z = Z + 2 * ROW;
        Vec3 at = new Vec3(X + 0.5, FLOOR, z + 0.5);
        MockPlayer pilot = MockPlayers.join(helper, "leak-pilot");
        MockPlayer crew = MockPlayers.join(helper, "leak-crew");
        pilot.teleportTo(level, at, 0f, 0f);
        crew.teleportTo(level, at, 0f, 0f);
        PodEntity[] seated = new PodEntity[1];
        FarChunks.awaitAllEntityTicking(helper, level, corners(X, z, FLOOR), () -> {
            room(level, X, z, FLOOR, Blocks.WATER);
            PodEntity pod = seat(helper, level, PodRegistry.PROSPECTOR, at, pilot);
            crew.player().setGameMode(GameType.SURVIVAL);
            if (!crew.player().startRiding(pod)) {
                throw failure(helper, "the crew could not board the pod");
            }
            float share = PodWaterTuning.DEFAULT.leakHullShare();
            pod.setHull(pod.maxHull() * share);
            expect(
                    helper,
                    PodSeals.leak(pod) == PodSeals.Leak.SEALED,
                    "a hull at the share holds, got %s",
                    PodSeals.leak(pod));
            pod.setHull(pod.maxHull() * share - 1f);
            expect(
                    helper,
                    PodSeals.leak(pod) == PodSeals.Leak.HULL,
                    "a hull under the share leaks, got %s",
                    PodSeals.leak(pod));
            seated[0] = pod;
        });
        expectAirFalls(helper, seated, List.of(pilot, crew), "deepcharter.pod.first_leak_hull");
    }

    /**
     * The cab's two sounds (#2171): a leak's start and the air line turning red each play once to every rider and to no
     * one else, not again when the pod bobs (dry, then wet again within the quiet time), and again after a longer dry
     * spell.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void theLeakAndTheRedAirLineEachCueTheRidersOnce(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        int z = Z + 4 * ROW;
        Vec3 at = new Vec3(X + 0.5, FLOOR, z + 0.5);
        MockPlayer pilot = MockPlayers.join(helper, "cue-pilot");
        MockPlayer crew = MockPlayers.join(helper, "cue-crew");
        MockPlayer outsider = MockPlayers.join(helper, "cue-outsider");
        pilot.teleportTo(level, at, 0f, 0f);
        crew.teleportTo(level, at, 0f, 0f);
        outsider.teleportTo(level, at.add(3, 0, 0), 0f, 0f);
        PodEntity[] seated = new PodEntity[1];
        FarChunks.awaitAllEntityTicking(helper, level, corners(X, z, FLOOR), () -> {
            room(level, X, z, FLOOR, Blocks.WATER);
            outsider.player().setGameMode(GameType.CREATIVE);
            PodEntity pod = seat(helper, level, PodRegistry.PROSPECTOR, at, pilot);
            crew.player().setGameMode(GameType.SURVIVAL);
            if (!crew.player().startRiding(pod)) {
                throw failure(helper, "the crew could not board the pod");
            }
            flood(pod);
            seated[0] = pod;
        });
        List<MockPlayer> riders = List.of(pilot, crew);
        Identifier leak = DeepSound.POD_CAB_LEAK.event().location();
        Identifier low = DeepSound.POD_AIR_LOW.event().location();
        int settle = 10;
        int rearm = PodWaterTuning.DEFAULT.cueQuietSeconds() * 20 + 10;
        // The most air at which the line is red: the urgent seconds at the leak's rate.
        int red = (int) (PodWaterTuning.DEFAULT.urgentAirSeconds() * 20 * PodWaterTuning.DEFAULT.leakAirShare());
        int[] step = {0};
        long[] since = {-1};
        TestTicks.each(helper, () -> {
            PodEntity pod = seated[0];
            if (pod == null
                    || (since[0] < 0
                            && !riders.stream().allMatch(rider -> rider.player().isUnderWater()))) {
                return;
            }
            if (since[0] < 0) {
                since[0] = helper.getTick();
            }
            if (helper.getTick() - since[0] < (step[0] == 5 ? rearm : settle)) {
                return;
            }
            since[0] = helper.getTick();
            switch (step[0]++) {
                case 0 -> {
                    expectCues(helper, riders, leak, 1, low, 0, "at the leak's start");
                    pod.setHull(pod.maxHull());
                }
                case 1 -> flood(pod);
                case 2 -> {
                    expectCues(helper, riders, leak, 1, low, 0, "after a bob");
                    pilot.player().setAirSupply(red);
                }
                case 3 -> {
                    expectCues(helper, List.of(pilot), leak, 1, low, 1, "once the pilot's air line is red");
                    expectCues(helper, List.of(crew), leak, 1, low, 0, "while only the pilot's air line is red");
                    crew.player().setAirSupply(red);
                }
                case 4 -> {
                    expectCues(helper, riders, leak, 1, low, 1, "once both air lines are red");
                    // Sealed: the cab fills the riders' air, and both cues' quiet time runs.
                    pod.setHull(pod.maxHull());
                }
                case 5 -> {
                    flood(pod);
                    riders.forEach(rider -> rider.player().setAirSupply(red));
                }
                default -> {
                    expectCues(helper, riders, leak, 2, low, 2, "after a long dry spell");
                    expect(
                            helper,
                            !outsider.soundsHeard().contains(leak)
                                    && !outsider.soundsHeard().contains(low)
                                    && !outsider.soundsInTheWorld().contains(leak)
                                    && !outsider.soundsInTheWorld().contains(low),
                            "no one outside the cab is sent its cues, the outsider heard %s and %s in the world",
                            outsider.soundsHeard(),
                            outsider.soundsInTheWorld());
                    riders.forEach(MockPlayer::leave);
                    outsider.leave();
                    pod.discard();
                    helper.succeed();
                }
            }
        });
    }

    private static void flood(PodEntity pod) {
        pod.setHull(pod.maxHull() * PodWaterTuning.DEFAULT.leakHullShare() - 1f);
    }

    private static void expectCues(
            GameTestHelper helper,
            List<MockPlayer> riders,
            Identifier leak,
            int leaks,
            Identifier low,
            int lows,
            String when) {
        for (MockPlayer rider : riders) {
            long leakHeard = rider.soundsHeard().stream().filter(leak::equals).count();
            long lowHeard = rider.soundsHeard().stream().filter(low::equals).count();
            expect(
                    helper,
                    leakHeard == leaks && lowHeard == lows,
                    "%s, %s should have heard %s leak and %s air cues, heard %s and %s",
                    when,
                    rider.player().getScoreboardName(),
                    leaks,
                    lows,
                    leakHeard,
                    lowHeard);
        }
    }

    /**
     * The unbuilt depth asks the highest pressure, past every hull a shipped chassis can fit: the cab leaks there, the
     * depth named as its cause, and no fix a Prospector fits seals it. Where the depth asks pressure 3, the next a
     * layer asks, the stock hull leaks and tier 3 is the fix; fitted, tier 3 seals that and still leaks here, so the
     * air runs down. No power is needed, and a rider told of a hull leak is still told of the depth's.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aCabDeeperThanItsSealsLeaksAndABetterHullSealsDeeper(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        int floor = CampaignBands.UNBUILT.minY() + LayerTuning.DEFAULT.crustThickness() + 2 * BED;
        Vec3 at = new Vec3(DEEP_X + 0.5, floor, Z + 0.5);
        MockPlayer pilot = MockPlayers.join(helper, "deep-pilot");
        pilot.teleportTo(level, at, 0f, 0f);
        CharterId charter = TestCharters.found(helper, level.getServer(), pilot.player());
        PodEntity[] seated = new PodEntity[1];
        FarChunks.awaitAllEntityTicking(helper, level, corners(DEEP_X, Z, floor), () -> {
            room(level, DEEP_X, Z, floor, Blocks.WATER);
            PodEntity pod = seat(helper, level, PodRegistry.PROSPECTOR, at, pilot);
            PodComponents.register(pod, charter);
            int top = RatingTuning.DEFAULT.maxLevel();
            int layerFour = PodWaterTuning.DEFAULT.seal(3);
            expect(
                    helper,
                    PodSeals.pressureAt(pod) == top && PodSeals.seal(pod) == PodWaterTuning.DEFAULT.seal(0),
                    "the unbuilt depth asks pressure %s of a stock hull sealing %s, it asks %s of %s",
                    top,
                    PodWaterTuning.DEFAULT.seal(0),
                    PodSeals.pressureAt(pod),
                    PodSeals.seal(pod));
            expect(
                    helper,
                    PodSeals.leak(pod) == PodSeals.Leak.DEPTH
                            && PodSeals.fittableTierSealing(pod, top).isEmpty(),
                    "the cab leaks for the depth, and no hull a Prospector fits seals it: got %s and %s",
                    PodSeals.leak(pod),
                    PodSeals.fittableTierSealing(pod, top));
            expect(
                    helper,
                    PodSeals.leakAt(pod, layerFour) == PodSeals.Leak.DEPTH
                            && PodSeals.fittableTierSealing(pod, layerFour).equals(OptionalInt.of(3)),
                    "a stock hull leaks at pressure %s, and tier 3 is the fix a Prospector fits: got %s and %s",
                    layerFour,
                    PodSeals.leakAt(pod, layerFour),
                    PodSeals.fittableTierSealing(pod, layerFour));
            PodComponents.install(pod, ComponentItems.mint(level.getServer(), ComponentTrack.HULL, 3, charter));
            pod.setHull(pod.maxHull());
            expect(
                    helper,
                    PodSeals.leakAt(pod, layerFour) == PodSeals.Leak.SEALED
                            && PodSeals.leak(pod) == PodSeals.Leak.DEPTH,
                    "the tier 3 hull seals pressure %s and still leaks at the unbuilt depth's %s: got %s and %s",
                    layerFour,
                    top,
                    PodSeals.leakAt(pod, layerFour),
                    PodSeals.leak(pod));
            // A rider already told of a hull leak is still told of the depth's: each cause has its own mark.
            ReadMarks.mark(pilot.player(), PodSeals.FIRST_HULL_LEAK_MARK);
            pod.setStranded(true);
            seated[0] = pod;
        });
        expectAirFalls(helper, seated, List.of(pilot), "deepcharter.pod.first_leak_depth");
    }

    /**
     * Layer 3 asks pressure 2, what the stock hull seals: a stock Mole's cab there holds, and its submerged pilot's air
     * stays full. This pins the seal as holding its own level, not only the levels below it.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aStockCabSealsLayerThreesPressure(GameTestHelper helper) {
        int layer = 3;
        ServerLevel level = TestLayers.level(helper, layer);
        int floor = TestLayers.worldY(layer, 60);
        Vec3 at = new Vec3(LAYER_3_X + 0.5, floor, Z + 0.5);
        MockPlayer pilot = MockPlayers.join(helper, "layer-3-pilot");
        pilot.teleportTo(level, at, 0f, 0f);
        PodEntity[] seated = new PodEntity[1];
        FarChunks.awaitAllEntityTicking(helper, level, corners(LAYER_3_X, Z, floor), () -> {
            room(level, LAYER_3_X, Z, floor, Blocks.WATER);
            PodEntity pod = seat(helper, level, PodRegistry.POD, at, pilot);
            expect(
                    helper,
                    PodSeals.pressureAt(pod) == PodSeals.seal(pod) && PodSeals.leak(pod) == PodSeals.Leak.SEALED,
                    "layer 3 asks the stock hull's own pressure and its cab holds: it asks %s of %s, %s",
                    PodSeals.pressureAt(pod),
                    PodSeals.seal(pod),
                    PodSeals.leak(pod));
            seated[0] = pod;
        });
        int[] under = {0};
        TestTicks.each(helper, () -> {
            PodEntity pod = seated[0];
            if (pod == null || !pilot.player().isUnderWater()) {
                return;
            }
            under[0]++;
            int air = pilot.player().getAirSupply();
            expect(
                    helper,
                    air >= pilot.player().getMaxAirSupply() - 1,
                    "a sealed cab in layer 3 keeps the pilot's air full, it is %s after %s ticks under water",
                    air,
                    under[0]);
            if (under[0] >= SUBMERGED) {
                pilot.leave();
                pod.discard();
                helper.succeed();
            }
        });
    }

    /**
     * Before the flooded layer, its warning (#2162): a rider whose pod reaches the Quiet, the floor zone over the
     * Drowned Deep, and whose cab would leak under its water is told once, in chat, which hull tier seals it. A rider
     * whose hull already seals it is told nothing.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void theQuietWarnsOfTheFloodBelowAndTheHullThatSealsIt(GameTestHelper helper) {
        int layer = 3;
        ServerLevel level = TestLayers.level(helper, layer);
        int floor = TestLayers.worldY(layer, 30);
        Vec3 stockAt = new Vec3(WARN_X - 2 + 0.5, floor, Z + 0.5);
        Vec3 sealedAt = new Vec3(WARN_X + 2 + 0.5, floor, Z + 0.5);
        MockPlayer stockPilot = MockPlayers.join(helper, "quiet-stock-pilot");
        stockPilot.teleportTo(level, stockAt, 0f, 0f);
        MockPlayer sealedPilot = MockPlayers.join(helper, "quiet-sealed-pilot");
        sealedPilot.teleportTo(level, sealedAt, 0f, 0f);
        CharterId charter = TestCharters.found(helper, level.getServer(), sealedPilot.player());
        PodEntity[] pods = new PodEntity[2];
        long[] since = {-1};
        FarChunks.awaitAllEntityTicking(helper, level, corners(WARN_X, Z, floor), () -> {
            room(level, WARN_X, Z, floor, Blocks.AIR);
            pods[0] = seat(helper, level, PodRegistry.PROSPECTOR, stockAt, stockPilot);
            pods[1] = seat(helper, level, PodRegistry.PROSPECTOR, sealedAt, sealedPilot);
            PodComponents.register(pods[1], charter);
            PodComponents.install(pods[1], ComponentItems.mint(level.getServer(), ComponentTrack.HULL, 3, charter));
            since[0] = helper.getTick();
        });
        TestTicks.each(helper, () -> {
            if (since[0] < 0 || helper.getTick() - since[0] < 3 * 20 + 1) {
                return;
            }
            List<String> stock = keys(stockPilot);
            expect(
                    helper,
                    stock.stream()
                                    .filter("deepcharter.pod.flooded_below"::equals)
                                    .count()
                            == 1,
                    "a stock Prospector's pilot in the Quiet should be told once of the flood below, got %s",
                    stock);
            expect(
                    helper,
                    !keys(sealedPilot).contains("deepcharter.pod.flooded_below"),
                    "a pilot whose tier 3 hull seals the flood below was warned of it: %s",
                    keys(sealedPilot));
            stockPilot.leave();
            sealedPilot.leave();
            pods[0].discard();
            pods[1].discard();
            helper.succeed();
        });
    }

    /** The translation keys of every chat line {@code rider} was sent. */
    private static List<String> keys(MockPlayer rider) {
        return rider.chatMessages().stream()
                .map(message -> message.getContents() instanceof TranslatableContents contents ? contents.getKey() : "")
                .toList();
    }

    /** The seal table is refused when it is short, when a better hull seals less, or when the top stops short. */
    @GameTest
    public void aSealTableThatIsShortFallsOrStopsShortIsRefused(GameTestHelper helper) {
        int top = RatingTuning.DEFAULT.maxLevel();
        List<List<Integer>> bad = List.of(
                List.of(2, 2, 3, 3, 4, top),
                List.of(2, 2, 3, 2, 4, 4, top),
                List.of(2, 2, 2, 3, 3, 4, top - 1),
                List.of(-1, 2, 2, 3, 3, 4, top));
        for (List<Integer> table : bad) {
            try {
                new PodWaterTuning(table, 0.25f, 0.5f, 0.6f, 10, 10);
                throw failure(helper, "the seal table %s should be refused", table);
            } catch (IllegalArgumentException expected) {
                // Refused, as it should be.
            }
        }
        try {
            PodWaterTuning.DEFAULT.tierSealing(top + 1);
            throw failure(helper, "a pressure past every seal should be refused");
        } catch (IllegalArgumentException expected) {
            // No tier seals it, and none is named.
        }
        helper.succeed();
    }

    /**
     * Once the pod is seated and every rider's head is under water, checks a leak's rate on each over two seconds, and
     * the one chat line. Call from the test method.
     */
    private static void expectAirFalls(
            GameTestHelper helper, PodEntity[] seated, List<MockPlayer> riders, String firstLine) {
        int ticks = 40;
        int[] start = new int[riders.size()];
        long[] from = {-1};
        TestTicks.each(helper, () -> {
            PodEntity pod = seated[0];
            if (pod == null) {
                return;
            }
            if (from[0] < 0) {
                if (riders.stream().allMatch(rider -> rider.player().isUnderWater())) {
                    from[0] = helper.getTick();
                    for (int i = 0; i < riders.size(); i++) {
                        start[i] = riders.get(i).player().getAirSupply();
                    }
                }
                return;
            }
            if (helper.getTick() - from[0] < ticks) {
                return;
            }
            double expected = ticks * PodWaterTuning.DEFAULT.leakAirShare();
            for (int i = 0; i < riders.size(); i++) {
                MockPlayer rider = riders.get(i);
                int lost = start[i] - rider.player().getAirSupply();
                expect(
                        helper,
                        Math.abs(lost - expected) <= 1,
                        "%s should lose %s air in %s ticks of a leaking cab, lost %s",
                        rider.player().getScoreboardName(),
                        expected,
                        ticks,
                        lost);
                long told = rider.chatMessages().stream()
                        .filter(message -> message.getContents() instanceof TranslatableContents contents
                                && contents.getKey().equals(firstLine))
                        .count();
                expect(
                        helper,
                        told == 1,
                        "%s should be told once why the cab leaks, got %s",
                        rider.player().getScoreboardName(),
                        told);
            }
            for (MockPlayer rider : riders) {
                rider.leave();
            }
            pod.discard();
            helper.succeed();
        });
    }

    /**
     * A sealed room at column {@code x}, row {@code z}: a stone bed {@link #BED} deep under {@code floor}, and {@code
     * fill} above, long to the south (the way a pod faces at yaw 0) so the drive never meets the wall.
     */
    private static void room(ServerLevel level, int x, int z, int floor, Block fill) {
        RoomCarver.carve(level, x - 4, x + 4, floor - BED, floor - 1, z - 4, z + 12, Blocks.STONE);
        RoomCarver.carve(level, x - 4, x + 4, floor, floor + DROP + 4, z - 4, z + 12, fill);
    }

    /** The corners of {@link #room}'s floor: every chunk a pod in it can reach. */
    private static List<BlockPos> corners(int x, int z, int floor) {
        return List.of(
                new BlockPos(x - 4, floor, z - 4),
                new BlockPos(x + 4, floor, z - 4),
                new BlockPos(x - 4, floor, z + 12),
                new BlockPos(x + 4, floor, z + 12));
    }

    /** A pod of {@code type} at {@code at} with {@code pilot} seated in survival mode. */
    private static PodEntity seat(
            GameTestHelper helper, ServerLevel level, EntityType<PodEntity> type, Vec3 at, MockPlayer pilot) {
        PodEntity pod = TestEntities.create(type, level);
        pod.setPos(at);
        level.addFreshEntity(pod);
        pilot.player().setGameMode(GameType.SURVIVAL);
        if (!pilot.player().startRiding(pod)) {
            throw failure(helper, "the pilot could not board the pod");
        }
        return pod;
    }

    /**
     * A pod's light under water wakes no water (#2163): a lit pod moved slab by slab through a flooded room, past air
     * pockets two cells from its column, leaves a waterlogged light in each cell it holds and puts a still source back
     * in each cell it leaves. No pocket floods, and once the pod is gone the room holds as many water cells as before.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aLightUnderWaterIsWaterloggedAndWakesNoWater(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        int z = Z + 3 * ROW;
        int lightY = FLOOR + 1;
        int steps = 4;
        MockPlayer owner = MockPlayers.join(helper, "water-light");
        owner.teleportTo(level, new Vec3(X + 0.5, FLOOR, z + 0.5), 0f, 0f);
        CharterId charter = TestCharters.found(helper, level.getServer(), owner.player());
        PodEntity[] made = new PodEntity[1];
        int[] waterBefore = new int[1];
        long[] carved = {-1};
        FarChunks.awaitAllEntityTicking(helper, level, corners(X, z, FLOOR), () -> {
            room(level, X, z, FLOOR, Blocks.WATER);
            carved[0] = helper.getTick();
        });
        long[] start = {-1};
        int stepTicks = 10;
        int settle = 40;
        // The carve schedules a fluid tick for each source it places: let them run out before the pockets are cut.
        int fillSettles = 20;
        TestTicks.each(helper, () -> {
            if (carved[0] < 0 || helper.getTick() - carved[0] < fillSettles) {
                return;
            }
            if (made[0] == null) {
                for (int dz = 0; dz <= steps; dz++) {
                    for (int y = lightY; y <= lightY + 1; y++) {
                        // Two cells out: the water between is a source beside air, which a wake would send flowing.
                        // Cut without waking it.
                        level.setBlock(new BlockPos(X + 2, y, z + dz), Blocks.AIR.defaultBlockState(), STILL);
                        level.setBlock(new BlockPos(X - 2, y, z + dz), Blocks.AIR.defaultBlockState(), STILL);
                    }
                }
                waterBefore[0] = waterCells(level, z);
                PodEntity pod = TestEntities.create(PodRegistry.POD, level);
                pod.setPos(new Vec3(X + 0.5, FLOOR, z + 0.5));
                level.addFreshEntity(pod);
                PodComponents.register(pod, charter);
                PodComponents.install(pod, ComponentItems.mint(level.getServer(), ComponentTrack.LIGHTS, 2, charter));
                made[0] = pod;
                start[0] = helper.getTick();
                return;
            }
            PodEntity pod = made[0];
            long t = helper.getTick() - start[0];
            if (t > 0 && t % stepTicks == 0 && t <= (long) steps * stepTicks) {
                BlockPos held = new BlockPos(X, lightY, pod.getBlockZ());
                BlockState light = level.getBlockState(held);
                expect(
                        helper,
                        light.is(Blocks.LIGHT) && light.getValue(LightBlock.WATERLOGGED),
                        "the pod's light under water is a waterlogged light block, at %s it is %s",
                        held,
                        light);
                if (t < (long) steps * stepTicks) {
                    pod.setPos(pod.getX(), pod.getY(), pod.getZ() + 1);
                } else {
                    pod.discard();
                }
            }
            if (t < (long) steps * stepTicks + settle) {
                return;
            }
            for (int dz = 0; dz <= steps; dz++) {
                BlockPos cell = new BlockPos(X, lightY, z + dz);
                BlockState left = level.getBlockState(cell);
                expect(
                        helper,
                        left.is(Blocks.WATER) && left.getFluidState().isSource(),
                        "a cell the light left is a still water source again, %s is %s",
                        cell,
                        left);
                for (int y = lightY; y <= lightY + 1; y++) {
                    for (int x : new int[] {X - 2, X + 2}) {
                        BlockPos pocket = new BlockPos(x, y, z + dz);
                        expect(
                                helper,
                                level.getBlockState(pocket).isAir(),
                                "the air pocket at %s stays dry, it holds %s",
                                pocket,
                                level.getBlockState(pocket));
                    }
                }
            }
            int waterAfter = waterCells(level, z);
            expect(
                    helper,
                    waterAfter == waterBefore[0],
                    "the room holds %s water cells after the pod, as before, it holds %s",
                    waterBefore[0],
                    waterAfter);
            owner.leave();
            helper.succeed();
        });
    }

    /** The water blocks in {@link #room}'s fill at row {@code z}. */
    private static int waterCells(ServerLevel level, int z) {
        int count = 0;
        for (BlockPos pos : BlockPos.betweenClosed(
                new BlockPos(X - 4, FLOOR, z - 4), new BlockPos(X + 4, FLOOR + DROP + 4, z + 12))) {
            if (level.getBlockState(pos).is(Blocks.WATER)) {
                count++;
            }
        }
        return count;
    }

    /** Whether a light block stands in the pod's own column, inside its box. */
    private static boolean lightInColumn(PodEntity pod) {
        int low = (int) Math.floor(pod.getBoundingBox().minY);
        int high = (int) Math.floor(pod.getBoundingBox().maxY);
        for (int y = low; y <= high; y++) {
            if (pod.level()
                    .getBlockState(new BlockPos(pod.getBlockX(), y, pod.getBlockZ()))
                    .is(Blocks.LIGHT)) {
                return true;
            }
        }
        return false;
    }
}
