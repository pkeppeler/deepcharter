package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.BACK;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD_SPRINT;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.JUMP;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.LEFT;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSteeringTuning;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for a pod over a hole of its own size (#2694): it rolls over, at any offset, speed and heading, and
 * goes down when its pilot asks; a wider hole, a shaft at a tunnel's end and ground taken from under it drop it.
 * Each case drives in a room of its own, in layer 1.
 */
public class PodOverShaftTest {
    /** Ticks a case may take once its pod is seated: more than the crossings of the widest chassis. */
    private static final int CASE_TICKS = 2500;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + CASE_TICKS;
    private static final int X = 28000;
    private static final int LANE = 32;
    private static final int FLOOR = TestLayers.worldY(1, 60);
    /**
     * The first lane of each test, and past the last of them the number of lanes: each starts where the one before it
     * ends, so that a new chassis moves them and no two share a room. {@link #run} holds each to the lanes it has.
     */
    private static final int OWN_SHAFT = 0;

    private static final int PODS = Chassis.drawn().size();
    private static final int WIDER = OWN_SHAFT + 2 * PODS + 3;
    private static final int AT_REST = WIDER + PODS + 1;
    private static final int UNDRIVEN = AT_REST + 2 * PODS;
    private static final int NOT_ROLLED = UNDRIVEN + PODS + 5;
    private static final int CUE_LANES = NOT_ROLLED + 4;
    private static final int LANES = CUE_LANES + 9;

    /** Half the width of a lane's room. */
    private static final int ROOM = 11;

    private static final int DEPTH = 3;
    private static final int DEEP = 9;
    private static final float SOUTH = 0f;
    private static final float SOUTH_EAST = -45f;
    /**
     * Where a crossing aims to land a tick, as shares of the room a pod has in its own bore: the hole's middle and
     * either side of it. Both this and {@link #ASIDE} stay under 0.7, so a slant's two offsets together do too.
     */
    private static final double[] LANDS = {0, 0.6, -0.6};
    /** To the side of the hole's middle, as shares of the same room. */
    private static final double[] ASIDE = {0, 0.6};
    /** Ticks at the keys before a crossing is set on its line: a sprint takes its speed a tick late. */
    private static final int SPEED_UP_TICKS = 4;

    private static final int STAYS_TICKS = 40;
    private static final int FALL_TICKS = 80;
    /** More than the slowest crossing: the widest chassis in reverse. */
    private static final int CROSSING_TICKS = 300;

    /** The cue's lang keys: the heavy pod's starts with the other's. */
    private static final String CUE = "deepcharter.pod.over_shaft";

    private static final String CUE_HEAVY = "deepcharter.pod.over_shaft_heavy";
    /** Long enough at rest for all of a stop's lines, and for a fourth that must not come. */
    private static final int CUE_TICKS = 150;

    private static final double SPEED = PodTuning.DEFAULT.movement().horizontalSpeed();

    /** A way to drive over a hole: the keys, the facing, and the way and the speed they move the pod. */
    private enum Drive {
        CRUISE(FORWARD, SOUTH, new Vec3(0, 0, 1), SPEED),
        SPRINTING(FORWARD_SPRINT, SOUTH, new Vec3(0, 0, 1), SPEED * PodSteeringTuning.DEFAULT.sprintBoost()),
        REVERSE(BACK, SOUTH, new Vec3(0, 0, -1), SPEED * PodSteeringTuning.DEFAULT.reverseShare()),
        SLANTWISE(FORWARD, SOUTH_EAST, new Vec3(1, 0, 1).normalize(), SPEED);

        private final Input keys;
        private final float yaw;
        private final Vec3 way;
        private final double speed;

        Drive(Input keys, float yaw, Vec3 way, double speed) {
            this.keys = keys;
            this.yaw = yaw;
            this.way = way;
            this.speed = speed;
        }
    }

    /** What a lane's room has round its hole. */
    private enum Ground {
        NONE,
        /** A tunnel as wide as the hole, along z, that goes on past it. */
        TUNNEL,
        /** The same tunnel, ended by the shaft's south wall. */
        TUNNEL_END,
        /** A trench as wide as the hole, along x, which a drive along z crosses. */
        TRENCH_ACROSS,
        /** The same trench along z, from the hole on, which a drive along z enters at its end. */
        TRENCH_ALONG,
        /** The hole with lava in it, from the second row down. */
        LAVA,
        /** No ground at all north of the hole's south edge. */
        LEDGE
    }

    /** What a case does each tick once its pod is seated; true when it is done. It throws to fail. */
    private interface Script {
        boolean tick(Stage stage);
    }

    private record Case(String name, Chassis chassis, int hole, int depth, Ground ground, Script script) {}

    /** One case under way: its room, its pilot and its pod, which stands at the hole's middle to begin with. */
    private static final class Stage {
        final GameTestHelper helper;
        final ServerLevel level;
        final Case test;
        final MockPlayer pilot;
        final BlockPos corner;
        final Vec3 middle;

        @Nullable
        PodEntity pod;

        int age;
        boolean done;

        Stage(GameTestHelper helper, ServerLevel level, Case test, int lane) {
            this.helper = helper;
            this.level = level;
            this.test = test;
            corner = new BlockPos(X, FLOOR, 3000 + lane * LANE);
            middle = new Vec3(corner.getX() + test.hole / 2.0, FLOOR, corner.getZ() + test.hole / 2.0);
            pilot = MockPlayers.join(helper, "over-shaft-" + lane);
            pilot.teleportTo(level, middle, SOUTH, 0f);
        }

        PodEntity pod() {
            if (pod == null) {
                throw new IllegalStateException(test.name + ": no pod yet");
            }
            return pod;
        }

        void build() {
            int x = corner.getX();
            int z = corner.getZ();
            RoomCarver.carve(level, x - ROOM, x + ROOM, FLOOR - DEEP - 2, FLOOR - 1, z - ROOM, z + ROOM, Blocks.STONE);
            RoomCarver.carve(level, x - ROOM, x + ROOM, FLOOR, FLOOR + 8, z - ROOM, z + ROOM, Blocks.AIR);
            int wide = test.hole;
            if (test.ground == Ground.TUNNEL || test.ground == Ground.TUNNEL_END) {
                RoomCarver.carve(level, x - 2, x - 1, FLOOR, FLOOR + 8, z - ROOM, z + ROOM, Blocks.STONE);
                RoomCarver.carve(level, x + wide, x + wide + 1, FLOOR, FLOOR + 8, z - ROOM, z + ROOM, Blocks.STONE);
            }
            if (test.ground == Ground.TUNNEL_END) {
                RoomCarver.carve(level, x, x + wide - 1, FLOOR, FLOOR + 8, z + wide, z + ROOM, Blocks.STONE);
            }
            dig(test.depth);
        }

        void dig(int depth) {
            if (depth == 0) {
                return;
            }
            int west = corner.getX();
            int east = west + test.hole - 1;
            int north = corner.getZ();
            int south = north + test.hole - 1;
            if (test.ground == Ground.TRENCH_ACROSS || test.ground == Ground.LEDGE) {
                west = corner.getX() - ROOM;
                east = corner.getX() + ROOM;
            }
            if (test.ground == Ground.TRENCH_ALONG) {
                south = corner.getZ() + ROOM;
            }
            if (test.ground == Ground.LEDGE) {
                north = corner.getZ() - ROOM;
            }
            RoomCarver.carve(level, west, east, FLOOR - depth, FLOOR - 1, north, south, Blocks.AIR);
            if (test.ground == Ground.LAVA) {
                RoomCarver.carve(level, west, east, FLOOR - depth, FLOOR - 2, north, south, Blocks.LAVA);
            }
        }

        void board() {
            PodEntity made = TestEntities.create(PodRegistry.typeOf(test.chassis), level);
            made.setPos(middle);
            level.addFreshEntity(made);
            if (!pilot.player().startRiding(made)) {
                throw failure(helper, "%s: the pilot could not mount the pod", test.name);
            }
            pod = made;
        }

        void place(Vec3 at, float yaw, Input keys) {
            pod().setPos(at);
            pod().setYRot(yaw);
            pod().setDeltaMovement(Vec3.ZERO);
            // A tug's tank is too small for all its crossings.
            pod().setFuel(100f);
            pilot.setInput(keys);
        }

        boolean level() {
            return Math.abs(pod().getY() - FLOOR) < 1e-6;
        }

        void check(boolean condition, String what) {
            if (!condition) {
                throw failure(
                        helper,
                        "%s: %s; the pod is at %s, the middle of the hole at %s",
                        test.name,
                        what,
                        pod().position(),
                        middle);
            }
        }
    }

    /**
     * Drives {@code drives} over the hole on every line of {@link #LANDS} and {@link #ASIDE}, and counts the crossings
     * the pod fell in on. Each line is worked out from the pod's speed and its room in its own bore, so that a tick
     * finds the pod in the clear over a hole of its size, and a crossing on which none did fails the test.
     */
    private static final class Crossings implements Script {
        private final boolean falls;
        private final List<Drive> drives;
        private int trial;
        private int fell;
        private int ticks;
        private boolean inTheClear;
        private final List<String> odd = new ArrayList<>();

        Crossings(boolean falls, Drive... drives) {
            this.falls = falls;
            this.drives = List.of(drives);
        }

        @Override
        public boolean tick(Stage stage) {
            int each = LANDS.length * ASIDE.length;
            if (trial == drives.size() * each) {
                stage.check(
                        fell == (falls ? trial : 0),
                        "the pod should %s on every crossing, it fell in on %s of %s; not as it should: %s"
                                .formatted(falls ? "fall in" : "roll over", fell, trial, odd));
                return true;
            }
            Drive drive = drives.get(trial / each);
            Chassis chassis = stage.test.chassis;
            double room = (chassis.boreWidth() - chassis.width()) / 2.0;
            double lands = LANDS[trial % LANDS.length] * room;
            double aside = ASIDE[trial % each / LANDS.length] * room;
            // Clear of the hole on a slant too, and a whole number of ticks from where the crossing lands.
            double run = (stage.test.hole + chassis.width()) / 2.0 * Math.sqrt(2) + 0.6;
            double back = Math.ceil(run / drive.speed) * drive.speed;
            if (ticks == 0 || ticks == SPEED_UP_TICKS) {
                stage.place(
                        stage.middle
                                .subtract(drive.way.scale(back - lands))
                                .add(drive.way.z * aside, 0, -drive.way.x * aside),
                        drive.yaw,
                        drive.keys);
            }
            Vec3 off = stage.pod().position().subtract(stage.middle);
            inTheClear |= Math.abs(off.x) < room && Math.abs(off.z) < room;
            boolean in = falls ? off.y < -0.5 : !stage.level();
            ticks++;
            if (!in && off.dot(drive.way) < run) {
                stage.check(ticks < CROSSING_TICKS, "the crossing %s never ended".formatted(drive));
                return false;
            }
            String line = "%s landing %s, %s aside".formatted(drive, lands, aside);
            stage.check(
                    falls || in || inTheClear, "no tick found the pod over the hole, so this proves nothing: " + line);
            fell += in ? 1 : 0;
            if (in != falls) {
                odd.add(line);
            }
            ticks = 0;
            inTheClear = false;
            trial++;
            return false;
        }
    }

    /**
     * Backs the pod up until it stands {@code shortOf} blocks short of the hole's middle and lets go, then hands over
     * to {@code then} with the ticks since.
     */
    private record Resting(double shortOf, Rested then) implements Script {
        interface Rested {
            boolean tick(Stage stage, int ticks);
        }

        @Override
        public boolean tick(Stage stage) {
            // One clock for the whole of the case: the pod's own.
            int ticks = stage.pod().tickCount - 1;
            int run = 60;
            double step = Drive.REVERSE.speed;
            if (ticks <= 0) {
                stage.place(stage.middle.add(0, 0, shortOf + run * step), SOUTH, BACK);
                return false;
            }
            double left = stage.pod().getZ() - stage.middle.z - shortOf;
            if (stage.pilot.player().getLastClientInput().backward()) {
                stage.check(ticks < 2 * run, "the pod never got to its place over the hole");
                stage.check(stage.level(), "the pod should back onto the hole and stay level");
                if (left > step / 2) {
                    return false;
                }
                stage.pilot.releaseInput();
                // The clock of what follows starts here.
                stage.pod().tickCount = 1000;
                return false;
            }
            return then.tick(stage, stage.pod().tickCount - 1000);
        }
    }

    /** Runs {@code cases} in the lanes from {@code firstLane} up to {@code nextTest}'s first, one each. */
    private static void run(GameTestHelper helper, int firstLane, int nextTest, List<Case> cases) {
        if (cases.size() != nextTest - firstLane) {
            throw failure(helper, "%s cases for the %s lanes from %s", cases.size(), nextTest - firstLane, firstLane);
        }
        ServerLevel level = TestLayers.level(helper, 1);
        List<Stage> stages = new ArrayList<>();
        List<BlockPos> spots = new ArrayList<>();
        for (int i = 0; i < cases.size(); i++) {
            Stage stage = new Stage(helper, level, cases.get(i), firstLane + i);
            stages.add(stage);
            // A pod that drives out of a chunk that ticks stands still: every chunk of the room has to.
            for (int dx : new int[] {-ROOM, 0, ROOM}) {
                for (int dz : new int[] {-ROOM, 0, ROOM}) {
                    spots.add(stage.corner.offset(dx, 0, dz));
                }
            }
        }
        FarChunks.awaitAllEntityTicking(
                helper,
                level,
                spots,
                () -> stages.forEach(stage -> {
                    stage.build();
                    stage.board();
                }));
        TestTicks.each(helper, () -> {
            for (Stage stage : stages) {
                if (stage.pod == null || stage.done) {
                    continue;
                }
                stage.check(++stage.age < CASE_TICKS, "the case never ended");
                if (stage.test.script.tick(stage)) {
                    stage.done = true;
                    stage.pilot.releaseInput();
                    stage.pod.discard();
                }
            }
            if (stages.stream().allMatch(stage -> stage.done)) {
                helper.succeed();
            }
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void everyChassisRollsOverItsOwnShaftAtAnyOffsetSpeedAndHeading(GameTestHelper helper) {
        List<Case> cases = new ArrayList<>();
        for (Chassis chassis : Chassis.drawn()) {
            int own = chassis.boreWidth();
            cases.add(new Case(
                    chassis.id() + " forward",
                    chassis,
                    own,
                    DEPTH,
                    Ground.NONE,
                    new Crossings(false, Drive.CRUISE, Drive.SPRINTING, Drive.SLANTWISE)));
            cases.add(new Case(
                    chassis.id() + " in reverse",
                    chassis,
                    own,
                    DEPTH,
                    Ground.NONE,
                    new Crossings(false, Drive.REVERSE)));
        }
        // A trench counts by its narrow side: there is ground on both banks, so the treads span it, on the way across
        // and all the way along it.
        cases.add(new Case(
                "across a trench as wide as the bore",
                Chassis.MOLE,
                2,
                DEPTH,
                Ground.TRENCH_ACROSS,
                new Crossings(false, Drive.CRUISE, Drive.REVERSE)));
        cases.add(new Case(
                "along a trench as wide as the bore",
                Chassis.MOLE,
                2,
                DEPTH,
                Ground.TRENCH_ALONG,
                new Crossings(false, Drive.CRUISE)));
        cases.add(new Case(
                "a tunnel that goes on past the shaft",
                Chassis.MOLE,
                2,
                DEPTH,
                Ground.TUNNEL,
                new Crossings(false, Drive.CRUISE, Drive.REVERSE)));
        run(helper, OWN_SHAFT, WIDER, cases);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aHoleOneBlockWiderAndATunnelsEndDropThePodEveryTime(GameTestHelper helper) {
        List<Case> cases = new ArrayList<>();
        for (Chassis chassis : Chassis.drawn()) {
            cases.add(new Case(
                    chassis.id() + " over a hole a block wider",
                    chassis,
                    chassis.boreWidth() + 1,
                    DEPTH,
                    Ground.NONE,
                    new Crossings(true, Drive.CRUISE, Drive.SPRINTING, Drive.REVERSE)));
        }
        cases.add(new Case(
                "a tunnel that ends at the shaft",
                Chassis.MOLE,
                2,
                DEPTH,
                Ground.TUNNEL_END,
                new Crossings(true, Drive.CRUISE, Drive.SPRINTING)));
        run(helper, WIDER, AT_REST, cases);
    }

    /** At rest over the hole, in the clear or on its lip, the pod stays until sprint alone takes it down. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodAtRestOverItsShaftStaysUntilItsPilotAsksToGoDown(GameTestHelper helper) {
        List<Case> cases = new ArrayList<>();
        for (Chassis chassis : Chassis.drawn()) {
            for (double shortOf : new double[] {0, 0.3}) {
                cases.add(new Case(
                        chassis.id() + " at rest " + shortOf + " short of the middle",
                        chassis,
                        chassis.boreWidth(),
                        DEPTH,
                        Ground.NONE,
                        new Resting(shortOf, (stage, ticks) -> {
                            if (ticks <= STAYS_TICKS) {
                                stage.check(stage.level() && stage.pod().onGround(), "a pod at rest should stay");
                                if (ticks == STAYS_TICKS) {
                                    stage.pilot.setInput(SPRINT);
                                }
                                return false;
                            }
                            stage.check(
                                    ticks < STAYS_TICKS + FALL_TICKS, "sprint alone should take the pod down the hole");
                            return stage.pod().getY() < FLOOR - DEPTH + 1e-3;
                        })));
            }
        }
        run(helper, AT_REST, UNDRIVEN, cases);
    }

    /** Nobody can ask a pod with no pilot, no fuel or no hull to go down, so it stays, whatever put it there. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodNobodyDrivesStaysOverItsShaft(GameTestHelper helper) {
        List<Case> cases = new ArrayList<>();
        for (Chassis chassis : Chassis.drawn()) {
            cases.add(stays(chassis, "its pilot gets out of a " + chassis.id(), stage -> {
                stage.pilot.player().stopRiding();
                BlockPos under = stage.pilot.player().blockPosition().below();
                stage.check(
                        stage.pilot.player().getY() == FLOOR
                                && !stage.level.getBlockState(under).isAir(),
                        "the pilot should step out onto the floor, not into the shaft, and stands at "
                                + stage.pilot.player().position());
            }));
        }
        cases.add(stays(Chassis.MOLE, "it runs dry with W held", stage -> {
            stage.pod().setFuel(0f);
            stage.pod().setStranded(true);
            stage.pilot.setInput(FORWARD);
        }));
        cases.add(stays(Chassis.MOLE, "it runs dry with sprint held", stage -> {
            stage.pod().setFuel(0f);
            stage.pod().setStranded(true);
            stage.pilot.setInput(SPRINT);
        }));
        cases.add(stays(Chassis.MOLE, "it is wrecked", stage -> {
            stage.pod().setHull(0f);
            stage.check(Wrecks.isWreck(stage.pod()), "a pod with no hull should be a wreck");
        }));
        cases.add(stays(Chassis.MOLE, "it is saved and loaded", stage -> {
            stage.pilot.player().stopRiding();
            TagValueOutput saved =
                    TagValueOutput.createWithContext(ProblemReporter.DISCARDING, stage.level.registryAccess());
            stage.pod().saveWithoutId(saved);
            stage.pod().discard();
            PodEntity loaded = TestEntities.create(PodRegistry.POD, stage.level);
            loaded.load(TagValueInput.create(
                    ProblemReporter.DISCARDING, stage.level.registryAccess(), saved.buildResult()));
            loaded.setUUID(UUID.randomUUID());
            loaded.tickCount = stage.pod().tickCount;
            stage.level.addFreshEntity(loaded);
            stage.pod = loaded;
        }));
        cases.add(new Case("a pod pushed over the hole", Chassis.MOLE, 2, DEPTH, Ground.NONE, stage -> {
            int ticks = stage.pod().tickCount - 1;
            if (ticks <= 0) {
                stage.pilot.player().stopRiding();
                stage.place(stage.middle.add(0, 0, -3), SOUTH, Input.EMPTY);
                return false;
            }
            stage.check(stage.level(), "a pod pushed onto the hole should stay level");
            stage.pod().setPos(stage.pod().position().add(0, 0, 0.03));
            return stage.pod().getZ() > stage.middle.z + 3;
        }));
        run(helper, UNDRIVEN, NOT_ROLLED, cases);
    }

    private static Case stays(Chassis chassis, String what, Consumer<Stage> happens) {
        return new Case(
                "a pod over the hole as " + what,
                chassis,
                chassis.boreWidth(),
                DEPTH,
                Ground.NONE,
                new Resting(0, (stage, ticks) -> {
                    if (ticks == 5) {
                        happens.accept(stage);
                    }
                    stage.check(stage.level(), "the pod should stay where it stands");
                    return ticks > STAYS_TICKS;
                }));
    }

    /** The dive meets no new floor: ground dug or bored from under a pod, a fall from the air, a climb and a cable. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodThatDidNotRollOntoTheHoleGoesDownIt(GameTestHelper helper) {
        List<Case> cases = new ArrayList<>();
        cases.add(new Case("the ground is dug from under it", Chassis.MOLE, 2, 0, Ground.NONE, stage -> {
            int ticks = stage.pod().tickCount;
            if (ticks < 20) {
                stage.check(stage.level(), "the pod should stand on the ground");
                return false;
            }
            if (ticks == 20) {
                stage.dig(DEPTH);
            }
            stage.check(ticks < 20 + FALL_TICKS, "the pod should fall when its ground is dug away");
            return stage.pod().getY() < FLOOR - DEPTH + 1e-3;
        }));
        cases.add(new Case("the first slab is bored and sprint let go", Chassis.MOLE, 2, 0, Ground.NONE, stage -> {
            if (stage.level.getBlockState(stage.corner.below()).isAir()) {
                stage.pilot.releaseInput();
            } else {
                stage.pilot.setInput(SPRINT);
            }
            stage.check(stage.pod().tickCount < 800, "the pod should drop into the slab it bored");
            return stage.pod().getY() < FLOOR - 1 + 1e-3;
        }));
        boolean[] above = {false};
        cases.add(new Case("it climbs out and lets go over the rim", Chassis.MOLE, 2, DEPTH, Ground.NONE, stage -> {
            int ticks = stage.pod().tickCount;
            stage.check(ticks < 400, "the pod should climb out of the shaft and fall back in");
            if (ticks <= 20) {
                // Set down on the shaft's floor, in the middle.
                stage.place(stage.middle.add(0, -DEPTH, 0), SOUTH, Input.EMPTY);
                return false;
            }
            if (!above[0]) {
                stage.pilot.setInput(JUMP);
                above[0] = stage.pod().getY() > FLOOR + 0.3;
                return false;
            }
            stage.pilot.releaseInput();
            return stage.pod().getY() < FLOOR - DEPTH + 1e-3;
        }));
        PodEntity[] tower = {null};
        cases.add(new Case(
                "a tower on the shaft's floor takes it on a cable",
                Chassis.MOLE,
                2,
                6,
                Ground.NONE,
                new Resting(0, (stage, ticks) -> {
                    if (ticks == 5) {
                        PodEntity below = TestEntities.create(PodRegistry.POD, stage.level);
                        below.setPos(stage.middle.add(0, -6, 0));
                        stage.level.addFreshEntity(below);
                        PodTowing.attach(below, stage.pod());
                        tower[0] = below;
                    }
                    stage.check(ticks < 5 + FALL_TICKS, "a towed pod should follow its tower down the shaft");
                    boolean down = stage.pod().getY() < FLOOR - 1;
                    if (down) {
                        stage.check(tower[0] != null, "the pod fell before the tower had it on a cable");
                        tower[0].discard();
                    }
                    return down;
                })));
        run(helper, NOT_ROLLED, CUE_LANES, cases);
    }

    /** The cue: at rest over a shaft, in the clear or on its lip, the pilot is told the keys, three times a stop. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPilotAtRestOverTheirShaftIsToldHowToGoDown(GameTestHelper helper) {
        List<Case> cases = new ArrayList<>();
        cases.add(told("in the clear", 2, DEPTH, Ground.NONE, 0, 0f, CUE));
        cases.add(told("on the lip", 2, DEPTH, Ground.NONE, 0.3, 0f, CUE));
        cases.add(told("in a pod too heavy to brake", 2, DEPTH, Ground.NONE, 0, 95f, CUE_HEAVY));
        cases.add(told("over a dip one block deep", 2, 1, Ground.NONE, 0, 0f, null));
        cases.add(told("on firm ground", 2, 0, Ground.NONE, 0, 0f, null));
        // Both with the pod's middle past the edge, so that all of the bore under it is open.
        cases.add(told("on a ledge", 2, DEPTH, Ground.LEDGE, 0.3, 0f, null));
        cases.add(told("on the lip of a wider hole", 3, DEPTH, Ground.NONE, 0.8, 0f, null));
        cases.add(told("over lava below the rim", 2, DEPTH, Ground.LAVA, 0, 0f, null));
        Crossings across = new Crossings(false, Drive.CRUISE, Drive.REVERSE);
        cases.add(new Case("told nothing on the way across", Chassis.MOLE, 2, DEPTH, Ground.NONE, stage -> {
            boolean done = across.tick(stage);
            // The mock hears a tick late; the last crossing ends well past the hole.
            stage.check(heard(stage).isEmpty(), "a pilot who drives across should be told nothing: " + heard(stage));
            return done;
        }));
        run(helper, CUE_LANES, LANES, cases);
    }

    private static Case told(
            String where, int hole, int depth, Ground ground, double shortOf, float mass, @Nullable String key) {
        List<String> stop = key == null ? List.of() : Collections.nCopies(3, key);
        List<String> twoStops = key == null ? List.of() : Collections.nCopies(6, key);
        return new Case(
                "a pilot at rest " + where, Chassis.MOLE, hole, depth, ground, new Resting(shortOf, (stage, ticks) -> {
                    if (ticks == 1) {
                        stage.check(heard(stage).isEmpty(), "told while the pod backed up: " + heard(stage));
                        stage.pod().setCargoMass(mass);
                    }
                    if (ticks == CUE_TICKS) {
                        stage.check(heard(stage).equals(stop), "one stop should be told " + stop + ": " + heard(stage));
                        // A tap that turns the pod on the spot: it is a new stop after it.
                        stage.pilot.setInput(LEFT);
                    }
                    if (ticks == CUE_TICKS + 2) {
                        stage.pilot.releaseInput();
                    }
                    if (ticks == 2 * CUE_TICKS) {
                        stage.check(
                                heard(stage).equals(twoStops),
                                "a second stop should be told as the first was: " + heard(stage));
                        if (ground == Ground.LAVA) {
                            return true;
                        }
                        stage.pilot.setInput(SPRINT);
                    }
                    stage.check(
                            ticks <= 2 * CUE_TICKS || heard(stage).equals(twoStops),
                            "nothing more should be said once sprint is held: " + heard(stage));
                    return ticks > 3 * CUE_TICKS;
                }));
    }

    /** The cue's lines the pilot has been sent so far, by their keys. */
    private static List<String> heard(Stage stage) {
        return stage.pilot.actionBarMessages().stream()
                .map(Component::getContents)
                .filter(TranslatableContents.class::isInstance)
                .map(line -> ((TranslatableContents) line).getKey())
                .filter(key -> key.startsWith(CUE))
                .toList();
    }
}
