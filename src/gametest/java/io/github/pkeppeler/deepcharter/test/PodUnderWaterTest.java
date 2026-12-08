package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.JUMP;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.outpost.RatingTuning;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeals;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.pod.PodWaterTuning;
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
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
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

    private static final int FLOOR = TestLayers.worldY(1, 60);
    /** How high over the floor a pod is let go, so its fall reaches a steady sink in water. */
    private static final int DROP = 6;
    /** Rows of stone under each floor: more than the drill bores in {@link #DRILL_TICKS}. */
    private static final int BED = 14;

    private static final int DRIVE_TICKS = 20;
    private static final int JUMP_TICKS = 20;
    private static final int DRILL_TICKS = 200;
    private static final double EPSILON = 1e-3;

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
            double sinkCap = PodTuning.DEFAULT.movement().gravity() * water.verticalDrag() / (1 - water.verticalDrag());
            expect(
                    helper,
                    wet.fastestSink <= sinkCap + EPSILON && dry.fastestSink > sinkCap,
                    "water caps the sink at %s, the wet pod sank at most %s and the dry one %s",
                    sinkCap,
                    wet.fastestSink,
                    dry.fastestSink);
            expect(
                    helper,
                    wet.fastestSink < PodTuning.DEFAULT.movement().hardLandingSpeed()
                            && wet.hullAfterLanding == wet.pod.maxHull(),
                    "a drop into water never lands hard, the wet pod's hull is %s",
                    wet.hullAfterLanding);
            expect(
                    helper,
                    dry.driven > 0 && Math.abs(wet.driven - dry.driven * water.driveShare()) < 0.05,
                    "in water the drive keeps %s of its distance, it drove %s against %s",
                    water.driveShare(),
                    wet.driven,
                    dry.driven);
            expect(
                    helper,
                    wet.risen > 0 && wet.risen < dry.risen,
                    "the rotor climbs in water, slower: it rose %s against %s",
                    wet.risen,
                    dry.risen);
            expect(
                    helper,
                    dry.bored >= 2 && wet.bored > dry.bored - 1,
                    "the drill keeps its pace under water, within the slower sink into one slab: it bored %s against %s",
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
                            && wet.leastAir >= wet.pilot.player().getMaxAirSupply() - 1
                            && wet.pilot.player().getHealth()
                                    == wet.pilot.player().getMaxHealth(),
                    "a sealed cab keeps a submerged pilot's air full, its least was %s",
                    wet.leastAir);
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
     * The unbuilt depth asks the highest pressure, past every hull a shipped chassis can fit: the cab leaks there, the
     * depth named as its cause, and the line's fix is the hull tier that seals it. A fitted hull raises what the seals
     * hold; no power is needed.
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
                            && PodSeals.tierSealingHere(pod) == ComponentTrack.HULL.maxTier(),
                    "the cab leaks for the depth and the top hull seals it, got %s and tier %s",
                    PodSeals.leak(pod),
                    PodSeals.tierSealingHere(pod));
            PodComponents.install(pod, ComponentItems.mint(level.getServer(), ComponentTrack.HULL, 3, charter));
            pod.setHull(pod.maxHull());
            expect(
                    helper,
                    PodSeals.seal(pod) == PodWaterTuning.DEFAULT.seal(3)
                            && PodSeals.seal(pod) > PodWaterTuning.DEFAULT.seal(0),
                    "a Prospector's hull tier 3 seals %s, more than the stock hull, it seals %s",
                    PodWaterTuning.DEFAULT.seal(3),
                    PodSeals.seal(pod));
            pod.setStranded(true);
            seated[0] = pod;
        });
        expectAirFalls(helper, seated, List.of(pilot), "deepcharter.pod.first_leak_depth");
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
