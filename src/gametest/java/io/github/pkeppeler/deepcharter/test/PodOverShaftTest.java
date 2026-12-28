package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.BACK;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD_SPRINT;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.JUMP;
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
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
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
 * goes down when its pilot asks; a wider hole, a shaft at a tunnel's end and ground taken from under it drop it, as
 * they did. Each case drives in a room of its own, in layer 1.
 */
public class PodOverShaftTest {
    /** Ticks a case may take once its pod is seated: more than the crossings of the widest chassis. */
    private static final int CASE_TICKS = 2500;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + CASE_TICKS;
    private static final int X = 28000;
    private static final int LANE = 32;
    private static final int FLOOR = TestLayers.worldY(1, 60);
    /** Half the width of a lane's room. */
    private static final int ROOM = 11;

    private static final int DEPTH = 3;
    private static final int DEEP = 9;
    private static final float SOUTH = 0f;
    private static final float SOUTH_EAST = -45f;
    /** Starts of a crossing, spread over one tick of its travel. */
    private static final int PHASES = 4;
    /** To the side of the hole's middle: square on, and near the edge of what a pod in its own bore can be off by. */
    private static final double[] ASIDE = {0, 0.04};

    private static final int STAYS_TICKS = 40;
    private static final int FALL_TICKS = 80;
    /** More than the slowest crossing: the widest chassis in reverse. */
    private static final int CROSSING_TICKS = 300;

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

    /** The walls of a lane's room beside its hole. */
    private enum Walls {
        NONE,
        /** A tunnel as wide as the hole, along z, that goes on past it. */
        TUNNEL,
        /** The same tunnel, ended by the shaft's south wall. */
        TUNNEL_END
    }

    /** What a case does each tick once its pod is seated; true when it is done. It throws to fail. */
    private interface Script {
        boolean tick(Stage stage);
    }

    private record Case(String name, Chassis chassis, int hole, int depth, Walls walls, Script script) {}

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
            if (test.walls != Walls.NONE) {
                RoomCarver.carve(level, x - 2, x - 1, FLOOR, FLOOR + 8, z - ROOM, z + ROOM, Blocks.STONE);
                RoomCarver.carve(level, x + wide, x + wide + 1, FLOOR, FLOOR + 8, z - ROOM, z + ROOM, Blocks.STONE);
            }
            if (test.walls == Walls.TUNNEL_END) {
                RoomCarver.carve(level, x, x + wide - 1, FLOOR, FLOOR + 8, z + wide, z + ROOM, Blocks.STONE);
            }
            dig(test.depth);
        }

        void dig(int depth) {
            if (depth > 0) {
                RoomCarver.carve(
                        level,
                        corner.getX(),
                        corner.getX() + test.hole - 1,
                        FLOOR - depth,
                        FLOOR - 1,
                        corner.getZ(),
                        corner.getZ() + test.hole - 1,
                        Blocks.AIR);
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

    /** Drives {@code drives} over the hole from every phase and offset, and counts the crossings the pod fell in on. */
    private static final class Crossings implements Script {
        private final boolean falls;
        private final List<Drive> drives;
        private int trial;
        private int fell;
        private int ticks;
        private @Nullable Vec3 start;
        private final List<String> odd = new ArrayList<>();

        Crossings(boolean falls, Drive... drives) {
            this.falls = falls;
            this.drives = List.of(drives);
        }

        @Override
        public boolean tick(Stage stage) {
            int each = PHASES * ASIDE.length;
            if (trial == drives.size() * each) {
                stage.check(
                        fell == (falls ? trial : 0),
                        "the pod should %s on every crossing, it fell in on %s of %s; not as it should: %s"
                                .formatted(falls ? "fall in" : "roll over", fell, trial, odd));
                return true;
            }
            Drive drive = drives.get(trial / each);
            int phase = trial % PHASES;
            double aside = ASIDE[trial % each / PHASES];
            // Clear of the hole by more than a tick's travel, on a slant too.
            double run = (stage.test.hole + stage.test.chassis.width()) / 2.0 * Math.sqrt(2) + 0.6;
            if (start == null) {
                start = stage.middle
                        .subtract(drive.way.scale(run + phase * drive.speed / PHASES))
                        .add(drive.way.z * aside, 0, -drive.way.x * aside);
                stage.place(start, drive.yaw, drive.keys);
                return false;
            }
            boolean in = falls ? stage.pod().getY() < FLOOR - 0.5 : !stage.level();
            if (!in && stage.pod().position().subtract(start).dot(drive.way) < 2 * run) {
                stage.check(++ticks < CROSSING_TICKS, "the crossing %s, phase %s, never ended".formatted(drive, phase));
                return false;
            }
            fell += in ? 1 : 0;
            if (in != falls) {
                odd.add(drive + " from phase " + phase + ", " + aside + " aside");
            }
            start = null;
            ticks = 0;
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

    private static void run(GameTestHelper helper, int firstLane, List<Case> cases) {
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
                    Walls.NONE,
                    new Crossings(false, Drive.CRUISE, Drive.SPRINTING, Drive.SLANTWISE)));
            cases.add(new Case(
                    chassis.id() + " in reverse",
                    chassis,
                    own,
                    DEPTH,
                    Walls.NONE,
                    new Crossings(false, Drive.REVERSE)));
        }
        cases.add(new Case(
                "a tunnel that goes on past the shaft",
                Chassis.MOLE,
                2,
                DEPTH,
                Walls.TUNNEL,
                new Crossings(false, Drive.CRUISE, Drive.REVERSE)));
        run(helper, 0, cases);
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
                    Walls.NONE,
                    new Crossings(true, Drive.CRUISE, Drive.SPRINTING, Drive.REVERSE)));
        }
        cases.add(new Case(
                "a tunnel that ends at the shaft",
                Chassis.MOLE,
                2,
                DEPTH,
                Walls.TUNNEL_END,
                new Crossings(true, Drive.CRUISE, Drive.SPRINTING)));
        run(helper, 20, cases);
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
                        Walls.NONE,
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
        run(helper, 30, cases);
    }

    /** Nobody can ask a pod with no pilot, no fuel or no hull to go down, so it stays, whatever put it there. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodNobodyDrivesStaysOverItsShaft(GameTestHelper helper) {
        List<Case> cases = new ArrayList<>();
        cases.add(stays("its pilot gets out", stage -> stage.pilot.player().stopRiding()));
        cases.add(stays("it runs dry with W held", stage -> {
            stage.pod().setFuel(0f);
            stage.pod().setStranded(true);
            stage.pilot.setInput(FORWARD);
        }));
        cases.add(stays("it runs dry with sprint held", stage -> {
            stage.pod().setFuel(0f);
            stage.pod().setStranded(true);
            stage.pilot.setInput(SPRINT);
        }));
        cases.add(stays("it is wrecked", stage -> {
            stage.pod().setHull(0f);
            stage.check(Wrecks.isWreck(stage.pod()), "a pod with no hull should be a wreck");
        }));
        cases.add(stays("it is saved and loaded", stage -> {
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
        cases.add(new Case("a pod pushed over the hole", Chassis.MOLE, 2, DEPTH, Walls.NONE, stage -> {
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
        run(helper, 50, cases);
    }

    private static Case stays(String what, Consumer<Stage> happens) {
        return new Case(
                "a pod over the hole as " + what, Chassis.MOLE, 2, DEPTH, Walls.NONE, new Resting(0, (stage, ticks) -> {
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
        cases.add(new Case("the ground is dug from under it", Chassis.MOLE, 2, 0, Walls.NONE, stage -> {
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
        cases.add(new Case("the first slab is bored and sprint let go", Chassis.MOLE, 2, 0, Walls.NONE, stage -> {
            if (stage.level.getBlockState(stage.corner.below()).isAir()) {
                stage.pilot.releaseInput();
            } else {
                stage.pilot.setInput(SPRINT);
            }
            stage.check(stage.pod().tickCount < 800, "the pod should drop into the slab it bored");
            return stage.pod().getY() < FLOOR - 1 + 1e-3;
        }));
        boolean[] above = {false};
        cases.add(new Case("it climbs out and lets go over the rim", Chassis.MOLE, 2, DEPTH, Walls.NONE, stage -> {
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
                Walls.NONE,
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
                    if (down && tower[0] != null) {
                        tower[0].discard();
                    }
                    return down;
                })));
        run(helper, 60, cases);
    }
}
