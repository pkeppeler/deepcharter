package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.TowTuning;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for #2781: a towed pod moves as a pod on a cable does. Hooking the cable moves it nowhere, it never
 * leaves a room that nobody opened, never comes out of a wall on the far side, and never moves more than a block a tick
 * while its tower flies. {@link TowTightBoreTest} looks for leaps in every bore just wide enough for a pair.
 */
public class TowNeverJumpsTest {
    /** The halls stand in a row along z in layer 1, {@link #STEP} apart (TestSiteTable). */
    private static final int X = 16400;

    private static final int Z = 14480;
    private static final int STEP = 32;
    private static final int LENGTH = 40;
    private static final int WIDTH = 20;
    private static final int FLOOR = TestLayers.worldY(1, 60);
    /** Blocks a tick the tower flies: as fast as a rotor climbs. */
    private static final double SPEED = 0.35;

    private static final double EPSILON = 1e-6;
    /** How many caves a tow is drawn through, each with rocks of its own. */
    private static final int CAVES = 8;

    /** Looks at the two pods after each tick, counted from the hook; true ends the test as passed. */
    private interface Watch {
        boolean at(PodEntity tower, PodEntity towed, int age);
    }

    /** Puts the tower where it is on tick {@code age} after the hook. */
    private interface Pilot {
        Vec3 at(int age);
    }

    /** Cuts what the test needs into the rock of its hall. */
    private interface Dig {
        void in(ServerLevel level, int z);
    }

    /** A cable is hooked and the tower waits: a tow 9 blocks off on a line of 7.4 is not pulled in by it. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void hookingATowFurtherOffThanTheLineMovesItNowhere(GameTestHelper helper) {
        Vec3 lies = new Vec3(X + 5, FLOOR, middle(0));
        stage(helper, 0, hall(), lies.add(9, 0, 0), lies, null, stays(helper, lies, 40));
    }

    /** As above with a whole wall between the two: the tow is not put on its tower. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void hookingATowBehindAWallMovesItNowhere(GameTestHelper helper) {
        Vec3 lies = new Vec3(X + 5, FLOOR, middle(1));
        stage(helper, 1, walled(), lies.add(7, 0, 0), lies, null, stays(helper, lies, 40));
    }

    /**
     * The tower flies off from the far side of a wall one block thick, down the middle of a hall where the tow would
     * fit: the tow stays in its closed room, and is pulled along the wall at most.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aTowInAClosedRoomNeverComesThroughItsWall(GameTestHelper helper) {
        Vec3 lies = new Vec3(X + 5, FLOOR, middle(2));
        Vec3 start = lies.add(6, 0, 0);
        stage(
                helper,
                2,
                walled(),
                start,
                lies,
                age -> start.add(Math.min(20, age * SPEED), Math.min(2, age * SPEED), 0),
                (tower, towed, age) -> {
                    expect(
                            helper,
                            towed.getBoundingBox().maxX < X + 9.01,
                            "the tow came out of its closed room to %s, the tower at %s",
                            towed.position(),
                            tower.position());
                    return age > 100;
                });
    }

    /** The tower flies out of sight before its path is as long as the line: the tow is not set where it was hooked. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aTowerThatTurnsACornerRightAfterTheHookDrawsItsTowAfterIt(GameTestHelper helper) {
        int z = Z + 3 * STEP;
        // A bay on the hall's long side: the tower waits at its mouth and turns off behind its wall.
        Dig dig = (level, at) -> {
            hall().in(level, at);
            RoomCarver.carve(level, X + 1, X + 12, FLOOR, FLOOR + 6, at + 9, at + 10, Blocks.STONE);
        };
        Vec3 lies = new Vec3(X + 8, FLOOR, z + 5);
        Vec3 start = new Vec3(X + 15, FLOOR, z + 5);
        Vec3 turn = start.add(0, 0, 9);
        stage(
                helper,
                3,
                dig,
                start,
                lies,
                age -> age * SPEED <= 9 ? start.add(0, 0, age * SPEED) : turn.add(-Math.min(10, age * SPEED - 9), 0, 0),
                (tower, towed, age) -> {
                    if (age < 120) {
                        return false;
                    }
                    expect(
                            helper,
                            towed.getZ() > z + 10,
                            "the tow did not come round the wall, it is at %s",
                            towed.position());
                    return true;
                });
    }

    /**
     * The tower leaves a room by a shaft that only it fits and hovers in the middle of the hall over it, where the
     * tow would fit: the tow stays in the room.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aTowBelowANarrowWayDoesNotJumpOutOfIt(GameTestHelper helper) {
        int z = Z + 4 * STEP;
        Dig dig = (level, at) -> {
            RoomCarver.carve(level, X, X + 20, FLOOR - 1, FLOOR + 30, at, at + 12, Blocks.STONE);
            RoomCarver.carve(level, X + 1, X + 19, FLOOR, FLOOR + 4, at + 1, at + 11, Blocks.AIR);
            RoomCarver.carve(level, X + 10, X + 10, FLOOR + 5, FLOOR + 8, at + 6, at + 7, Blocks.AIR);
            RoomCarver.carve(level, X + 1, X + 19, FLOOR + 9, FLOOR + 29, at + 1, at + 11, Blocks.AIR);
        };
        Vec3 start = new Vec3(X + 10.5, FLOOR, z + 7);
        stage(
                helper,
                4,
                dig,
                start,
                start.add(-4, 0, 0),
                age -> start.add(0, Math.min(18, age * SPEED), 0),
                (tower, towed, age) -> {
                    expect(
                            helper,
                            towed.getBoundingBox().maxY < FLOOR + 5.01,
                            "the tow jumped out of the room by a shaft it does not fit, to %s",
                            towed.position());
                    return age > 120;
                });
    }

    /** A wall one block thick laid into the front of a tow's hull holds it: it does not come out on the far side. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aTowWithAThinWallLaidIntoItsHullDoesNotComeOutBeyondIt(GameTestHelper helper) {
        int row = X + 6;
        Vec3 lies = new Vec3(row - 1.3, FLOOR, middle(5));
        Vec3 start = lies.add(7, 0, 0);
        Watch watch = (tower, towed, age) -> {
            if (age == 1) {
                RoomCarver.carve(
                        (ServerLevel) towed.level(),
                        row,
                        row,
                        FLOOR,
                        FLOOR + 6,
                        Z + 5 * STEP + 1,
                        Z + 5 * STEP + WIDTH - 1,
                        Blocks.STONE);
            }
            expect(
                    helper,
                    towed.getX() < row,
                    "the tow came through the wall laid into it, to %s, the tower at %s",
                    towed.position(),
                    tower.position());
            if (age == 80) {
                // Nor when the cable comes off with the tower beyond the wall.
                PodTowing.detach(towed);
            }
            return age > 82;
        };
        stage(helper, 5, hall(), start, lies, age -> start.add(Math.min(20, age * SPEED), 0, 0), watch, true);
    }

    /**
     * A tower that a teleporter takes 20 blocks off brings its tow along, whole: in its sight, not in the next room.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aTeleportedTowerBringsItsTowAlongIntoItsSight(GameTestHelper helper) {
        int z = Z + 6 * STEP;
        // The tower arrives 3 from the wall of a closed room, which lies on the side that its tow was on.
        Dig dig = (level, at) -> {
            hall().in(level, at);
            RoomCarver.carve(level, X + 22, X + 22, FLOOR, FLOOR + 6, at + 1, at + WIDTH - 1, Blocks.STONE);
        };
        Vec3 lies = new Vec3(X + 4, FLOOR, z + 10);
        Vec3 start = lies.add(7, 0, 0);
        Vec3 there = new Vec3(X + 25.5, FLOOR, z + 10);
        stage(
                helper,
                6,
                dig,
                start,
                lies,
                age -> age < 10 ? start : there,
                (tower, towed, age) -> {
                    if (age < 12) {
                        return false;
                    }
                    double rope = TowTuning.DEFAULT.trailDistance(tower, towed);
                    expect(
                            helper,
                            towed.getBoundingBox().minX > X + 22.99
                                    && towed.position().distanceTo(there) <= rope + 0.1,
                            "the tower went to %s and its tow is at %s, on a line of %s",
                            there,
                            towed.position(),
                            rope);
                    return age > 40;
                },
                true);
    }

    /** A tower that is gone, and one that comes back to a tow behind a wall, move the tow nowhere. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aTowerThatIsLostAndOneThatIsHookedAgainLeaveTheTowWhereItIs(GameTestHelper helper) {
        Vec3 lies = new Vec3(X + 5, FLOOR, middle(7));
        Vec3 start = lies.add(7, 0, 0);
        stage(helper, 7, walled(), start, lies, null, (tower, towed, age) -> {
            if (age == 20) {
                // As after a reload: the link is there and the line's motion is not.
                PodTowing.detach(towed);
                PodTowing.attach(tower, towed);
            }
            if (age == 40) {
                tower.discard();
            }
            expect(helper, towed.position().distanceTo(lies) < 0.01, "moved to %s on tick %s", towed.position(), age);
            return age > 60;
        });
    }

    /**
     * A tug flies low over a cave floor strewn with rocks up to 3 high, its Hauler behind it on the ground: the
     * Hauler is drawn over and round them, in every one of eight caves. It used to leap over them to the tug.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 1200)
    public void aTowComesOverTheRocksOfACaveFloor(GameTestHelper helper) {
        rocks(helper, 8, 3, 3.2);
    }

    /** As above among steps one block high, with the tug on the ground: its line pulls the Hauler along, never up. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 1200)
    public void aTowComesOverTheStepsOfACaveFloor(GameTestHelper helper) {
        rocks(helper, 9, 1, 1);
    }

    /**
     * A tower whose rotor is off falls down a deep hall, 2.5 blocks a tick at the end of it: its tow falls after it,
     * never faster than a block a tick or than its tower does, and stays in the cable's reach.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aTowFallsNoFasterThanItsFallingTower(GameTestHelper helper) {
        int z = Z + 10 * STEP;
        int deep = 60;
        Dig dig = (level, at) -> {
            RoomCarver.carve(level, X, X + 20, FLOOR - 1, FLOOR + deep + 10, at, at + 12, Blocks.STONE);
            RoomCarver.carve(level, X + 1, X + 19, FLOOR, FLOOR + deep + 9, at + 1, at + 11, Blocks.AIR);
        };
        Vec3 start = new Vec3(X + 6, FLOOR + deep, z + 6);
        Vec3[] was = {start, start.add(7, 0, 0)};
        double[] speed = {0};
        double[] fastest = {0};
        stage(
                helper,
                10,
                dig,
                start,
                was[1],
                age -> {
                    speed[0] = age < 20 ? 0 : (speed[0] + 0.08) * 0.98;
                    return new Vec3(start.x, Math.max(FLOOR, was[0].y - speed[0]), start.z);
                },
                (tower, towed, age) -> {
                    double flown = tower.position().distanceTo(was[0]);
                    double step = towed.position().distanceTo(was[1]);
                    was[0] = tower.position();
                    was[1] = towed.position();
                    fastest[0] = Math.max(fastest[0], flown);
                    // The tow sees where its tower was put after its last tick, or before this one.
                    expect(
                            helper,
                            step <= Math.max(1, Math.max(flown, speed[0])) + EPSILON,
                            "the tow went %s in a tick, its tower %s",
                            step,
                            flown);
                    expect(
                            helper,
                            PodTowing.towed(tower).contains(towed),
                            "the tow is out of reach at %s, the tower at %s",
                            towed.position(),
                            tower.position());
                    if (age < 140) {
                        return false;
                    }
                    expect(
                            helper,
                            fastest[0] > 2,
                            "the tower fell %s in a tick only: this no longer tests it",
                            fastest[0]);
                    return true;
                },
                true);
    }

    /**
     * One flight after another through caves whose rocks are up to {@code most} high, the tug {@code over} the floor.
     */
    private static void rocks(GameTestHelper helper, int hall, int most, double over) {
        int z = Z + hall * STEP;
        Vec3 lies = new Vec3(X + 4, FLOOR, z + 10);
        int trip = (int) Math.ceil(26 / SPEED);
        int each = trip + 60;
        int[] cave = {-1};
        Vec3[] was = {lies};
        Dig dig = (level, at) -> {
            hall().in(level, at);
            RoomCarver.carve(level, X + 1, X + LENGTH - 1, FLOOR + 7, FLOOR + 9, at + 1, at + WIDTH - 1, Blocks.AIR);
            RandomSource random = RandomSource.create(2781L + ++cave[0]);
            for (int i = 0; i < 40; i++) {
                int x = X + 8 + random.nextInt(LENGTH - 9);
                int row = at + 5 + random.nextInt(11);
                RoomCarver.carve(level, x, x, FLOOR, FLOOR + random.nextInt(most), row, row, Blocks.STONE);
            }
        };
        Vec3 start = lies.add(7, over, 0);
        stage(
                helper,
                hall,
                dig,
                start,
                lies,
                age -> start.add(Math.min(26, (age + 1) % each * SPEED), 0, 0),
                (tower, towed, age) -> {
                    double step = towed.position().distanceTo(was[0]);
                    was[0] = towed.position();
                    expect(
                            helper,
                            step <= 1 + EPSILON && towed.level().noBlockCollision(towed, towed.getBoundingBox()),
                            "in cave %s the tow went %s in a tick to %s",
                            cave[0],
                            step,
                            towed.position());
                    if (age % each != each - 1) {
                        return false;
                    }
                    double gap = towed.position().distanceTo(tower.position());
                    double rope = TowTuning.DEFAULT.trailDistance(tower, towed);
                    expect(
                            helper,
                            gap <= rope + 0.5,
                            "in cave %s the tow is %s behind on a line of %s, at %s",
                            cave[0],
                            gap,
                            rope,
                            towed.position());
                    if (cave[0] == CAVES - 1) {
                        return true;
                    }
                    PodTowing.detach(towed);
                    dig.in((ServerLevel) towed.level(), z);
                    towed.setPos(lies);
                    was[0] = lies;
                    tower.setPos(start);
                    PodTowing.attach(tower, towed);
                    return false;
                },
                true);
    }

    private static double middle(int hall) {
        return Z + hall * STEP + WIDTH / 2.0;
    }

    /** One open hall. */
    private static Dig hall() {
        return (level, z) -> {
            RoomCarver.carve(level, X, X + LENGTH, FLOOR - 1, FLOOR + 7, z, z + WIDTH, Blocks.STONE);
            RoomCarver.carve(level, X + 1, X + LENGTH - 1, FLOOR, FLOOR + 6, z + 1, z + WIDTH - 1, Blocks.AIR);
        };
    }

    /** The hall with a wall one block thick right across it, 9 blocks in. */
    private static Dig walled() {
        return (level, z) -> {
            hall().in(level, z);
            RoomCarver.carve(level, X + 9, X + 9, FLOOR, FLOOR + 6, z + 1, z + WIDTH - 1, Blocks.STONE);
        };
    }

    private static Watch stays(GameTestHelper helper, Vec3 lies, int ticks) {
        return (tower, towed, age) -> {
            expect(
                    helper,
                    towed.position().distanceTo(lies) < 0.01,
                    "hooking the cable moved the tow from %s to %s, on tick %s",
                    lies,
                    towed.position(),
                    age);
            return age >= ticks;
        };
    }

    private static void stage(
            GameTestHelper helper, int hall, Dig dig, Vec3 start, Vec3 lies, @Nullable Pilot pilot, Watch watch) {
        stage(helper, hall, dig, start, lies, pilot, watch, false);
    }

    /**
     * A tug at {@code start} hooked to a wrecked Hauler at {@code lies}. The tug is where {@code pilot} puts it, or
     * waits. On every tick the wreck is out of the rock and has moved a block at most, unless the test puts rock or
     * the tower where they are not to be flown to ({@code staged}).
     */
    private static void stage(
            GameTestHelper helper,
            int hall,
            Dig dig,
            Vec3 start,
            Vec3 lies,
            @Nullable Pilot pilot,
            Watch watch,
            boolean staged) {
        ServerLevel level = TestLayers.level(helper, 1);
        int z = Z + hall * STEP;
        PodEntity[] pods = {null, null};
        Vec3[] was = {lies};
        List<BlockPos> chunks = new ArrayList<>();
        for (int x = X; x <= X + LENGTH + 8; x += 16) {
            for (int dz : new int[] {0, WIDTH}) {
                chunks.add(new BlockPos(Math.min(x, X + LENGTH), FLOOR, z + dz));
            }
        }
        int[] ready = {0};
        FarChunks.awaitEntityTicking(helper, level, chunks, index -> {
            if (++ready[0] < chunks.size()) {
                return;
            }
            dig.in(level, z);
            // Either may tick first: the wreck of every second hall is the older of the two.
            for (int i : hall % 2 == 0 ? new int[] {0, 1} : new int[] {1, 0}) {
                pods[i] = spawn(level, i == 0 ? Chassis.TUG : Chassis.HAULER, i == 0 ? start : lies);
                TestCleanups.onFinish(helper, pods[i]::discard);
            }
            pods[1].damageHull(pods[1].maxHull());
            PodTowing.attach(pods[0], pods[1]);
        });
        int[] age = {0};
        TestTicks.each(helper, () -> {
            if (ready[0] < chunks.size()) {
                return;
            }
            PodEntity tower = pods[0];
            PodEntity towed = pods[1];
            int tick = ++age[0];
            double step = towed.position().distanceTo(was[0]);
            was[0] = towed.position();
            if (!staged) {
                expect(
                        helper,
                        step <= 1 + EPSILON,
                        "the tow leapt %s blocks in tick %s to %s, the tower at %s",
                        step,
                        tick,
                        towed.position(),
                        tower.position());
                expect(
                        helper,
                        level.noBlockCollision(towed, towed.getBoundingBox()),
                        "the tow is in the rock at %s",
                        towed.position());
            }
            if (watch.at(tower, towed, tick)) {
                helper.succeed();
                return;
            }
            if (!tower.isRemoved()) {
                tower.setPos(pilot == null ? start : pilot.at(tick));
                tower.setDeltaMovement(Vec3.ZERO);
            }
        });
    }

    private static PodEntity spawn(ServerLevel level, Chassis chassis, Vec3 at) {
        PodEntity pod = TestEntities.create(PodRegistry.typeOf(chassis), level);
        pod.setPos(at);
        level.addFreshEntity(pod);
        return pod;
    }
}
