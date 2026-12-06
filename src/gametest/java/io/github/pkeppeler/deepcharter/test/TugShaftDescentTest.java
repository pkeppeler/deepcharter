package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.BreachEvents;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.pod.HardLanding;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Findings;
import io.github.pkeppeler.deepcharter.test.support.LogCapture;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for #1956: on the friends server a rescue tug going down a Mole-dug shaft was said to clip into the
 * wall, and was lost to one hard landing. Each case drives a pod down a vertical bore of a Mole's footprint (two blocks
 * square, so a tug has slack on every side) and checks, at the end of every tick, that the pod's box overlaps no block
 * of the bore and that it never sinks faster than {@link HardLanding#freeFallSpeed} gives for the height it has fallen
 * since it was last at rest, and at each landing that the hull it lost is no more than that speed costs. Two cases lose
 * a crewed tug the way the friends' two tugs were lost and read the wreck line the server logs.
 */
public class TugShaftDescentTest {
    /** The first column of the first bore; each case has its own bore, {@link #STEP} blocks east of the one before. */
    private static final int BORE_X = 11270;

    private static final int BORE_Z = 11270;
    /** Blocks between two bores: two chunks, so no two cases share a chunk column. */
    private static final int STEP = 32;
    /** A Mole's footprint: its 1.9-block hull rounded up, the bore its drill leaves. */
    private static final int BORE_WIDTH = 2;

    /** Layer 1 rows of the bore's stone floor and stone ceiling: 170 rows of air between. */
    private static final int FLOOR_LOCAL = 10; // fixed-pos: a row of layer 1, turned into a Y by TestLayers.worldY

    private static final int CEILING_LOCAL = FLOOR_LOCAL + 171; // fixed-pos: a row of layer 1, as above
    /** Blocks under the ceiling a pod starts at, its feet: room for a Mole's 2.9-block hull. */
    private static final int HEADROOM = 6;

    /**
     * The crossing case's floor, in layer 1 rows: the friends' first lost tug came to rest one block above it, at y
     * -88. The shaft rose from there to y 64, the dig yard's ground, through the crust at the bottom of the surface
     * band.
     */
    private static final int CROSSING_FLOOR_LOCAL = 167; // fixed-pos: a row of layer 1, turned into a Y as above

    /** The crossing case's fall: y 64 down to y -88. */
    private static final int CROSSING_DROP = 152;

    /** The landing the friends' first lost tug's wreck line gave, after the fall above. */
    private static final String FIRST_TUG_LANDING = "hard landing 168.6";

    /** Blocks above the floor at which the second tug's pilot, braking down, lets the rotor go. */
    private static final double LET_GO_HEIGHT = 79;
    /** The braking pilot holds the rotor while the tug sinks faster than this, in blocks per tick. */
    private static final double SLOW_BRAKE_ABOVE_SINK = 0.2;
    /** The last landing the friends' second lost tug's wreck line gave. */
    private static final String SECOND_TUG_LANDING = "hard landing 130.3";

    /** Blocks the pod's box is shrunk by for the overlap check: vanilla leaves a box touching a face, not in it. */
    private static final double OVERLAP_SLACK = 1e-6;

    /** Blocks added to the height fallen before {@link HardLanding#freeFallSpeed} prices it: rounding only. */
    private static final double HEIGHT_SLACK = 1e-4;

    /**
     * Blocks a tick a pod may sink past the free fall from its apex: one tick of gravity, 0.08 times the drag 0.98. A
     * braked pod meets the floor on a different tick than a free fall from the same height, so the tick speeds the
     * two compare at can be one gravity step apart; a push out of a wall would be far more.
     */
    private static final double TICK_SLACK = 0.08 * 0.98;

    /** Ticks each sideways push lasts before the pod turns to the next wall. */
    private static final int PUSH_TICKS = 16;

    /** The ways each push faces: the four walls, then the four corners; a value of NaN steers with A or D instead. */
    private static final float[] PUSH_YAWS = {0f, 90f, 180f, 270f, 45f, 135f, 225f, 315f, Float.NaN, Float.NaN};

    /** A released rotor stays released this many ticks before the pilot takes it again. */
    private static final int RELEASE_TICKS = 20;
    /** The pilot takes the rotor again until the pod sinks slower than this, in blocks per tick. */
    private static final double REHOLD_UNTIL_SINK = 0.2;
    /** Within this many blocks of the floor the pilot brakes for a soft landing whatever the pattern. */
    private static final double BRAKE_ZONE = 30;
    /** In the brake zone, and while braking, the pilot holds the rotor while the pod sinks faster than this. */
    private static final double BRAKE_ABOVE_SINK = 0.5;

    /** Blocks above the floor at which the dismount case's pilot steps out. */
    private static final double DISMOUNT_HEIGHT = 100;
    /** Ticks the dismount case's tug falls empty before the pilot boards again. */
    private static final int EMPTY_TICKS = 8;
    /** Blocks under the tug the tow case's wreck hangs from the start: its 2.9-block hull and some line. */
    private static final double WRECK_BELOW = 4;

    /** Ticks a case may take once its chunk ticks: the slowest descent here is about 400. */
    private static final int DESCENT_TICKS = 1200;

    /** Crossings from the surface into layer 1, per entity, so the crossing case can tell its tug crossed. */
    private static final Map<UUID, Integer> CROSSINGS = new ConcurrentHashMap<>();

    static {
        BreachEvents.CROSSED.register((entity, from, to, fromLayer, toLayer) -> {
            if (fromLayer == LayerChain.SURFACE && toLayer == 1) {
                CROSSINGS.merge(entity.getUUID(), 1, Integer::sum);
            }
        });
    }

    /** A tug feathered down (rotor 2 ticks in 5), pushed into each wall and corner in turn, lands without clipping. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + DESCENT_TICKS)
    public void aTugFeatheredDownAMoleBoreIntoEachWallNeverClipsAndLandsAtMostAtFreeFallSpeed(GameTestHelper helper) {
        drift(helper, 0, PodRegistry.TUG, TugShaftDescentTest::feathered, false);
    }

    /**
     * A tug whose pilot lets the rotor go for a second and takes it again, over and over, pushed into each wall, lands
     * without clipping.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + DESCENT_TICKS)
    public void aTugReleasedAndReheldDownAMoleBoreIntoEachWallNeverClipsAndLandsAtMostAtFreeFallSpeed(
            GameTestHelper helper) {
        drift(helper, 1, PodRegistry.TUG, new ReleaseAndRehold()::held, false);
    }

    /** The same feathered descent in a Mole, which has 0.05 blocks of slack each side in its own bore. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + DESCENT_TICKS)
    public void aMoleFeatheredDownItsOwnBoreIntoEachWallNeverClipsAndLandsAtMostAtFreeFallSpeed(GameTestHelper helper) {
        drift(helper, 2, PodRegistry.POD, TugShaftDescentTest::feathered, false);
    }

    /** The same released and re-held descent in a Mole. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + DESCENT_TICKS)
    public void aMoleReleasedAndReheldDownItsOwnBoreIntoEachWallNeverClipsAndLandsAtMostAtFreeFallSpeed(
            GameTestHelper helper) {
        drift(helper, 3, PodRegistry.POD, new ReleaseAndRehold()::held, false);
    }

    /**
     * The released and re-held descent in a tug with a wreck on its cable, which passes through the rock as a towed pod
     * does: the tug itself still never clips, and lands no harder than its fall.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + DESCENT_TICKS)
    public void aTugTowingAWreckReleasedAndReheldIntoEachWallNeverClipsAndLandsAtMostAtFreeFallSpeed(
            GameTestHelper helper) {
        drift(helper, 6, PodRegistry.TUG, new ReleaseAndRehold()::held, true);
    }

    /**
     * The pilot steps out of a tug braking down mid-shaft, the empty tug falls, and the pilot boards it again while it
     * falls and brakes the rest of the way: the tug never clips, the step out leaves the pilot clear of the wall, and
     * the landing costs no more than the fall from where the tug last rose.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + DESCENT_TICKS)
    public void aTugLeftAndReboardedMidShaftNeverClipsAndLandsAtMostAtFreeFallSpeed(GameTestHelper helper) {
        int x = BORE_X + 4 * STEP;
        ServerLevel level = TestLayers.level(helper, 1);
        int floorTop = TestLayers.worldY(1, FLOOR_LOCAL);
        Vec3 start = new Vec3(x + 1.0, TestLayers.worldY(1, CEILING_LOCAL - HEADROOM), BORE_Z + 1.0);
        MockPlayer pilot = MockPlayers.join(helper, "reboard-pilot");
        Descent[] descent = {null};
        // Ticks the pilot has been out of the tug; -1 before the step out, and once aboard again.
        int[] outFor = {-1};
        boolean[] reboarded = {false};
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(start), () -> {
            bore(level, x, floorTop, TestLayers.worldY(1, CEILING_LOCAL));
            descent[0] = new Descent(spawn(level, PodRegistry.TUG, start), floorTop + 1);
            board(helper, pilot, level, descent[0].pod);
        });
        TestTicks.each(helper, () -> {
            Descent watch = descent[0];
            if (watch == null) {
                return;
            }
            watch.sample();
            PodEntity tug = watch.pod;
            if (!reboarded[0] && outFor[0] < 0 && watch.height() < DISMOUNT_HEIGHT) {
                pilot.setInput(Input.EMPTY);
                pilot.player().stopRiding();
                outFor[0] = 0;
                AABB box = pilot.player().getBoundingBox().deflate(OVERLAP_SLACK);
                if (!level.noBlockCollision(pilot.player(), box)) {
                    watch.findings.note(String.format(
                            Locale.ROOT,
                            "the pilot stepped out of the tug into the bore wall at %s",
                            pilot.player().position()));
                }
            } else if (outFor[0] >= 0 && ++outFor[0] > EMPTY_TICKS) {
                if (!pilot.player().startRiding(tug, true, false)) {
                    watch.findings.note("the pilot could not board the falling tug again");
                }
                outFor[0] = -1;
                reboarded[0] = true;
            }
            if (outFor[0] < 0) {
                pilot.setInput(rotorOnly(watch.sink() > BRAKE_ABOVE_SINK));
            }
        });
        helper.succeedWhen(() -> {
            Descent watch = descent[0];
            if (watch == null || !watch.landedOnTheFloor()) {
                throw failure(helper, "the tug has not landed on the bore floor");
            }
            watch.findings.ensure(helper);
            if (!reboarded[0] || pilot.player().getVehicle() != watch.pod) {
                throw failure(helper, "the pilot should have stepped out mid-shaft and be aboard again at the floor");
            }
            watch.report("left and reboarded tug");
            pilot.leave();
            watch.pod.discard();
        });
    }

    /**
     * The friends' first lost tug: a crewed tug dropped from rest at y 64 to a floor at y -88, through the crust
     * between the surface and layer 1 as the dig yard's shaft was, with the rotor never held, crosses the band once and
     * is lost to one landing, and the server logs it as {@value #FIRST_TUG_LANDING}, the line that tug left. No push
     * and no crossing is in it: it is the free fall of the shaft's height.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + DESCENT_TICKS)
    public void aTugFallingFreeFromTheShaftMouthThroughTheBandCrossingLogsTheFirstLostTugsLanding(
            GameTestHelper helper) {
        int x = BORE_X + 5 * STEP;
        ServerLevel level = TestLayers.level(helper, 1);
        int floorTop = TestLayers.worldY(1, CROSSING_FLOOR_LOCAL);
        int bandEdge = TestLayers.band(level, 1).maxY();
        // The campaign level holds the surface band over layer 1: the upper part of the shaft is in it, as the
        // friends' was.
        int startY = floorTop + 1 + CROSSING_DROP;
        int ceiling = startY + HEADROOM;
        lostTug(helper, x, level, floorTop, startY, ceiling, bandEdge, null, FIRST_TUG_LANDING, tug -> {
            int crossings = CROSSINGS.getOrDefault(tug.getUUID(), 0);
            if (crossings != 1) {
                throw failure(
                        helper,
                        "the tug should cross from the surface into layer 1 once on the way down, crossed %s times",
                        crossings);
            }
        });
    }

    /**
     * The friends' second lost tug: a crewed tug braked down the bore (rotor held while it sinks faster than {@value
     * #SLOW_BRAKE_ABOVE_SINK} a tick) whose pilot lets the rotor go {@value #LET_GO_HEIGHT} blocks above the floor is
     * lost to one landing, logged as {@value #SECOND_TUG_LANDING}, the last line that tug left. The landing is the fall
     * from where the rotor was let go, with the speed the braked descent still had.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + DESCENT_TICKS)
    public void aTugBrakedDownAndLetGoSeventyNineBlocksUpLogsTheSecondLostTugsLanding(GameTestHelper helper) {
        int x = BORE_X + 7 * STEP;
        ServerLevel level = TestLayers.level(helper, 1);
        int floorTop = TestLayers.worldY(1, FLOOR_LOCAL);
        int ceiling = TestLayers.worldY(1, CEILING_LOCAL);
        Rotor brakeThenLetGo = (watch, tick) -> watch.height() >= LET_GO_HEIGHT && watch.sink() > SLOW_BRAKE_ABOVE_SINK;
        lostTug(
                helper,
                x,
                level,
                floorTop,
                ceiling - HEADROOM,
                ceiling,
                null,
                brakeThenLetGo,
                SECOND_TUG_LANDING,
                tug -> {});
    }

    /**
     * The checks can fail: a pod put inside a wall, a pod sinking faster than its fall allows, and a landing that costs
     * more than its fall are each noted.
     */
    @GameTest(maxTicks = 20)
    public void theDescentChecksNoteAClipAFastSinkAndAHardLanding(GameTestHelper helper) {
        helper.setBlock(new BlockPos(4, 2, 4), Blocks.STONE);
        PodEntity clipped = helper.spawn(PodRegistry.TUG, new Vec3(4.5, 2.5, 4.5));
        expectNoted(helper, new Descent(clipped, clipped.getY()), "a tug inside a block");
        PodEntity falling = helper.spawn(PodRegistry.TUG, new Vec3(1.5, 5, 1.5));
        falling.setDeltaMovement(0, -1.5, 0);
        expectNoted(helper, new Descent(falling, 1), "a tug sinking at 1.5 blocks a tick before it has fallen");
        helper.runAfterDelay(5, () -> {
            PodEntity landed = helper.spawn(PodRegistry.TUG, new Vec3(6.5, 2, 1.5));
            helper.runAfterDelay(3, () -> {
                Descent watch = new Descent(landed, landed.getY());
                landed.damageHull(50f);
                expectNoted(helper, watch, "a tug losing 50 hull landing from where it stands");
                clipped.discard();
                falling.discard();
                landed.discard();
                helper.succeed();
            });
        });
    }

    private static void expectNoted(GameTestHelper helper, Descent watch, String what) {
        watch.sample();
        try {
            watch.findings.ensure(helper);
        } catch (RuntimeException expected) {
            return;
        }
        throw failure(helper, "the descent checks should note %s", what);
    }

    /**
     * Drives a pod of {@code type} down bore {@code index} from under its ceiling to its floor, pushing it into each
     * wall and corner in turn with {@code rotor} deciding each tick whether the rotor is held, and checks it lands on
     * the floor having never clipped or sunk faster than its fall allows. With {@code towsWreck} a Mole wreck hangs
     * from the pod's cable from the start.
     */
    private static void drift(
            GameTestHelper helper, int index, EntityType<PodEntity> type, Rotor rotor, boolean towsWreck) {
        int x = BORE_X + index * STEP;
        ServerLevel level = TestLayers.level(helper, 1);
        int floorTop = TestLayers.worldY(1, FLOOR_LOCAL);
        Vec3 start = new Vec3(x + 1.0, TestLayers.worldY(1, CEILING_LOCAL - HEADROOM), BORE_Z + 1.0);
        MockPlayer pilot = MockPlayers.join(helper, "drift-pilot-" + index);
        Descent[] descent = {null};
        PodEntity[] wreck = {null};
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(start), () -> {
            bore(level, x, floorTop, TestLayers.worldY(1, CEILING_LOCAL));
            PodEntity pod = spawn(level, type, start);
            if (towsWreck) {
                wreck[0] = spawn(level, PodRegistry.POD, start.subtract(0, WRECK_BELOW, 0));
                wreck[0].damageHull(wreck[0].maxHull());
                PodTowing.attach(pod, wreck[0]);
            }
            descent[0] = new Descent(pod, floorTop + 1);
            board(helper, pilot, level, pod);
        });
        int[] tick = {0};
        TestTicks.each(helper, () -> {
            Descent watch = descent[0];
            if (watch == null) {
                return;
            }
            watch.sample();
            if (watch.pod.onGround()) {
                pilot.setInput(Input.EMPTY);
                return;
            }
            int t = tick[0]++;
            int push = t / PUSH_TICKS;
            float yaw = PUSH_YAWS[push % PUSH_YAWS.length];
            boolean steerLeft = Float.isNaN(yaw) && push % 2 == 0;
            boolean steerRight = Float.isNaN(yaw) && !steerLeft;
            if (!Float.isNaN(yaw) && t % PUSH_TICKS == 0) {
                watch.pod.setYRot(yaw);
            }
            pilot.setInput(new Input(true, false, steerLeft, steerRight, rotor.held(watch, t), false, false));
        });
        helper.succeedWhen(() -> {
            Descent watch = descent[0];
            if (watch == null || !watch.landedOnTheFloor()) {
                throw failure(helper, "the pod has not landed on the bore floor");
            }
            watch.findings.ensure(helper);
            if (watch.pushesIntoAWall == 0) {
                throw failure(helper, "the pod should have been pushed against the bore wall on the way down");
            }
            if (wreck[0] != null && !PodTowing.isTowed(wreck[0])) {
                throw failure(helper, "the wreck should still hang from the tug at the floor");
            }
            watch.report(type.toShortString() + " drift " + index);
            pilot.leave();
            watch.pod.discard();
            if (wreck[0] != null) {
                wreck[0].discard();
            }
        });
    }

    /**
     * Loses a crewed tug in a bore at column {@code x} from a floor at {@code floorTop} to a ceiling at {@code
     * ceiling}, started with its feet at {@code startY} and flown by {@code rotor} (never held when null), and checks
     * it never clipped or sank faster than its fall allows, landed once, and that the server's wreck line names that
     * landing as {@code logged}, the only loss, then runs {@code alsoCheck} on the tug. With {@code bandEdge} the bore
     * is carved in two parts, layer 1 up to that row and the surface band over it.
     */
    private static void lostTug(
            GameTestHelper helper,
            int x,
            ServerLevel level,
            int floorTop,
            int startY,
            int ceiling,
            @Nullable Integer bandEdge,
            @Nullable Rotor rotor,
            String logged,
            Consumer<PodEntity> alsoCheck) {
        Vec3 start = new Vec3(x + 1.0, startY, BORE_Z + 1.0);
        MockPlayer pilot = MockPlayers.join(helper, "lost-tug-pilot-" + x);
        Descent[] descent = {null};
        LogCapture[] log = {null};
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(start), () -> {
            if (level.isOutsideBuildHeight(ceiling)) {
                throw failure(helper, "the campaign level should hold y %s", ceiling);
            }
            if (bandEdge == null) {
                bore(level, x, floorTop, ceiling);
            } else {
                // Each band carved apart, so each carve is in the claim of its own layer.
                walls(level, x, floorTop, bandEdge);
                walls(level, x, bandEdge + 1, ceiling);
                air(level, x, floorTop + 1, bandEdge);
                air(level, x, bandEdge + 1, ceiling - 1);
            }
            PodEntity tug = spawn(level, PodRegistry.TUG, start);
            log[0] = LogCapture.start(tug.getUUID().toString());
            descent[0] = new Descent(tug, floorTop + 1);
            board(helper, pilot, level, tug);
        });
        int[] tick = {0};
        TestTicks.each(helper, () -> {
            Descent watch = descent[0];
            if (watch == null || watch.pod.isRemoved()) {
                return;
            }
            watch.sample();
            if (rotor != null && pilot.player().getVehicle() == watch.pod) {
                pilot.setInput(rotorOnly(rotor.held(watch, tick[0]++)));
            }
        });
        helper.succeedWhen(() -> {
            Descent watch = descent[0];
            if (watch == null || log[0] == null || watch.pod.hull() > 0f) {
                throw failure(helper, "the tug has not landed");
            }
            watch.findings.ensure(helper);
            List<String> lines = log[0].infos();
            if (lines.size() != 1) {
                throw failure(helper, "one wreck line should name the lost tug, got %s", lines);
            }
            String line = lines.getFirst();
            if (!line.endsWith("oldest first: " + logged)) {
                throw failure(helper, "the tug should be lost to one landing, logged as %s: %s", logged, line);
            }
            if (watch.landings != 1) {
                throw failure(helper, "the tug should land once, at the floor, landed %s times", watch.landings);
            }
            alsoCheck.accept(watch.pod);
            watch.report("lost tug, logged " + logged);
            pilot.leave();
            watch.pod.discard();
        });
    }

    /** Whether the pilot holds the rotor on {@code tick} of the descent {@code watch} follows. */
    @FunctionalInterface
    private interface Rotor {
        boolean held(Descent watch, int tick);
    }

    /** Rotor 2 ticks in every 5, as {@code PodHardLandingTest}'s feathered landing; harder in the brake zone. */
    private static boolean feathered(Descent watch, int tick) {
        return watch.inBrakeZone() ? watch.sink() > BRAKE_ABOVE_SINK : tick % 5 < 2;
    }

    /**
     * The pilot holds the rotor until the pod sinks under {@link #REHOLD_UNTIL_SINK}, lets it go for {@link
     * #RELEASE_TICKS}, and takes it again; in the brake zone it brakes for the landing.
     */
    private static final class ReleaseAndRehold {
        private int releasedFor = -1;

        boolean held(Descent watch, int tick) {
            if (watch.inBrakeZone()) {
                return watch.sink() > BRAKE_ABOVE_SINK;
            }
            if (releasedFor >= 0) {
                if (++releasedFor < RELEASE_TICKS) {
                    return false;
                }
                releasedFor = -1;
            }
            if (watch.sink() < REHOLD_UNTIL_SINK) {
                releasedFor = 0;
                return false;
            }
            return true;
        }
    }

    /** What one pod did on its way down, sampled at the end of each tick. */
    private static final class Descent {
        final PodEntity pod;
        /** The Y the pod's feet rest at on the bore floor. */
        final double restY;

        final Findings findings = new Findings();
        /** The highest the pod has been since it was last on the ground. */
        private double apex;

        private boolean wasOnGround;
        private float hullBefore;
        int landings;
        int pushesIntoAWall;
        private int ticks;
        private double fastestSink;
        private float worstLanding;
        private float worstLandingCeiling;

        Descent(PodEntity pod, double restY) {
            this.pod = pod;
            this.restY = restY;
            apex = pod.getY();
            hullBefore = pod.hull();
        }

        double sink() {
            return HardLanding.sinkSpeed(pod.getDeltaMovement().y);
        }

        double height() {
            return pod.getY() - restY;
        }

        boolean inBrakeZone() {
            return height() < BRAKE_ZONE;
        }

        boolean landedOnTheFloor() {
            return pod.onGround() && Math.abs(height()) < 1e-3;
        }

        void sample() {
            ticks++;
            PodStats stats = PodStats.of(pod);
            double y = pod.getY();
            AABB box = pod.getBoundingBox();
            if (!pod.level().noBlockCollision(pod, box.deflate(OVERLAP_SLACK))) {
                findings.note(String.format(
                        Locale.ROOT,
                        "tick %d: the %s ends the tick overlapping the bore wall, box %s",
                        ticks,
                        pod,
                        box));
            }
            if (pod.horizontalCollision) {
                pushesIntoAWall++;
            }
            apex = Math.max(apex, y);
            double fallen = apex - y;
            double allowed = HardLanding.freeFallSpeed(fallen + HEIGHT_SLACK) + TICK_SLACK;
            boolean landed = pod.onGround() && !wasOnGround;
            float lost = hullBefore - pod.hull();
            if (!pod.onGround()) {
                fastestSink = Math.max(fastestSink, sink());
                if (sink() > allowed) {
                    findings.note(String.format(
                            Locale.ROOT,
                            "tick %d: the %s sinks at %.3f blocks a tick after falling %.2f blocks from rest; a free"
                                    + " fall that far reaches %.3f",
                            ticks,
                            pod,
                            sink(),
                            fallen,
                            allowed - TICK_SLACK));
                }
            }
            if (landed) {
                landings++;
                float ceiling = HardLanding.hullDamage(stats, allowed, 1f);
                if (lost > worstLanding) {
                    worstLanding = lost;
                    worstLandingCeiling = ceiling;
                }
                if (lost > ceiling + 1e-3f) {
                    findings.note(String.format(
                            Locale.ROOT,
                            "tick %d: the %s lost %.1f hull landing after a fall of %.2f blocks; a free fall that far"
                                    + " costs at most %.1f",
                            ticks,
                            pod,
                            lost,
                            fallen,
                            ceiling));
                }
            }
            if (pod.onGround()) {
                apex = y;
            }
            wasOnGround = pod.onGround();
            hullBefore = pod.hull();
        }

        void report(String what) {
            DeepCharter.LOGGER.info(String.format(
                    Locale.ROOT,
                    "#1956 %s: %d ticks, %d landings, %d ticks against a wall, fastest sink %.3f, worst"
                            + " landing %.1f hull of at most %.1f",
                    what,
                    ticks,
                    landings,
                    pushesIntoAWall,
                    fastestSink,
                    worstLanding,
                    worstLandingCeiling));
        }
    }

    private static Input rotorOnly(boolean held) {
        return new Input(false, false, false, false, held, false, false);
    }

    private static PodEntity spawn(ServerLevel level, EntityType<PodEntity> type, Vec3 at) {
        PodEntity pod = TestEntities.create(type, level);
        pod.setPos(at);
        level.addFreshEntity(pod);
        return pod;
    }

    private static void board(GameTestHelper helper, MockPlayer pilot, ServerLevel level, PodEntity pod) {
        pilot.player().setGameMode(GameType.SURVIVAL);
        // The pilot joins once the chunk ticks: a player put in an unloaded column falls out of the layer.
        pilot.teleportTo(level, pod.position(), 0f, 0f);
        if (!pilot.player().startRiding(pod, true, false)) {
            throw failure(helper, "the pilot could not board the %s", pod);
        }
    }

    /**
     * A bore of a Mole's footprint at column {@code x}, over a stone floor at {@code floorTop} and under a stone
     * ceiling.
     */
    private static void bore(ServerLevel level, int x, int floorTop, int ceiling) {
        walls(level, x, floorTop, ceiling);
        air(level, x, floorTop + 1, ceiling - 1);
    }

    /**
     * Stone round the bore at column {@code x}, one block thick, and in it, rows {@code bottom} to {@code top}: no cave
     * opens its sides.
     */
    private static void walls(ServerLevel level, int x, int bottom, int top) {
        RoomCarver.carve(
                level,
                new BlockPos(x - 1, bottom, BORE_Z - 1),
                new BlockPos(x + BORE_WIDTH, top, BORE_Z + BORE_WIDTH),
                Blocks.STONE.defaultBlockState(),
                Block.UPDATE_ALL);
    }

    /** The air of the bore at column {@code x}, rows {@code bottom} to {@code top}. */
    private static void air(ServerLevel level, int x, int bottom, int top) {
        RoomCarver.carve(
                level,
                new BlockPos(x, bottom, BORE_Z),
                new BlockPos(x + BORE_WIDTH - 1, top, BORE_Z + BORE_WIDTH - 1),
                Blocks.AIR.defaultBlockState(),
                Block.UPDATE_ALL);
    }
}
