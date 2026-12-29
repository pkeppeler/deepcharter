package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.TowTuning;
import io.github.pkeppeler.deepcharter.repair.Teleports;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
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
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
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

    private static final int Z = 14336;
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
            RoomCarver.carve(level, X + 1, X + 12, FLOOR, FLOOR + 6, at + 9, at + 10, LayerBlocks.PACKED_SHALE);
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
            RoomCarver.carve(level, X, X + 20, FLOOR - 1, FLOOR + 30, at, at + 12, LayerBlocks.PACKED_SHALE);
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
                wall((ServerLevel) towed.level(), Z + 5 * STEP, row, row, LayerBlocks.PACKED_SHALE);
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
        stage(helper, 5, hall(), start, lies, east(start, 20), watch, true);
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
            wall(level, at, X + 22, X + 22, LayerBlocks.PACKED_SHALE);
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

    /** A tow held by a wall laid into its hull is free again once that wall is dug away, and follows its tower. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 300)
    public void aTowHeldByAWallInItsHullFollowsOnceTheWallIsDugAway(GameTestHelper helper) {
        int row = X + 6;
        int z = Z + 11 * STEP;
        Vec3 lies = new Vec3(row - 1.3, FLOOR, z + WIDTH / 2.0);
        Vec3 start = lies.add(7, 0, 0);
        int dug = 60;
        stage(
                helper,
                11,
                hall(),
                start,
                lies,
                age -> start.add(
                        age < dug ? Math.min(1.5, age * SPEED) : 1.5 + Math.min(16, (age - dug) * SPEED), 0, 0),
                (tower, towed, age) -> {
                    if (age == 1 || age == dug) {
                        Block block = age == 1 ? LayerBlocks.PACKED_SHALE : Blocks.AIR;
                        wall((ServerLevel) towed.level(), z, row, row, block);
                    }
                    if (age < dug) {
                        expect(helper, towed.getX() < row, "the tow came through the wall to %s", towed.position());
                        return false;
                    }
                    if (age < dug + 90) {
                        return false;
                    }
                    expect(
                            helper,
                            towed.getX() > row + 8,
                            "the tow did not follow once the wall was dug away, it is at %s",
                            towed.position());
                    return true;
                },
                true);
    }

    /**
     * A way that is wide enough but for one row of blocks at its roof, which the tug flies under: stone that lava and
     * water leave lets the tow through to the path beyond, as nobody can keep it clear (#2799), and any other block
     * stops it.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aTowPassesNoBlockButTheStoneThatLavaAndWaterMake(GameTestHelper helper) {
        rowAtTheRoof(helper, 13, Blocks.COBBLESTONE, true);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aTowStopsAtARowOfTheLayersOwnRock(GameTestHelper helper) {
        rowAtTheRoof(helper, 14, LayerBlocks.GREEN_SHALE, false);
    }

    private static void rowAtTheRoof(GameTestHelper helper, int hall, Block row, boolean passes) {
        int z = Z + hall * STEP;
        Dig dig = (level, at) -> {
            drift().in(level, at);
            RoomCarver.carve(level, X + 12, X + 12, FLOOR + 3, FLOOR + 3, at + 3, at + 6, row);
        };
        Vec3 lies = new Vec3(X + 4, FLOOR, z + 5);
        Vec3 start = lies.add(6, 0, 0);
        stage(
                helper,
                hall,
                dig,
                start,
                lies,
                east(start, 24),
                (tower, towed, age) -> {
                    if (!passes) {
                        expect(
                                helper,
                                towed.getBoundingBox().maxX < X + 12.01,
                                "the tow passed a row of %s, to %s",
                                row,
                                towed.position());
                    }
                    if (age < 120) {
                        return false;
                    }
                    expect(
                            helper,
                            !passes || towed.getX() > X + 22,
                            "the tow did not pass a row of %s, it is at %s",
                            row,
                            towed.position());
                    return true;
                },
                true);
    }

    /**
     * A wall of the layer's own rock holds a tow with lava's stone near it, on either side of the wall: that stone lets
     * a tow through itself, not through what stands beside it.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aWallHoldsATowThatLiesOnLavasStone(GameTestHelper helper) {
        wallBesideStone(helper, -1, 1);
    }

    /** As above with a wall two blocks thick. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aThickWallHoldsATowThatLiesOnLavasStone(GameTestHelper helper) {
        wallBesideStone(helper, -2, 2);
    }

    private static void wallBesideStone(GameTestHelper helper, int hall, int thick) {
        Dig dig = (level, at) -> {
            hall().in(level, at);
            wall(level, at, X + 9, X + 8 + thick, LayerBlocks.PACKED_SHALE);
            // One under the tow, and one in the way its hull would take on the tower's side.
            RoomCarver.carve(level, X + 5, X + 5, FLOOR - 1, FLOOR - 1, at + 10, at + 10, Blocks.COBBLESTONE);
            RoomCarver.carve(level, X + 14, X + 14, FLOOR, FLOOR, at + 10, at + 10, Blocks.COBBLESTONE);
        };
        Vec3 lies = new Vec3(X + 5, FLOOR, middle(hall));
        Vec3 start = lies.add(8, 0, 0);
        stage(
                helper,
                hall,
                dig,
                start,
                lies,
                east(start, 20),
                (tower, towed, age) -> {
                    expect(
                            helper,
                            towed.getBoundingBox().maxX < X + 9.01,
                            "the tow came through a wall of rock %s thick to %s, the tower at %s",
                            thick,
                            towed.position(),
                            tower.position());
                    return age > 100;
                },
                true);
    }

    /** A plug of lava's stone lets a tow through, and one with a single block of the layer's rock in it does not. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aPlugOfLavasStoneLetsATowThrough(GameTestHelper helper) {
        plug(helper, -3, Blocks.COBBLESTONE, true);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aPlugWithOneBlockOfRockInItHoldsATow(GameTestHelper helper) {
        plug(helper, -4, LayerBlocks.PACKED_SHALE, false);
    }

    private static void plug(GameTestHelper helper, int hall, Block one, boolean passes) {
        Dig dig = (level, at) -> {
            drift().in(level, at);
            RoomCarver.carve(level, X + 12, X + 13, FLOOR, FLOOR + 3, at + 3, at + 6, Blocks.COBBLESTONE);
            RoomCarver.carve(level, X + 13, X + 13, FLOOR + 1, FLOOR + 1, at + 4, at + 4, one);
        };
        Vec3 lies = new Vec3(X + 4, FLOOR, Z + hall * STEP + 5);
        Vec3 start = lies.add(6, 0, 0);
        stage(
                helper,
                hall,
                dig,
                start,
                lies,
                east(start, 24),
                (tower, towed, age) -> {
                    if (age < 120) {
                        return false;
                    }
                    expect(
                            helper,
                            passes ? towed.getX() > X + 20 : towed.getBoundingBox().maxX < X + 12.01,
                            "a tow behind a plug with a block of %s in it is at %s",
                            one,
                            towed.position());
                    return true;
                },
                true);
    }

    /** A plug of lava's stone longer than a tow goes at once holds it. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aPlugOfLavasStoneTooLongForALeapHoldsATow(GameTestHelper helper) {
        int hall = -6;
        Dig dig = (level, at) -> {
            drift().in(level, at);
            RoomCarver.carve(level, X + 12, X + 22, FLOOR, FLOOR + 3, at + 3, at + 6, Blocks.COBBLESTONE);
        };
        Vec3 lies = new Vec3(X + 4, FLOOR, Z + hall * STEP + 5);
        Vec3 start = lies.add(6, 0, 0);
        stage(
                helper,
                hall,
                dig,
                start,
                lies,
                east(start, 28),
                (tower, towed, age) -> {
                    expect(
                            helper,
                            towed.getBoundingBox().maxX < X + 12.01,
                            "the tow went through 11 blocks of stone at once, to %s",
                            towed.position());
                    return age > 140;
                },
                true);
    }

    /**
     * Lava's stone fills the bend from a tunnel into a shaft. The way through it is along the tunnel first and then up:
     * straight up, over the tunnel, is the layer's own rock.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aTowPassesABendFullOfLavasStone(GameTestHelper helper) {
        int hall = -7;
        Dig dig = (level, at) -> {
            RoomCarver.carve(level, X, X + 18, FLOOR - 1, FLOOR + 26, at, at + 9, LayerBlocks.PACKED_SHALE);
            RoomCarver.carve(level, X + 1, X + 15, FLOOR, FLOOR + 3, at + 3, at + 6, Blocks.AIR);
            RoomCarver.carve(level, X + 12, X + 15, FLOOR, FLOOR + 25, at + 3, at + 6, Blocks.AIR);
            RoomCarver.carve(level, X + 12, X + 15, FLOOR, FLOOR + 3, at + 3, at + 6, Blocks.COBBLESTONE);
        };
        Vec3 lies = new Vec3(X + 4, FLOOR, Z + hall * STEP + 5);
        Vec3 start = lies.add(6, 0, 0);
        stage(
                helper,
                hall,
                dig,
                start,
                lies,
                age -> start.add(Math.min(4, age * SPEED), Math.clamp(age * SPEED - 4, 0, 20), 0),
                (tower, towed, age) -> {
                    if (age < 120) {
                        return false;
                    }
                    expect(
                            helper,
                            towed.getY() > FLOOR + 8,
                            "the tow did not come round a bend full of stone, it is at %s, the tower at %s",
                            towed.position(),
                            tower.position());
                    return true;
                },
                true);
    }

    /**
     * A ridge half a block high lies across a hall: low enough for a tow to be over its edge in one step. The tow goes
     * on over it, and does not sink back to try again for ever.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 300)
    public void aTowComesOverARidgeThatOneStepClears(GameTestHelper helper) {
        int hall = -8;
        Dig dig = (level, at) -> {
            hall().in(level, at);
            RoomCarver.carve(level, X + 12, X + 12, FLOOR, FLOOR, at + 1, at + WIDTH - 1, Blocks.STONE_SLAB);
        };
        Vec3 lies = new Vec3(X + 5, FLOOR, middle(hall));
        Vec3 start = lies.add(7, 0, 0);
        stage(helper, hall, dig, start, lies, east(start, 20), (tower, towed, age) -> {
            if (age < 160) {
                return false;
            }
            expect(
                    helper,
                    towed.getX() > X + 22,
                    "the tow did not come over the ridge, it is at %s, the tower at %s",
                    towed.position(),
                    tower.position());
            return true;
        });
    }

    /** A tower that falls almost four blocks in a tick under its tow's floor pulls the tow through no floor. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aTowComesThroughNoFloorAfterAFallingTower(GameTestHelper helper) {
        int hall = -5;
        Dig dig = (level, at) -> {
            RoomCarver.carve(level, X, X + 20, FLOOR - 14, FLOOR + 5, at, at + 12, LayerBlocks.PACKED_SHALE);
            RoomCarver.carve(level, X + 1, X + 19, FLOOR, FLOOR + 4, at + 1, at + 11, Blocks.AIR);
            RoomCarver.carve(level, X + 1, X + 19, FLOOR - 13, FLOOR - 2, at + 1, at + 11, Blocks.AIR);
        };
        Vec3 lies = new Vec3(X + 10, FLOOR, Z + hall * STEP + 6);
        // A Mole is lower than such a step less the floor, and hangs its whole line over the tower.
        Vec3 start = lies.add(0, -TowTuning.DEFAULT.trailDistance(Chassis.TUG, Chassis.MOLE), 0);
        stage(
                helper,
                hall,
                dig,
                start,
                lies,
                Chassis.MOLE,
                age -> start.add(0, -3.95 * Math.clamp(age - 10, 0, 1), 0),
                (tower, towed, age) -> {
                    expect(
                            helper,
                            towed.getY() > FLOOR - 0.01,
                            "the tow went through its floor to %s, the tower at %s",
                            towed.position(),
                            tower.position());
                    return age > 60;
                },
                true);
    }

    /**
     * A teleporter takes a tower a kilometre off in its own level. The chunks round the tow tick on until the pilot's
     * client has answered, a tick at least, and in that tick the tow comes along.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aTeleporterThatTakesATowerFarOffBringsItsTowAlong(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        int near = X + 64;
        int far = near + 1000;
        Vec3 lies = new Vec3(near + 5, FLOOR, Z + 10);
        Vec3 landing = new Vec3(far + 20, FLOOR, Z + 10);
        List<BlockPos> chunks = new ArrayList<>(columns(near, Z));
        chunks.addAll(columns(far, Z));
        PodEntity[] pods = {null, null};
        int[] ready = {0};
        FarChunks.awaitEntityTicking(helper, level, chunks, index -> {
            if (++ready[0] < chunks.size()) {
                return;
            }
            for (int room : new int[] {near, far}) {
                RoomCarver.carve(
                        level, room, room + LENGTH, FLOOR - 1, FLOOR + 7, Z, Z + WIDTH, LayerBlocks.PACKED_SHALE);
                RoomCarver.carve(
                        level, room + 1, room + LENGTH - 1, FLOOR, FLOOR + 6, Z + 1, Z + WIDTH - 1, Blocks.AIR);
            }
            pods[0] = spawn(level, Chassis.TUG, lies.add(7, 0, 0));
            pods[1] = spawn(level, Chassis.HAULER, lies);
            for (PodEntity pod : pods) {
                TestCleanups.onFinish(helper, pod::discard);
            }
            PodTowing.attach(pods[0], pods[1]);
        });
        int[] age = {0};
        TestTicks.each(helper, () -> {
            if (ready[0] < chunks.size()) {
                return;
            }
            int tick = ++age[0];
            if (tick == 5) {
                expect(
                        helper,
                        Teleports.arrive(pods[0], level, landing)
                                .filter(pods[0]::equals)
                                .isPresent(),
                        "the tower did not arrive");
            }
            if (tick == 6) {
                expect(
                        helper,
                        pods[1].position().distanceTo(landing) < PodTowing.reach(),
                        "the tow should be with its tower at %s one tick later, it is at %s",
                        landing,
                        pods[1].position());
            }
            if (tick == 30) {
                expect(
                        helper,
                        PodTowing.towed(pods[0]).contains(pods[1]) && !pods[1].isRemoved(),
                        "the tow should still be on its cable, it is at %s",
                        pods[1].position());
                helper.succeed();
            }
        });
    }

    /**
     * Two kinds of block hold a tow, with lava over one, and the pilot reads that it is rubble with lava at it. Once
     * one kind is broken the pilot reads the name of the other, and once the lava is plugged no more of lava.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 500)
    public void aStuckTowNamesWhatStillHoldsIt(GameTestHelper helper) {
        int hall = 16;
        int z = Z + hall * STEP;
        Dig dig = (level, at) -> {
            drift().in(level, at);
            RoomCarver.carve(level, X + 12, X + 12, FLOOR + 3, FLOOR + 3, at + 3, at + 4, LayerBlocks.GREEN_SHALE);
            RoomCarver.carve(level, X + 12, X + 12, FLOOR + 3, FLOOR + 3, at + 5, at + 6, LayerBlocks.PACKED_SHALE);
            RoomCarver.carve(level, X + 12, X + 12, FLOOR + 4, FLOOR + 4, at + 5, at + 5, Blocks.LAVA);
        };
        Vec3 lies = new Vec3(X + 4, FLOOR, z + 5);
        Vec3 start = lies.add(6, 0, 0);
        MockPlayer pilot = MockPlayers.join(helper, "names-the-block");
        int broken = 60;
        int again = TowTuning.DEFAULT.stuckRepeatTicks() + 10;
        stage(helper, hall, dig, start, lies, east(start, 9.2), (tower, towed, age) -> {
            if (age == 1) {
                board(helper, pilot, tower, start);
            }
            ServerLevel level = (ServerLevel) tower.level();
            if (age == broken) {
                expectLastStuck(helper, pilot, "stuck_on_lava", "message.deepcharter.towing.rubble");
                // Not with the carver, which seals what runs in beside the cells it cuts.
                level.removeBlock(new BlockPos(X + 12, FLOOR + 3, z + 3), false);
                level.removeBlock(new BlockPos(X + 12, FLOOR + 3, z + 4), false);
            }
            if (age == broken + again) {
                expectLastStuck(helper, pilot, "stuck_on_lava", LayerBlocks.PACKED_SHALE.getDescriptionId());
                RoomCarver.carve(level, X + 12, X + 12, FLOOR + 4, FLOOR + 4, z + 5, z + 5, LayerBlocks.PACKED_SHALE);
            }
            if (age < broken + 2 * again) {
                return false;
            }
            expectLastStuck(helper, pilot, "stuck_on", LayerBlocks.PACKED_SHALE.getDescriptionId());
            pilot.leave();
            return true;
        });
    }

    /**
     * The last line on a stuck tow that {@code pilot} read is {@code line} and names {@code block}, by its lang key.
     */
    private static void expectLastStuck(GameTestHelper helper, MockPlayer pilot, String line, String block) {
        pilot.readSent();
        TranslatableContents last = pilot.actionBarMessages().stream()
                .map(Component::getContents)
                .filter(TranslatableContents.class::isInstance)
                .map(TranslatableContents.class::cast)
                .filter(told -> told.getKey().startsWith("message.deepcharter.towing.stuck"))
                .reduce((before, after) -> after)
                .orElseThrow(() -> helper.assertionException("the pilot read of no stuck tow"));
        expect(
                helper,
                last.getKey().equals("message.deepcharter.towing." + line)
                        && last.getArgs()[0] instanceof Component name
                        && name.getContents() instanceof TranslatableContents named
                        && named.getKey().equals(block),
                "the pilot should have read %s of %s, not %s of %s",
                line,
                block,
                last.getKey(),
                List.of(last.getArgs()));
    }

    /**
     * A tower that a teleporter sets into a place too small for its tow leaves it where it was, off the cable, and the
     * pilot is told.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aTeleportedTowerWithNoRoomForItsTowPartsTheCable(GameTestHelper helper) {
        int z = Z + 12 * STEP;
        Vec3 lies = new Vec3(X + 4, FLOOR, z + 10);
        Vec3 start = lies.add(7, 0, 0);
        Vec3 there = new Vec3(X + 33.5, FLOOR, z + 10.5);
        Dig dig = (level, at) -> {
            hall().in(level, at);
            RoomCarver.carve(level, X + 26, X + LENGTH, FLOOR, FLOOR + 7, at, at + WIDTH, LayerBlocks.PACKED_SHALE);
            RoomCarver.carve(level, X + 33, X + 33, FLOOR, FLOOR + 1, at + 10, at + 10, Blocks.AIR);
        };
        MockPlayer pilot = MockPlayers.join(helper, "no-room-pilot");
        MockPlayer aboard = MockPlayers.join(helper, "no-room-aboard");
        stage(helper, 12, dig, start, lies, age -> age < 10 ? start : there, (tower, towed, age) -> {
            if (age == 1) {
                board(helper, pilot, tower, start);
                board(helper, aboard, towed, lies);
            }
            expect(
                    helper,
                    towed.position().distanceTo(lies) < 0.01,
                    "on tick %s the tow left its place for %s, the tower at %s, on a cable %s",
                    age,
                    towed.position(),
                    tower.position(),
                    PodTowing.isTowed(towed));
            if (age < 20) {
                return false;
            }
            expect(helper, !PodTowing.isTowed(towed), "the cable should have parted");
            BlockPos left = BlockPos.containing(lies);
            for (MockPlayer rider : List.of(pilot, aboard)) {
                rider.readSent();
                expect(
                        helper,
                        rider.actionBarMessages().stream()
                                .anyMatch(line -> line.getContents() instanceof TranslatableContents told
                                        && told.getKey().equals("message.deepcharter.towing.parted")
                                        && List.of(told.getArgs())
                                                .equals(List.of(left.getX(), left.getY(), left.getZ()))),
                        "%s should have read where the tow was left",
                        rider.player().getScoreboardName());
                expect(
                        helper,
                        rider.chatMessages().stream()
                                .anyMatch(line -> line.getContents() instanceof TranslatableContents told
                                        && told.getKey().equals("message.deepcharter.towing.parted")),
                        "%s should find it in chat too",
                        rider.player().getScoreboardName());
            }
            aboard.leave();
            pilot.leave();
            return true;
        });
    }

    /**
     * A tug flies low over a cave floor strewn with rocks up to 3 high, its Hauler behind it on the ground: the
     * Hauler is drawn over and round them, in every one of eight caves.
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
            RoomCarver.carve(level, X, X + 20, FLOOR - 1, FLOOR + deep + 10, at, at + 12, LayerBlocks.PACKED_SHALE);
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
                    expect(
                            helper,
                            towed.level().noBlockCollision(towed, towed.getBoundingBox()),
                            "the tow fell into the floor, to %s",
                            towed.position());
                    if (age < 140) {
                        return false;
                    }
                    expect(
                            helper,
                            Math.abs(towed.getY() - tower.getY()) < 0.1 && Math.abs(tower.getY() - FLOOR) < 0.1,
                            "the tow should lie beside its fallen tower, it is at %s and the tower at %s",
                            towed.position(),
                            tower.position());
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
     * The tower leaves its tow in a room under a shaft that only the tower fits and flies on, past where the tow looks
     * for it. The tow stays in the room, and the crew can read how far off it is. When the tower comes back for it, it
     * follows again by itself.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 400)
    public void aTowLeftFarBehindFollowsAgainWhenItsTowerComesBack(GameTestHelper helper) {
        int z = Z + 15 * STEP;
        int high = 42;
        Dig dig = (level, at) -> {
            RoomCarver.carve(level, X, X + 30, FLOOR - 1, FLOOR + high + 4, at, at + 12, LayerBlocks.PACKED_SHALE);
            RoomCarver.carve(level, X + 1, X + 29, FLOOR, FLOOR + 4, at + 1, at + 11, Blocks.AIR);
            RoomCarver.carve(level, X + 10, X + 10, FLOOR + 5, FLOOR + high + 3, at + 6, at + 7, Blocks.AIR);
        };
        Vec3 start = new Vec3(X + 10.5, FLOOR, z + 7);
        int turn = (int) Math.ceil(high / SPEED) + 40;
        int down = turn + (int) Math.ceil(high / SPEED);
        stage(
                helper,
                15,
                dig,
                start,
                start.add(-4, 0, 0),
                age -> age < turn
                        ? start.add(0, Math.min(high, age * SPEED), 0)
                        : start.add(
                                Math.clamp((age - down) * SPEED, 0, 15), Math.max(0, high - (age - turn) * SPEED), 0),
                (tower, towed, age) -> {
                    expect(
                            helper,
                            towed.getBoundingBox().maxY < FLOOR + 5.01,
                            "the tow left the room by a shaft it does not fit, to %s",
                            towed.position());
                    if (age == turn) {
                        double told = PodTowing.farTow(tower)
                                .map(PodTowing.FarTow::blocks)
                                .orElse(0.0);
                        expect(helper, told > 36, "the crew should read of a tow left 36 blocks behind, not %s", told);
                    }
                    if (age < down + 100) {
                        return false;
                    }
                    expect(
                            helper,
                            towed.getX() > start.x + 5
                                    && PodTowing.farTow(tower).isEmpty(),
                            "the tow should follow its tower to %s again, it is at %s",
                            tower.position(),
                            towed.position());
                    return true;
                });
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
                RoomCarver.carve(level, x, x, FLOOR, FLOOR + random.nextInt(most), row, row, LayerBlocks.PACKED_SHALE);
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

    /** The places whose chunks a hall from {@code x}, {@code z} lies in. */
    private static List<BlockPos> columns(int x, int z) {
        List<BlockPos> columns = new ArrayList<>();
        for (int at = x; at <= x + LENGTH + 8; at += 16) {
            for (int dz : new int[] {0, WIDTH}) {
                columns.add(new BlockPos(Math.min(at, x + LENGTH), FLOOR, z + dz));
            }
        }
        return columns;
    }

    /** A tower that flies east from {@code start} for {@code blocks}, and waits there. */
    private static Pilot east(Vec3 start, double blocks) {
        return age -> start.add(Math.min(blocks, age * SPEED), 0, 0);
    }

    private static void board(GameTestHelper helper, MockPlayer player, PodEntity pod, Vec3 at) {
        player.teleportTo((ServerLevel) pod.level(), at, 0f, 0f);
        expect(helper, player.player().startRiding(pod, true, false), "a player could not board at %s", at);
    }

    private static double middle(int hall) {
        return Z + hall * STEP + WIDTH / 2.0;
    }

    /** One open hall. */
    private static Dig hall() {
        return (level, z) -> {
            RoomCarver.carve(level, X, X + LENGTH, FLOOR - 1, FLOOR + 7, z, z + WIDTH, LayerBlocks.PACKED_SHALE);
            RoomCarver.carve(level, X + 1, X + LENGTH - 1, FLOOR, FLOOR + 6, z + 1, z + WIDTH - 1, Blocks.AIR);
        };
    }

    /** A drift 4 wide and 4 high along x, closed at both ends. */
    private static Dig drift() {
        return (level, z) -> {
            RoomCarver.carve(level, X, X + LENGTH, FLOOR - 1, FLOOR + 5, z, z + 9, LayerBlocks.PACKED_SHALE);
            RoomCarver.carve(level, X + 1, X + LENGTH - 1, FLOOR, FLOOR + 3, z + 3, z + 6, Blocks.AIR);
        };
    }

    /** Fills the hall at {@code z} with {@code block} from side to side, from {@code fromX} to {@code toX}. */
    private static void wall(ServerLevel level, int z, int fromX, int toX, Block block) {
        RoomCarver.carve(level, fromX, toX, FLOOR, FLOOR + 6, z + 1, z + WIDTH - 1, block);
    }

    /** The hall with a wall one block thick right across it, 9 blocks in. */
    private static Dig walled() {
        return (level, z) -> {
            hall().in(level, z);
            wall(level, z, X + 9, X + 9, LayerBlocks.PACKED_SHALE);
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
        stage(helper, hall, dig, start, lies, Chassis.HAULER, pilot, watch, staged);
    }

    private static void stage(
            GameTestHelper helper,
            int hall,
            Dig dig,
            Vec3 start,
            Vec3 lies,
            Chassis wreck,
            @Nullable Pilot pilot,
            Watch watch,
            boolean staged) {
        ServerLevel level = TestLayers.level(helper, 1);
        int z = Z + hall * STEP;
        PodEntity[] pods = {null, null};
        Vec3[] was = {lies};
        List<BlockPos> chunks = columns(X, z);
        int[] ready = {0};
        FarChunks.awaitEntityTicking(helper, level, chunks, index -> {
            if (++ready[0] < chunks.size()) {
                return;
            }
            dig.in(level, z);
            // Either may tick first: the wreck of every second hall is the older of the two.
            for (int i : hall % 2 == 0 ? new int[] {0, 1} : new int[] {1, 0}) {
                pods[i] = spawn(level, i == 0 ? Chassis.TUG : wreck, i == 0 ? start : lies);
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
