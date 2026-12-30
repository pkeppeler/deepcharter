package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.BACK;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD_LEFT;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD_RIGHT;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.RIGHT;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.colony.plinth.PlinthBlockEntity;
import io.github.pkeppeler.deepcharter.colony.plinth.PlinthRegistry;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.BuriedScrap;
import io.github.pkeppeler.deepcharter.ore.Find;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.ore.GasHazard;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodDrill;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.pod.TowTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.test.support.Arrival;
import io.github.pkeppeler.deepcharter.test.support.CueLines;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.FindBlocks;
import io.github.pkeppeler.deepcharter.test.support.HoldLoads;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.OddPods;
import io.github.pkeppeler.deepcharter.test.support.OreBlocks;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.Arrays;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for pod drilling, driven by a mock pilot's input in layer_1 (and layer_2, for the
 * last crust). Each test has its own X, so the blocks it changes never touch another test's.
 * Layer 1 is crust at y 0-2, stone at y 3-102, then air up to the ceiling row at y 191.
 */
public class PodDrillTest {
    /**
     * Server ticks a test needs once its far chunk ticks entities. Anything about what a pod does is timed in the
     * pod's own {@code tickCount}, and the longest bore here is under 700 pod ticks: a test that passes ends at
     * once, so the margin costs nothing.
     */
    private static final int DRILL_MARGIN_TICKS = 1000;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + DRILL_MARGIN_TICKS;
    private static final int Z = 3000;
    private static final int FLOOR = TestLayers.worldY(1, 60);
    private static final float EAST = -90f;
    /** The columns of the alignment tests, 64 apart. */
    private static final int ALIGN_X = 9300;

    /**
     * A mock pilot, and the pod it sits in once the far chunk ticks entities. The pilot joins and moves there at
     * once, which keeps the chunk loaded; {@link #pod} arrives when the chunk ticks, so a callback must check
     * {@link Arrival#isPresent} before it reads the pod.
     */
    private static final class Rig {
        private final MockPlayer pilot;
        private final Arrival<PodEntity> pod = new Arrival<>("pod", "the far chunk ticks");

        private Rig(MockPlayer pilot) {
            this.pilot = pilot;
        }

        /** Like the longer {@code await}, with nothing to do to the pod first. */
        static Rig await(GameTestHelper helper, ServerLevel level, Vec3 at, float yaw, String name, Input input) {
            return await(helper, level, at, yaw, name, input, pod -> {});
        }

        /**
         * Must be called from the test method. When {@code at} ticks entities it seats the pilot in a new pod, runs
         * {@code prepare} on the pod, then applies {@code input}.
         */
        static Rig await(
                GameTestHelper helper,
                ServerLevel level,
                Vec3 at,
                float yaw,
                String name,
                Input input,
                Consumer<PodEntity> prepare) {
            MockPlayer pilot = MockPlayers.join(helper, name);
            pilot.teleportTo(level, at, yaw, 0f);
            Rig rig = new Rig(pilot);
            FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(at), () -> {
                PodEntity pod = TestEntities.create(PodRegistry.POD, level);
                pod.setPos(at);
                // The pod faces where the test says; the pilot's own view does not steer it.
                pod.setYRot(yaw);
                level.addFreshEntity(pod);
                if (!pilot.player().startRiding(pod)) {
                    throw failure(helper, "the pilot could not mount the pod");
                }
                prepare.accept(pod);
                pilot.setInput(input);
                rig.pod.set(pod);
            });
            return rig;
        }
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aDownwardBoreIsExactlyTwoByTwoByN(GameTestHelper helper) {
        int x = 3000;
        int floor = FLOOR;
        int n = 3;
        ServerLevel level = TestLayers.level(helper, 1);
        room(level, x, floor, 4);
        // Off the block grid on purpose: the pod must centre itself, and bore the nearest 2 x 2.
        Rig rig = Rig.await(helper, level, new Vec3(x + 0.3, floor, Z + 0.8), 0f, "drill-bore", SPRINT);
        boolean[] released = {false};
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            PodEntity pod = rig.pod.get();
            if (!released[0] && count(level, x - 1, x, floor - n, floor - 1, Z, Z + 1, Blocks.AIR) == 4 * n) {
                rig.pilot.releaseInput();
                released[0] = true;
            }
            // Landed: the pod has sunk into the bore and rests on its floor.
            if (released[0] && pod.onGround() && pod.getY() < floor - n + 0.1) {
                // Bore x in {x-1, x}, z in {Z, Z+1}, y in {floor-n .. floor-1}: nothing else may have changed.
                for (int bx = x - 4; bx <= x + 3; bx++) {
                    for (int bz = Z - 4; bz <= Z + 4; bz++) {
                        for (int by = floor - n - 1; by < floor; by++) {
                            boolean inBore = bx >= x - 1 && bx <= x && bz >= Z && bz <= Z + 1 && by >= floor - n;
                            boolean air = level.getBlockState(new BlockPos(bx, by, bz))
                                    .isAir();
                            if (air != inBore) {
                                throw failure(
                                        helper,
                                        "block (%d,%d,%d) is %s, expected %s",
                                        bx,
                                        by,
                                        bz,
                                        air ? "air" : "solid",
                                        inBore ? "air" : "solid");
                            }
                        }
                    }
                }
                if (Math.abs(pod.getX() - x) > 0.01 || Math.abs(pod.getZ() - (Z + 1)) > 0.01) {
                    throw failure(
                            helper,
                            "the pod should end centred in its bore at (%d, %d), it is at %s",
                            x,
                            Z + 1,
                            pod.position());
                }
                pod.discard();
                helper.succeed();
            }
        });
    }

    /**
     * The pod faces 35 degrees off east at the wall: it turns to the grid before the bore, then bores straight. W
     * alone up to the wall, so it meets the wall still 35 off; once the drill engages, D is held too, turning away from
     * east, and the drill must override it.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aSidewaysBoreTurnsThePodToTheGridFirst(GameTestHelper helper) {
        int x = ALIGN_X;
        int floor = FLOOR;
        int height = Chassis.MOLE.boreHeight();
        ServerLevel level = TestLayers.level(helper, 1);
        room(level, x, floor, 4);
        wall(level, x + 2, x + 5, Z, floor, floor + 10);
        Rig rig =
                Rig.await(helper, level, new Vec3(x + 0.3, floor, Z + 0.3), EAST + 35f, "drill-turns-to-grid", FORWARD);
        boolean[] turning = {false};
        boolean[] turnKeyHeld = {false};
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            PodEntity pod = rig.pod.get();
            if (pod.drilling() && !turnKeyHeld[0]) {
                rig.pilot.setInput(FORWARD_RIGHT);
                turnKeyHeld[0] = true;
            }
            // The pod slides along the wall while it turns, so the slab is wherever it ends: any two columns of the
            // wall's face.
            boolean bored =
                    count(level, x + 2, x + 2, floor, floor + height - 1, Z - 3, Z + 3, Blocks.AIR) == 2 * height;
            if (pod.drilling() && pod.getYRot() != EAST) {
                turning[0] = true;
                if (bored) {
                    throw failure(helper, "the slab was bored while the pod was still turned to %s", pod.getYRot());
                }
            }
            if (bored) {
                if (pod.getYRot() != EAST) {
                    throw failure(
                            helper, "the bore should leave the pod on the grid, facing east, yaw %s", pod.getYRot());
                }
                if (!turning[0]) {
                    throw failure(helper, "the pod never showed a turn to the grid before the bore");
                }
                pod.discard();
                helper.succeed();
            }
        });
    }

    /** Sprint alone drills down; the pod ends up facing the nearest compass direction, not the way it was left. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aDownwardBoreTurnsThePodToTheNearestCardinal(GameTestHelper helper) {
        int x = ALIGN_X + 64;
        int floor = FLOOR;
        ServerLevel level = TestLayers.level(helper, 1);
        room(level, x, floor, 4);
        Rig rig = Rig.await(helper, level, new Vec3(x + 0.3, floor, Z + 0.8), 20f, "drill-down-turns", SPRINT);
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            PodEntity pod = rig.pod.get();
            if (count(level, x - 1, x, floor - 1, floor - 1, Z, Z + 1, Blocks.AIR) == 4) {
                if (pod.getYRot() != 0f) {
                    throw failure(helper, "the pod should face the nearest cardinal (south), yaw %s", pod.getYRot());
                }
                pod.discard();
                helper.succeed();
            }
        });
    }

    /** Back is for reversing out of trouble: it never drills, and never turns the pod to face the wall behind it. */
    @GameTest(maxTicks = MAX_TICKS)
    public void backingIntoARockNeverDrillsOrTurns(GameTestHelper helper) {
        int x = ALIGN_X + 128;
        int floor = FLOOR;
        ServerLevel level = TestLayers.level(helper, 1);
        room(level, x, floor, 4);
        wall(level, x + 2, x + 5, Z, floor, floor + 10);
        float west = 90f;
        Rig rig = Rig.await(helper, level, new Vec3(x + 0.3, floor, Z + 0.3), west, "drill-back", BACK);
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            PodEntity pod = rig.pod.get();
            if (pod.drilling() || pod.getYRot() != west) {
                throw failure(
                        helper, "reversing drilled (%s) or turned the pod (yaw %s)", pod.drilling(), pod.getYRot());
            }
            if (pod.tickCount > 80) {
                if (count(level, x + 2, x + 5, floor, floor + 10, Z - 3, Z + 3, Blocks.AIR) != 0) {
                    throw failure(helper, "the wall behind the reversing pod was bored");
                }
                pod.discard();
                helper.succeed();
            }
        });
    }

    /** Between two walls the pod straightens to the grid and A and D cannot turn it: tunnels stay straight. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodInATightBoreStraightensAndIgnoresSteering(GameTestHelper helper) {
        int x = ALIGN_X + 192;
        int floor = FLOOR;
        ServerLevel level = TestLayers.level(helper, 1);
        room(level, x, floor, 4);
        box(level, x - 2, x - 2, floor, floor + 4, Z - 3, Z + 3, Blocks.STONE);
        box(level, x + 1, x + 1, floor, floor + 4, Z - 3, Z + 3, Blocks.STONE);
        Rig rig = Rig.await(helper, level, new Vec3(x, floor, Z - 2.5), 25f, "drill-tight-bore", FORWARD_LEFT);
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            PodEntity pod = rig.pod.get();
            if (pod.tickCount > 8) {
                if (pod.getYRot() != 0f) {
                    throw failure(
                            helper,
                            "in a bore as wide as the pod it should stand square to it, yaw %s at %s",
                            pod.getYRot(),
                            pod.position());
                }
                pod.discard();
                helper.succeed();
            }
        });
    }

    /**
     * In a pod-wide bore one press of D turns the pod a quarter to the next compass direction, and W then bores that
     * branch.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPressOfDInATightBoreTurnsAQuarterAndWBoresTheBranch(GameTestHelper helper) {
        int x = ALIGN_X + 256;
        int floor = FLOOR;
        int height = Chassis.MOLE.boreHeight();
        ServerLevel level = TestLayers.level(helper, 1);
        room(level, x, floor, 4);
        box(level, x - 2, x - 2, floor, floor + 4, Z - 3, Z + 3, Blocks.STONE);
        box(level, x + 1, x + 1, floor, floor + 4, Z - 3, Z + 3, Blocks.STONE);
        // Facing south, square in the corridor; D is pressed for two ticks once it stands. D turns clockwise, so the
        // next compass direction is west; the turn is under way after the key is let go. The pod faces open side
        // space once turned, so a held D would go on steering freely there, as it does anywhere out of a bore.
        Rig rig = Rig.await(helper, level, new Vec3(x, floor, Z - 2.5), 0f, "drill-branch", Input.EMPTY);
        float west = 90f;
        boolean[] drove = {false};
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            PodEntity pod = rig.pod.get();
            // Landed first: a bore holds a pod that stands on the ground.
            if (pod.tickCount == 5) {
                rig.pilot.setInput(RIGHT);
            }
            if (pod.tickCount == 7) {
                rig.pilot.releaseInput();
            }
            if (pod.tickCount == 30) {
                if (pod.getYRot() != west) {
                    throw failure(
                            helper, "one press of D should turn the pod a quarter to the west, yaw %s", pod.getYRot());
                }
                rig.pilot.setInput(FORWARD);
                drove[0] = true;
            }
            if (drove[0]
                    && count(level, x - 2, x - 2, floor, floor + height - 1, Z - 3, Z + 3, Blocks.AIR) == 2 * height) {
                if (pod.getYRot() != west) {
                    throw failure(helper, "the branch should leave the pod facing west, yaw %s", pod.getYRot());
                }
                pod.discard();
                helper.succeed();
            }
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void drillingSidewaysNeedsGroundUnderThePod(GameTestHelper helper) {
        int x = 3064;
        int floor = FLOOR;
        int height = Chassis.MOLE.boreHeight();
        ServerLevel level = TestLayers.level(helper, 1);
        room(level, x, floor, 4);
        wall(level, x + 2, x + 5, Z, floor, floor + 10);
        // A wall of stone two blocks east, and a pod that starts four blocks up: it meets the wall while falling.
        Rig rig = Rig.await(helper, level, new Vec3(x + 0.3, floor + 4, Z + 0.3), EAST, "drill-ground", FORWARD);
        int[] airborneAgainstWall = {0};
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            PodEntity pod = rig.pod.get();
            if (!pod.onGround() && pod.horizontalCollision) {
                airborneAgainstWall[0]++;
                if (pod.drilling()) {
                    throw failure(helper, "the pod is drilling sideways while airborne at %s", pod.position());
                }
                if (count(level, x + 2, x + 2, floor, floor + 10, Z - 3, Z + 3, Blocks.AIR) != 0) {
                    throw failure(helper, "the wall was broken while the pod was airborne at %s", pod.position());
                }
            }
            // The slab it bores: x+2, z in {Z-1, Z}, y from floor, as tall as the Mole's box.
            if (count(level, x + 2, x + 2, floor, floor + height - 1, Z - 1, Z, Blocks.AIR) == 2 * height) {
                if (airborneAgainstWall[0] == 0) {
                    throw failure(
                            helper, "the pod never pressed against the wall in the air, so the test proved nothing");
                }
                if (count(level, x + 2, x + 2, floor, floor + 10, Z - 3, Z + 3, Blocks.AIR) != 2 * height
                        || count(level, x + 3, x + 5, floor, floor + 10, Z - 3, Z + 3, Blocks.AIR) != 0) {
                    throw failure(helper, "the sideways bore is not exactly the 2 x %d in front of the pod", height);
                }
                pod.discard();
                helper.succeed();
            }
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aWallUnderTheCeilingIsNeverBored(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        // A layer's top is the surface band's floor, which a pod may bore; the ceiling row is the top of the world.
        int ceiling = TestLayers.band(level, TestLayers.SURFACE).maxY();
        int x = 3128;
        int floor = ceiling - 1;
        room(level, x, floor, 4);
        wall(level, x + 2, x + 3, Z, floor, ceiling);
        Rig rig = Rig.await(helper, level, new Vec3(x + 0.3, floor, Z + 0.3), EAST, "drill-ceiling", FORWARD);
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            PodEntity pod = rig.pod.get();
            if (pod.drilling()) {
                throw failure(helper, "the pod started drilling a slab that reaches the ceiling row");
            }
            if (pod.tickCount < 150) {
                return;
            }
            if (!pod.horizontalCollision) {
                throw failure(
                        helper,
                        "the pod is not pressing against the wall, so the test proved nothing: %s",
                        pod.position());
            }
            if (count(level, x + 2, x + 3, floor, ceiling, Z - 3, Z + 3, Blocks.AIR) != 0) {
                throw failure(helper, "a block at or under the ceiling was broken");
            }
            pod.discard();
            helper.succeed();
        });
    }

    /** The control for the test above: the same wall one row lower is bored, so the ceiling rule is not a blanket refusal. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aWallOneRowBelowTheCeilingIsBored(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        int top = TestLayers.band(level, TestLayers.SURFACE).maxY() - 1;
        int x = 3192;
        // The slab is as tall as the Mole's box, and its top row is the last row under the ceiling.
        int height = Chassis.MOLE.boreHeight();
        int floor = top - height + 1;
        room(level, x, floor, 4);
        wall(level, x + 2, x + 3, Z, floor, top);
        Rig rig = Rig.await(helper, level, new Vec3(x + 0.3, floor, Z + 0.3), EAST, "drill-below-ceiling", FORWARD);
        helper.succeedWhen(() -> {
            if (!rig.pod.isPresent()) {
                throw failure(helper, "waiting for the far chunk to tick entities");
            }
            if (count(level, x + 2, x + 2, floor, top, Z - 1, Z, Blocks.AIR) != 2 * height) {
                throw failure(helper, "the wall one row below the ceiling was not bored");
            }
            rig.pod.get().discard();
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void drillingIsSlowerDeeperDown(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        int shallowFloor = TestLayers.worldY(1, 150);
        int deepFloor = TestLayers.worldY(1, 20);
        int shallowX = 3256;
        int deepX = 3320;
        stoneBed(level, shallowX, shallowFloor);
        stoneBed(level, deepX, deepFloor);
        Rig shallow = Rig.await(helper, level, new Vec3(shallowX, shallowFloor, Z), 0f, "drill-shallow", SPRINT);
        Rig deep = Rig.await(helper, level, new Vec3(deepX, deepFloor, Z), 0f, "drill-deep", SPRINT);
        int[] shallowTicks = {-1};
        int[] deepTicks = {-1};
        TestTicks.each(helper, () -> {
            // Each pod is timed on its own, not once both exist: the first would be read late (#1083).
            if (shallowTicks[0] < 0
                    && shallow.pod.isPresent()
                    && level.getBlockState(new BlockPos(shallowX, shallowFloor - 1, Z))
                            .isAir()) {
                shallowTicks[0] = shallow.pod.get().tickCount;
                shallow.pilot.releaseInput();
            }
            if (deepTicks[0] < 0
                    && deep.pod.isPresent()
                    && level.getBlockState(new BlockPos(deepX, deepFloor - 1, Z))
                            .isAir()) {
                deepTicks[0] = deep.pod.get().tickCount;
                deep.pilot.releaseInput();
            }
            if (shallowTicks[0] < 0 || deepTicks[0] < 0) {
                return;
            }
            if (deepTicks[0] <= shallowTicks[0]) {
                throw failure(
                        helper,
                        "drilling should be slower deeper down: %d ticks at y=%d, %d ticks at y=%d",
                        shallowTicks[0],
                        shallowFloor,
                        deepTicks[0],
                        deepFloor);
            }
            expectNear(helper, shallowTicks[0], expectedTicks(level, shallowFloor - 1), "shallow");
            expectNear(helper, deepTicks[0], expectedTicks(level, deepFloor - 1), "deep");
            shallow.pod.get().discard();
            deep.pod.get().discard();
            helper.succeed();
        });
    }

    @GameTest
    public void drillTimeIsHardnessTimesDepthFactor(GameTestHelper helper) {
        // Stone is 1.5: the original's 1.2 s a tile at the surface, doubling at its 1,000 ft, which is 305 m (#1604).
        expectTicks(helper, PodDrill.drillTicks(PodStats.base(), 1.5f, 0), 24);
        expectTicks(helper, PodDrill.drillTicks(PodStats.base(), 1.5f, 305), 48);
        expectTicks(helper, PodDrill.drillTicks(PodStats.base(), 1.5f, 915), 96);
        // Above sea level the depth is negative: the drill gets no faster for it.
        expectTicks(helper, PodDrill.drillTicks(PodStats.base(), 1.5f, -500), 24);
        // Crust is hardness 5: slower than stone at the same depth.
        if (PodDrill.drillTicks(PodStats.base(), 5f, 1000) <= PodDrill.drillTicks(PodStats.base(), 1.5f, 1000)) {
            throw failure(helper, "crust must drill slower than stone");
        }
        helper.succeed();
    }

    /** A drilling room with a find of claim-era tools under the pod's footprint. */
    private static void roomWithClaimToolsFind(ServerLevel level, int x, int floor) {
        room(level, x, floor, 4);
        level.setBlock(
                new BlockPos(x, floor - 1, Z),
                FindBlocks.of(FindKind.CLAIM_TOOLS).defaultBlockState(),
                3);
    }

    /** #1659: a drilled find rides home in the hold, one of its kind's six, weighing what its kind does. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aDrilledFindGoesToTheHold(GameTestHelper helper) {
        int x = 3424;
        int floor = FLOOR;
        ServerLevel level = TestLayers.level(helper, 1);
        roomWithClaimToolsFind(level, x, floor);
        Rig rig = Rig.await(helper, level, new Vec3(x, floor, Z), 0f, "drill-find", SPRINT);
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            PodEntity pod = rig.pod.get();
            if (count(level, x - 1, x, floor - 1, floor - 1, Z - 1, Z, Blocks.AIR) != 4) {
                return;
            }
            rig.pilot.releaseInput();
            List<ItemStack> finds = pod.cargo().finds();
            if (finds.size() != 1
                    || FindRegistry.findOf(finds.getFirst())
                            .map(find -> find.kind() != FindKind.CLAIM_TOOLS)
                            .orElse(true)) {
                throw failure(helper, "the hold should hold one find of claim-era tools, it holds %s", finds);
            }
            float mass = OreEncumbrance.massOf(finds.getFirst());
            if (Math.abs(mass - FindKind.CLAIM_TOOLS.mass()) > 1e-4f) {
                throw failure(helper, "the find weighs %s, its kind %s", mass, FindKind.CLAIM_TOOLS.mass());
            }
            pod.discard();
            helper.succeed();
        });
    }

    /** Slabs of buried scrap the drill pass bores, each the Mole's 2 x 2 cells. */
    private static final int SCRAP_SLABS = 8;

    /**
     * #1959, the anchor of {@link DigMetalTest}'s model: a real pod bores {@value #SCRAP_SLABS} slabs of buried scrap,
     * and every cell of each slab rides home in the hold as the scrap the loot table gives a block (the model's
     * per-block figure, {@link DigMetalTest#scrapPerBlock}), stacked by kind in at most two slots. The pilot's first
     * scrap says once what it is.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void drilledBuriedScrapRidesHomeAtTheModelsRateStackedAndThePilotIsToldOnce(GameTestHelper helper) {
        int x = 4344;
        int floor = FLOOR;
        ServerLevel level = TestLayers.level(helper, 1);
        room(level, x, floor, 4);
        fillWithScrap(level, x, floor);
        double perBlock = DigMetalTest.scrapPerBlock(helper);
        Rig rig = Rig.await(helper, level, new Vec3(x, floor, Z), 0f, "drill-scrap", SPRINT);
        long[] boredAt = {-1};
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            PodEntity pod = rig.pod.get();
            if (boredAt[0] < 0) {
                if (count(level, x - 1, x, floor - SCRAP_SLABS, floor - 1, Z - 1, Z, Blocks.AIR)
                        != Chassis.MOLE.slabCells() * SCRAP_SLABS) {
                    return;
                }
                boredAt[0] = helper.getTick();
                rig.pilot.releaseInput();
                int blocks = Chassis.MOLE.slabCells() * SCRAP_SLABS;
                int scrap = scrapInHold(helper, pod);
                // Each block gives 1 or 2: the sum is blocks plus a binomial of blocks at 1/2; four sigma either way.
                double sigma = Math.sqrt(blocks * 0.25);
                double expected = blocks * perBlock;
                if (scrap < blocks
                        || scrap > 2 * blocks
                        || Math.abs(scrap - expected) > 4 * sigma
                        || pod.cargoUsed() > 2) {
                    throw failure(
                            helper,
                            "%d blocks of buried scrap should give about %.1f scrap (the model's %.2f a block) in at"
                                    + " most 2 slots, the hold has %d in %d",
                            blocks,
                            expected,
                            perBlock,
                            scrap,
                            pod.cargoUsed());
                }
            }
            long told = CueLines.told(rig.pilot.chatMessages(), "deepcharter.ore.first_buried_scrap");
            if (told == 0 && helper.getTick() - boredAt[0] < TOLD_TICKS) {
                return;
            }
            if (told != 1) {
                throw failure(helper, "the pilot should be told once about buried scrap: %s", rig.pilot.chatMessages());
            }
            pod.discard();
            helper.succeed();
        });
    }

    /** #1959: a full hold loses drilled scrap, as it does an ore, and the pilot is told which scrap was lost. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aFullHoldLosesDrilledScrapAndTellsThePilot(GameTestHelper helper) {
        int x = 4408;
        int floor = FLOOR;
        ServerLevel level = TestLayers.level(helper, 1);
        room(level, x, floor, 4);
        for (int dx = -1; dx <= 0; dx++) {
            for (int dz = -1; dz <= 0; dz++) {
                level.setBlock(new BlockPos(x + dx, floor - 1, Z + dz), BuriedScrap.BLOCK.defaultBlockState(), 3);
            }
        }
        Rig rig = Rig.await(helper, level, new Vec3(x, floor, Z), 0f, "drill-scrap-full", SPRINT, pod -> {
            // Weightless gear fills every slot, so the pod still drills.
            for (int slot = 0; slot < PodStats.of(pod).cargoSlots(); slot++) {
                pod.cargo().setAt(pod, HoldReason.BY_HAND, slot, new ItemStack(Items.TORCH));
            }
        });
        long[] boredAt = {-1};
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            PodEntity pod = rig.pod.get();
            if (boredAt[0] < 0) {
                if (count(level, x - 1, x, floor - 1, floor - 1, Z - 1, Z, Blocks.AIR) != 4) {
                    return;
                }
                boredAt[0] = helper.getTick();
                rig.pilot.releaseInput();
                if (scrapInHold(helper, pod) != 0) {
                    throw failure(helper, "a full hold took scrap");
                }
            }
            if (CueLines.told(rig.pilot.actionBarMessages(), "deepcharter.ore.scrap_lost_hold_full") == 0) {
                if (helper.getTick() - boredAt[0] < TOLD_TICKS) {
                    return;
                }
                throw failure(helper, "the pilot was not told the scrap was lost: %s", rig.pilot.actionBarMessages());
            }
            if (CueLines.told(rig.pilot.chatMessages(), "deepcharter.ore.first_buried_scrap") > 0) {
                throw failure(helper, "the first-scrap line came though no scrap was kept");
            }
            pod.discard();
            helper.succeed();
        });
    }

    /** The {@value #SCRAP_SLABS} rows under the pod's 2 x 2 footprint, made buried scrap. */
    private static void fillWithScrap(ServerLevel level, int x, int floor) {
        for (int dy = 1; dy <= SCRAP_SLABS; dy++) {
            for (int dx = -1; dx <= 0; dx++) {
                for (int dz = -1; dz <= 0; dz++) {
                    level.setBlock(new BlockPos(x + dx, floor - dy, Z + dz), BuriedScrap.BLOCK.defaultBlockState(), 3);
                }
            }
        }
    }

    /** The scrap iron and scrap copper in the hold; anything else there fails the test. */
    private static int scrapInHold(GameTestHelper helper, PodEntity pod) {
        int scrap = 0;
        for (int slot = 0; slot < pod.cargo().reach(); slot++) {
            ItemStack stack = pod.cargo().stackAt(slot);
            if (BuriedScrap.isScrap(stack)) {
                scrap += stack.getCount();
            } else if (!stack.isEmpty() && !stack.is(Items.TORCH)) {
                throw failure(helper, "the hold took %s from buried scrap", stack);
            }
        }
        return scrap;
    }

    /**
     * #1878: a pod's drill never bores a plinth that holds a find (a find placed stays for good), so the slab under the
     * pod is refused whole and the plinth stands. A plinth with nothing on it is a block like another (the control is
     * the same room's stone, bored by {@link #aDrilledFindGoesToTheHold}).
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPlinthHoldingAFindIsNeverDrilled(GameTestHelper helper) {
        int x = 4280;
        int floor = FLOOR;
        ServerLevel level = TestLayers.level(helper, 1);
        room(level, x, floor, 4);
        BlockPos plinthAt = new BlockPos(x, floor - 1, Z);
        level.setBlock(plinthAt, PlinthRegistry.PLINTH.defaultBlockState(), 3);
        if (!(level.getBlockEntity(plinthAt) instanceof PlinthBlockEntity plinth)) {
            throw failure(helper, "the plinth has no block entity");
        }
        CompoundTag holding = plinth.saveWithFullMetadata(level.registryAccess());
        holding.putString("kind", FindKind.CLAIM_TOOLS.id());
        ListTag placed = new ListTag();
        placed.add(StringTag.valueOf(Find.STAR_BIT.id()));
        holding.put("placed", placed);
        plinth.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), holding));
        if (plinth.placed().isEmpty()) {
            throw failure(helper, "the plinth holds no find, so the test proves nothing");
        }
        Rig rig = Rig.await(helper, level, new Vec3(x, floor, Z), 0f, "drill-plinth", SPRINT);
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            PodEntity pod = rig.pod.get();
            if (pod.drilling()) {
                throw failure(helper, "the pod started drilling a slab with a plinth that holds a find");
            }
            if (pod.tickCount < 150) {
                return;
            }
            if (!level.getBlockState(plinthAt).is(PlinthRegistry.PLINTH)) {
                throw failure(helper, "the plinth was drilled: %s", level.getBlockState(plinthAt));
            }
            pod.discard();
            helper.succeed();
        });
    }

    /** Ticks a line the server sends takes to reach a mock pilot, and some. */
    private static final int TOLD_TICKS = 20;

    /** #1659: a full hold loses a drilled find, as it does an ore, and the pilot is told which find was lost. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aFullHoldLosesADrilledFindAndTellsThePilot(GameTestHelper helper) {
        int x = 3464;
        int floor = FLOOR;
        ServerLevel level = TestLayers.level(helper, 1);
        roomWithClaimToolsFind(level, x, floor);
        Rig rig = Rig.await(helper, level, new Vec3(x, floor, Z), 0f, "drill-find-full", SPRINT, pod -> {
            // Weightless gear fills every slot, so the pod still drills.
            for (int slot = 0; slot < PodStats.of(pod).cargoSlots(); slot++) {
                pod.cargo().setAt(pod, HoldReason.BY_HAND, slot, new ItemStack(Items.TORCH));
            }
        });
        long[] boredAt = {-1};
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            PodEntity pod = rig.pod.get();
            if (boredAt[0] < 0) {
                if (count(level, x - 1, x, floor - 1, floor - 1, Z - 1, Z, Blocks.AIR) != 4) {
                    return;
                }
                boredAt[0] = helper.getTick();
                rig.pilot.releaseInput();
                if (!pod.cargo().finds().isEmpty()) {
                    throw failure(
                            helper, "a full hold took a find: %s", pod.cargo().finds());
                }
            }
            boolean told = rig.pilot.actionBarMessages().stream()
                    .anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                            && contents.getKey().equals("deepcharter.find.lost_hold_full"));
            if (!told) {
                // The line reaches the mock pilot's connection a few ticks after the bore.
                if (helper.getTick() - boredAt[0] < TOLD_TICKS) {
                    return;
                }
                throw failure(helper, "the pilot was not told the find was lost: %s", rig.pilot.actionBarMessages());
            }
            pod.discard();
            helper.succeed();
        });
    }

    /**
     * #2267: a hold from before the bays shrank loses all that is drilled, ore too, and says what the bay takes, what
     * it holds and how many stacks have to go: freeing one slot, as a full hold's line says, would not help.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aHoldOverItsBaysSizeSaysWhatWasLostAndHowMuchHasToGo(GameTestHelper helper) {
        int x = 4472;
        int floor = FLOOR;
        ServerLevel level = TestLayers.level(helper, 1);
        room(level, x, floor, 4);
        // Two ores in the slab: both are lost, and the thud is heard once.
        for (int dx = -1; dx <= 0; dx++) {
            level.setBlock(
                    new BlockPos(x + dx, floor - 1, Z),
                    OreRegistry.block(OreType.IRONIUM).defaultBlockState(),
                    3);
        }
        int over = 8;
        Rig rig = Rig.await(helper, level, new Vec3(x, floor, Z), 0f, "drill-over-full", SPRINT, pod -> {
            // Weightless gear, so the pod still drills.
            for (int slot = 0; slot < PodStats.of(pod).cargoSlots() + over; slot++) {
                pod.cargo().setAt(pod, HoldReason.BY_HAND, slot, new ItemStack(Items.TORCH));
            }
        });
        long[] boredAt = {-1};
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            PodEntity pod = rig.pod.get();
            int slots = PodStats.of(pod).cargoSlots();
            if (boredAt[0] < 0) {
                if (count(level, x - 1, x, floor - 1, floor - 1, Z - 1, Z, Blocks.AIR) != 4) {
                    return;
                }
                boredAt[0] = helper.getTick();
                rig.pilot.releaseInput();
                if (pod.cargo().occupied() != slots + over) {
                    throw failure(
                            helper, "the hold took ore: %s stacks", pod.cargo().occupied());
                }
            }
            boolean told = rig.pilot.actionBarMessages().stream()
                    .anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                            && contents.getKey().equals("deepcharter.ore.lost_hold_over")
                            && List.of(contents.getArgs())
                                    .subList(1, 4)
                                    .equals(List.of(slots, slots + over, over + 1)));
            if (!told) {
                if (helper.getTick() - boredAt[0] < TOLD_TICKS) {
                    return;
                }
                throw failure(helper, "the pilot was not told why: %s", rig.pilot.actionBarMessages());
            }
            if (helper.getTick() - boredAt[0] < SOUND_READ_TICKS) {
                return;
            }
            long thuds = heard(rig.pilot, pod, DeepSound.CARGO_FULL);
            if (thuds != 1) {
                throw failure(helper, "two lost ores should thud once, not %s times", thuds);
            }
            pod.discard();
            helper.succeed();
        });
    }

    /** Ticks for a mock to read the sounds of the tick a slab gave way on (it reads a tick behind). */
    private static final int SOUND_READ_TICKS = 2;

    private static long heard(MockPlayer pilot, PodEntity pod, DeepSound sound) {
        return pilot.soundsHeardFrom(pod).stream()
                .filter(sound.event().location()::equals)
                .count();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void oreGoesToCargoAndStoneIsDestroyed(GameTestHelper helper) {
        int x = 3384;
        int floor = FLOOR;
        ServerLevel level = TestLayers.level(helper, 1);
        room(level, x, floor, 4);
        level.setBlock(
                new BlockPos(x - 1, floor - 1, Z - 1),
                OreBlocks.of(OreType.IRONIUM).defaultBlockState(),
                3);
        level.setBlock(
                new BlockPos(x, floor - 1, Z), OreBlocks.of(OreType.EINSTEINIUM).defaultBlockState(), 3);
        Rig rig = Rig.await(helper, level, new Vec3(x, floor, Z), 0f, "drill-ore", SPRINT);
        int[] bored = {0};
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            PodEntity pod = rig.pod.get();
            if (count(level, x - 1, x, floor - 1, floor - 1, Z - 1, Z, Blocks.AIR) != 4) {
                return;
            }
            rig.pilot.releaseInput();
            List<Item> kept = pod.cargo().entries().stream()
                    .map(entry -> entry.stack().getItem())
                    .toList();
            if (kept.size() != 2
                    || !kept.contains(OreRegistry.item(OreType.IRONIUM))
                    || !kept.contains(OreRegistry.item(OreType.EINSTEINIUM))) {
                throw failure(helper, "cargo should hold exactly the Ironium and the Einsteinium, it holds %s", kept);
            }
            if (pod.cargoUsed() != 2) {
                throw failure(helper, "the synced cargo count is %d, expected 2", pod.cargoUsed());
            }
            if (bored[0]++ < SOUND_READ_TICKS) {
                return;
            }
            expect(
                    helper,
                    heard(rig.pilot, pod, DeepSound.CARGO_COLLECT) == 1,
                    "a slab with two ores should drop into the bin once, the pilot heard %s",
                    rig.pilot.soundsHeardFrom(pod));
            pod.discard();
            helper.succeed();
        });
    }

    /**
     * A full bay loses ore and the drill goes on. The first ore lost is heard (#1700), the next is not, and once there
     * was room again the first one lost after it is.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aFullBayLosesTheOreAndSaysSoOnceUntilThereWasRoom(GameTestHelper helper) {
        int x = 3448;
        int floor = FLOOR;
        ServerLevel level = TestLayers.level(helper, 1);
        room(level, x, floor, 4);
        for (int depth = 1; depth <= 3; depth++) {
            level.setBlock(
                    new BlockPos(x, floor - depth, Z),
                    OreBlocks.of(OreType.EINSTEINIUM).defaultBlockState(),
                    3);
        }
        int slots = PodTuning.DEFAULT.cargo().slots();
        Rig rig = Rig.await(helper, level, new Vec3(x, floor, Z), 0f, "drill-full", SPRINT, pod -> {
            for (int i = 0; i < slots; i++) {
                if (!HoldLoads.add(pod, OreRegistry.stack(OreType.BRONZIUM))) {
                    throw failure(helper, "could not fill slot %d of %d", i, slots);
                }
            }
        });
        int[] step = {0};
        long[] since = {0};
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            PodEntity pod = rig.pod.get();
            boolean waited = helper.getTick() - since[0] >= SOUND_READ_TICKS;
            switch (step[0]) {
                case 0 -> {
                    if (count(level, x - 1, x, floor - 2, floor - 1, Z - 1, Z, Blocks.AIR) != 8) {
                        return;
                    }
                    rig.pilot.releaseInput();
                    List<Item> kept = pod.cargo().entries().stream()
                            .map(entry -> entry.stack().getItem())
                            .toList();
                    if (pod.cargoUsed() != slots
                            || kept.size() != slots
                            || kept.contains(OreRegistry.item(OreType.EINSTEINIUM))) {
                        throw failure(
                                helper,
                                "a full bay must keep its %d Bronzium and lose the Einsteinium, it holds %s",
                                slots,
                                kept);
                    }
                }
                case 1 -> {
                    if (!waited) {
                        return;
                    }
                    expectFullHeard(helper, rig, pod, 1, "two ores lost to a full bay");
                    pod.cargo().take(pod, HoldReason.DUMPED, OreType.BRONZIUM, 1);
                }
                case 2 -> {
                    if (!waited) {
                        return;
                    }
                    if (!HoldLoads.add(pod, OreRegistry.stack(OreType.BRONZIUM))) {
                        throw failure(helper, "could not fill the bay again");
                    }
                    rig.pilot.setInput(SPRINT);
                }
                case 3 -> {
                    if (count(level, x - 1, x, floor - 3, floor - 3, Z - 1, Z, Blocks.AIR) != 4) {
                        return;
                    }
                    rig.pilot.releaseInput();
                }
                default -> {
                    if (!waited) {
                        return;
                    }
                    expectFullHeard(helper, rig, pod, 2, "a third lost after there was room");
                    pod.discard();
                    helper.succeed();
                }
            }
            step[0]++;
            since[0] = helper.getTick();
        });
    }

    private static void expectFullHeard(GameTestHelper helper, Rig rig, PodEntity pod, int times, String when) {
        expect(
                helper,
                heard(rig.pilot, pod, DeepSound.CARGO_FULL) == times
                        && heard(rig.pilot, pod, DeepSound.CARGO_COLLECT) == 0,
                "%s: the pilot should hear the full hold %s times and no ore drop, and heard %s",
                when,
                times,
                rig.pilot.soundsHeardFrom(pod));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aPodOnALedgeInTheThirdColumnCentresAndDrillsDown(GameTestHelper helper) {
        int x = 3640;
        int floor = FLOOR;
        ServerLevel level = TestLayers.level(helper, 1);
        room(level, x, floor, 4);
        // Only column x+1 reaches the pod; under columns x-1 and x the ground is three blocks lower.
        RoomCarver.carve(level, x - 1, x, floor - 3, floor - 1, Z - 4, Z + 4, Blocks.AIR);
        Rig rig = Rig.await(helper, level, new Vec3(x + 0.3, floor, Z), 0f, "drill-ledge", SPRINT);
        helper.succeedWhen(() -> {
            if (!rig.pod.isPresent()) {
                throw failure(helper, "waiting for the far chunk to tick entities");
            }
            PodEntity pod = rig.pod.get();
            if (count(level, x - 1, x, floor - 4, floor - 4, Z - 1, Z, Blocks.AIR) != 4) {
                throw failure(
                        helper, "the pod on the ledge did not bore the 2 x 2 below it, it is at %s", pod.position());
            }
            if (count(level, x + 1, x + 1, floor - 1, floor - 1, Z - 1, Z, Blocks.STONE) != 2) {
                throw failure(helper, "the bore took the ledge column too");
            }
            rig.pilot.releaseInput();
            pod.discard();
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aPodAgainstAWallInTheThirdColumnCentresAndDrillsSideways(GameTestHelper helper) {
        int x = 3704;
        int floor = FLOOR;
        ServerLevel level = TestLayers.level(helper, 1);
        room(level, x, floor, 4);
        // A one-column wall the pod's hitbox touches but its 2 x 2 bore does not, then a full wall behind it.
        box(level, x + 2, x + 2, floor, floor + 10, Z + 1, Z + 1, Blocks.STONE);
        wall(level, x + 4, x + 5, Z, floor, floor + 10);
        Rig rig = Rig.await(helper, level, new Vec3(x + 0.3, floor, Z + 0.3), EAST, "drill-edge", FORWARD);
        helper.succeedWhen(() -> {
            if (!rig.pod.isPresent()) {
                throw failure(helper, "waiting for the far chunk to tick entities");
            }
            PodEntity pod = rig.pod.get();
            if (count(level, x + 4, x + 4, floor, floor + 1, Z - 1, Z, Blocks.AIR) != 4) {
                throw failure(
                        helper,
                        "the pod did not bore the full wall behind the one-column wall, it is at %s",
                        pod.position());
            }
            if (!level.getBlockState(new BlockPos(x + 2, floor, Z + 1)).is(Blocks.STONE)
                    || !level.getBlockState(new BlockPos(x + 4, floor, Z + 1)).is(Blocks.STONE)) {
                throw failure(helper, "the bore reached a column outside the pod's 2 x 2");
            }
            rig.pilot.releaseInput();
            pod.discard();
        });
    }

    /** The share of a gas blast a drill's own pod takes in a sideways bore (#424): the slab's cells over the face's, 1 at most. */
    @GameTest
    public void aSidewaysBlastIsSharedOverTheFaceOfThePodAndNeverRaisedAboveTheWholeBlast(GameTestHelper helper) {
        float[] got = {
            Chassis.MOLE.sidewaysBlastShare(),
            Chassis.PROSPECTOR.sidewaysBlastShare(),
            OddPods.TALL.sidewaysBlastShare(),
            OddPods.CHASSIS.sidewaysBlastShare()
        };
        float[] want = {2f / 3f, 1f, 0.5f, 1f};
        for (int i = 0; i < got.length; i++) {
            if (Math.abs(got[i] - want[i]) > 1e-6f) {
                throw failure(
                        helper,
                        "the shares of a 2 x 3 Mole, a 3 x 3 Prospector, a 2 x 4 and a 4 x 3 pod should be %s, got %s",
                        Arrays.toString(want),
                        Arrays.toString(got));
            }
        }
        if (Chassis.MOLE.blastShare(Direction.DOWN) != 1f
                || Chassis.MOLE.blastShare(Direction.EAST) != Chassis.MOLE.sidewaysBlastShare()
                || Chassis.MOLE.blastShare(Direction.NORTH) != Chassis.MOLE.sidewaysBlastShare()) {
            throw failure(helper, "a Mole takes the whole blast down and the sideways share to the sides");
        }
        try {
            Chassis.MOLE.blastShare(Direction.UP);
            throw failure(helper, "a pod never bores up, so the share for up should throw");
        } catch (IllegalArgumentException expected) {
            helper.succeed();
        }
    }

    /** A pod with no sounder bores a pocket as soon as the slab is done; {@code sideways} says whether the pocket is in the wall or under the pod. The check gets the hull the blast cost and the whole blast. */
    private void boreAPocket(GameTestHelper helper, int x, boolean sideways, BiConsumer<Float, Float> check) {
        ServerLevel level = TestLayers.level(helper, 1);
        room(level, x, FLOOR, 4);
        BlockPos pocket;
        Rig rig;
        if (sideways) {
            wall(level, x + 2, x + 3, Z, FLOOR, FLOOR + 10);
            // The face the pod bores first is x+2, z in {Z-1, Z}, y from the floor up: the pocket is in its middle row.
            pocket = new BlockPos(x + 2, FLOOR + 1, Z);
            level.setBlock(pocket, HazardBlocks.GAS_POCKET.defaultBlockState(), 2);
            rig = Rig.await(helper, level, new Vec3(x + 0.3, FLOOR, Z + 0.3), EAST, "drill-gas-side", FORWARD);
        } else {
            pocket = new BlockPos(x, FLOOR - 1, Z);
            level.setBlock(pocket, HazardBlocks.GAS_POCKET.defaultBlockState(), 2);
            rig = Rig.await(helper, level, new Vec3(x + 0.3, FLOOR, Z + 0.3), 0f, "drill-gas-down", SPRINT);
        }
        float[] start = {Float.NaN};
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            PodEntity pod = rig.pod.get();
            if (Float.isNaN(start[0])) {
                start[0] = pod.hull();
            }
            if (!level.getBlockState(pocket).is(HazardBlocks.GAS_POCKET)) {
                float whole = GasHazard.damage(Depth.of(level, pocket.getY()), PodComponents.radiatorRatio(pod));
                float lost = start[0] - pod.hull();
                rig.pilot.releaseInput();
                pod.discard();
                check.accept(lost, whole);
                helper.succeed();
            }
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aMolePaysTwoThirdsOfAGasBlastWhenItBoresThePocketSideways(GameTestHelper helper) {
        boreAPocket(helper, 4088, true, (lost, whole) -> {
            if (whole < 3f || Math.abs(lost - whole * Chassis.MOLE.sidewaysBlastShare()) > 1e-3f) {
                throw failure(
                        helper,
                        "a sideways bore of a pocket should cost 2/3 of the blast of %s, it cost %s",
                        whole,
                        lost);
            }
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aMolePaysTheWholeGasBlastWhenItBoresThePocketDownward(GameTestHelper helper) {
        boreAPocket(helper, 4152, false, (lost, whole) -> {
            if (whole < 3f || Math.abs(lost - whole) > 1e-3f) {
                throw failure(
                        helper,
                        "a downward bore of a pocket should cost the whole blast of %s, it cost %s",
                        whole,
                        lost);
            }
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void theLastCrustRowCrossesThePodAndItsPilotIntoTheNextLayerInPlace(GameTestHelper helper) {
        int x = 3512;
        ServerLevel one = TestLayers.level(helper, 1);
        int floor = TestLayers.band(one, 1).minY();
        RoomCarver.carve(one, x - 2, x + 2, floor, floor + 2, Z - 2, Z + 2, LayerBlocks.BREACH_CRUST);
        RoomCarver.carve(one, x - 2, x + 2, floor + 1, floor + 8, Z - 2, Z + 2, Blocks.AIR);
        RoomCarver.carvePocketBelow(one, 1, x - 2, x + 2, Z - 2, Z + 2);
        float[] hullBefore = {Float.NaN};
        Rig rig = Rig.await(
                helper, one, new Vec3(x, floor + 1, Z), 0f, "drill-crust", SPRINT, pod -> hullBefore[0] = pod.hull());
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            if (!TestLayers.isIn(rig.pilot.player(), 2)) {
                return;
            }
            rig.pilot.releaseInput();
            if (!(rig.pilot.player().getVehicle() instanceof PodEntity crossed)
                    || crossed.level() != rig.pilot.player().level()) {
                throw failure(
                        helper,
                        "the pilot crossed without the pod: riding %s",
                        rig.pilot.player().getVehicle());
            }
            float expectedHull = hullBefore[0] - 8f;
            if (Math.abs(crossed.hull() - expectedHull) > 0.01f) {
                throw failure(
                        helper,
                        "boring one crust row should cost 8 hull, the pod has %s of %s",
                        crossed.hull(),
                        hullBefore[0]);
            }
            if (Math.abs(crossed.getX() - x) > 1 || Math.abs(crossed.getZ() - Z) > 1) {
                throw failure(helper, "the pod arrived at %s, expected near (%d, %d)", crossed.position(), x, Z);
            }
            if (count(one, x - 1, x, floor, floor, Z - 1, Z, Blocks.AIR) != 4) {
                throw failure(helper, "the crust under the pod was not broken");
            }
            if (!one.getBlockState(new BlockPos(x + 1, floor, Z)).is(LayerBlocks.BREACH_CRUST)) {
                throw failure(helper, "the bore took crust outside the pod's 2 x 2");
            }
            crossed.discard();
            helper.succeed();
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void theLastLayersCrustIsNotDrilled(GameTestHelper helper) {
        lastCrustIsNotDrilled(helper, 3576, LayerBlocks.BREACH_CRUST);
    }

    /** A grained floor under the last layer leads nowhere either, whatever that floor's layer data says (#1022). */
    @GameTest(maxTicks = MAX_TICKS)
    public void theLastLayersGrainedCrustIsNotDrilled(GameTestHelper helper) {
        lastCrustIsNotDrilled(helper, 4216, LayerBlocks.GRAINED_CRUST);
    }

    private static void lastCrustIsNotDrilled(GameTestHelper helper, int x, Block crust) {
        ServerLevel two = TestLayers.level(helper, CampaignBands.lastLayer());
        int floor = TestLayers.band(two, CampaignBands.lastLayer()).minY();
        RoomCarver.carve(two, x - 2, x + 2, floor, floor + 2, Z - 2, Z + 2, crust);
        RoomCarver.carve(two, x - 2, x + 2, floor + 3, floor + 10, Z - 2, Z + 2, Blocks.AIR);
        Rig rig = Rig.await(helper, two, new Vec3(x, floor + 3, Z), 0f, "lastcrust-" + x, SPRINT);
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            PodEntity pod = rig.pod.get();
            if (pod.drilling()) {
                throw failure(helper, "the pod drills the floor of the last layer, which leads nowhere");
            }
            if (pod.tickCount < 100) {
                return;
            }
            if (!pod.onGround()
                    || !two.getBlockState(new BlockPos(x, floor + 2, Z)).is(crust)) {
                throw failure(helper, "the pod should be standing on intact crust, it is at %s", pod.position());
            }
            pod.discard();
            helper.succeed();
        });
    }

    /** Drill ticks a pod spends on its slab before it is moved. */
    private static final int HALF_SLAB = 10;

    @GameTest(maxTicks = MAX_TICKS)
    public void progressIsLostWhenAPodIsTeleportedOneBlockOffItsSlabAndBack(GameTestHelper helper) {
        boreInterruptedBy(helper, 3768, "drill-teleport-one", (pod, x) -> pod.setPos(x + 1.3, FLOOR, Z), (pod, x) -> {
            pod.setPos(x, FLOOR, Z);
            return true;
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void progressIsLostWhenAPodIsTeleportedTwoBlocksOffItsSlabAndBack(GameTestHelper helper) {
        boreInterruptedBy(helper, 3832, "drill-teleport-two", (pod, x) -> pod.setPos(x + 2.3, FLOOR, Z), (pod, x) -> {
            pod.setPos(x, FLOOR, Z);
            return true;
        });
    }

    /** A shove is a collision-checked move of the pod, as a push from another body would make. */
    @GameTest(maxTicks = MAX_TICKS)
    public void progressIsLostWhenAPodIsPushedOffItsSlabAndBack(GameTestHelper helper) {
        boreInterruptedBy(
                helper, 3896, "drill-pushed", (pod, x) -> pod.move(MoverType.SELF, new Vec3(1.3, 0, 0)), (pod, x) -> {
                    pod.move(MoverType.SELF, new Vec3(-1.3, 0, 0));
                    return true;
                });
    }

    /**
     * A cable is put on the drilling pod, its tower flies off and pulls it from its slab, then flies over to the other
     * side and pulls it back, and the cable comes off. The pod starts its slab over. Hooking alone moves no pod
     * (#2781), so the tower has to fly.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void progressIsLostWhenATowedPodIsPulledOffItsSlabAndBack(GameTestHelper helper) {
        double trail = TowTuning.DEFAULT.trailDistance(Chassis.MOLE, Chassis.MOLE);
        ServerLevel level = TestLayers.level(helper, 1);
        int x = 3960;
        // The tower stands a whole line from the pod, 6.9 blocks and more, so the room is wide enough to hold it in
        // open air.
        room(level, x, FLOOR, 12);
        PodEntity[] tower = {null};
        double[] flown = {trail};
        double[] furthest = {0};
        boreInterruptedBy(
                helper,
                level,
                x,
                "drill-towed",
                pod -> {},
                (pod, at) -> {
                    tower[0] = TestEntities.create(PodRegistry.POD, level);
                    tower[0].setPos(at + trail, FLOOR, Z);
                    level.addFreshEntity(tower[0]);
                    PodTowing.attach(tower[0], pod);
                },
                (pod, at) -> {
                    furthest[0] = Math.max(furthest[0], pod.getX() - at);
                    // Off by 3 blocks, then back over the pod: under the 4 a tick that count as a teleport.
                    flown[0] = furthest[0] < 1.3 ? trail + 3 : Math.max(-trail, flown[0] - 3);
                    tower[0].setPos(at + flown[0], FLOOR, Z);
                    if (flown[0] > -trail || pod.getX() - at > 0.3) {
                        return false;
                    }
                    PodTowing.detach(pod);
                    return true;
                },
                () -> tower[0].discard());
    }

    /**
     * A tower lifts a pod whose pilot was drilling: in the air it counts as in the air, for its drill and all else that
     * asks (#2781), and on the ground again once it is set down.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aPodThatACableLiftsIsNotOnTheGround(GameTestHelper helper) {
        double trail = TowTuning.DEFAULT.trailDistance(Chassis.MOLE, Chassis.MOLE);
        ServerLevel level = TestLayers.level(helper, 1);
        int x = 9620;
        room(level, x, FLOOR, 4);
        Rig rig = Rig.await(helper, level, new Vec3(x, FLOOR, Z), 0f, "drill-lifted", SPRINT);
        PodEntity[] tower = {null};
        int[] since = {0};
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent() || (tower[0] == null && !rig.pod.get().drilling())) {
                return;
            }
            PodEntity pod = rig.pod.get();
            if (tower[0] == null) {
                tower[0] = TestEntities.create(PodRegistry.POD, level);
                tower[0].setPos(x, FLOOR + trail, Z);
                level.addFreshEntity(tower[0]);
                PodTowing.attach(tower[0], pod);
            }
            int tick = ++since[0];
            tower[0].setPos(x, FLOOR + trail + 0.2 * Math.min(10, Math.clamp(60 - tick, 0, tick)), Z);
            tower[0].setDeltaMovement(Vec3.ZERO);
            if (tick == 30) {
                expect(
                        helper,
                        pod.getY() > FLOOR + 1 && !pod.onGround() && !pod.drilling(),
                        "a pod on its cable at %s counts as on the ground: %s, as drilling: %s",
                        pod.position(),
                        pod.onGround(),
                        pod.drilling());
            }
            if (tick == 80) {
                expect(helper, pod.onGround(), "the pod set down at %s is not on the ground", pod.position());
                pod.discard();
                tower[0].discard();
                helper.succeed();
            }
        });
    }

    /** The control: a nudge inside the block keeps the same slab, so the bore keeps what it had and takes one drill time in all. */
    @GameTest(maxTicks = MAX_TICKS)
    public void progressIsKeptWhenAPodIsNudgedWithinItsSlab(GameTestHelper helper) {
        int x = 4024;
        ServerLevel level = TestLayers.level(helper, 1);
        room(level, x, FLOOR, 4);
        int needed = expectedTicks(level, FLOOR - 1);
        Rig rig = Rig.await(helper, level, new Vec3(x, FLOOR, Z), 0f, "drill-nudged", SPRINT);
        int[] started = {-1};
        boolean[] nudged = {false};
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            PodEntity pod = rig.pod.get();
            if (started[0] < 0 && pod.drilling()) {
                started[0] = pod.tickCount;
            }
            if (started[0] < 0) {
                return;
            }
            if (!nudged[0] && pod.tickCount - started[0] >= HALF_SLAB) {
                pod.setPos(x + 0.3, FLOOR, Z + 0.3);
                nudged[0] = true;
            }
            if (nudged[0] && count(level, x - 1, x, FLOOR - 1, FLOOR - 1, Z - 1, Z, Blocks.AIR) == 4) {
                int ticks = pod.tickCount - started[0];
                // Centring again takes a few ticks of its own; starting over would add HALF_SLAB ticks to that.
                if (ticks > needed + HALF_SLAB / 2) {
                    throw failure(
                            helper,
                            "a nudge inside the slab restarted the bore: it took %d ticks from the first drill tick, one drill time is %d",
                            ticks,
                            needed);
                }
                pod.discard();
                helper.succeed();
            }
        });
    }

    private static void boreInterruptedBy(
            GameTestHelper helper,
            int x,
            String name,
            BiConsumer<PodEntity, Integer> away,
            BiPredicate<PodEntity, Integer> back) {
        ServerLevel level = TestLayers.level(helper, 1);
        room(level, x, FLOOR, 4);
        boreInterruptedBy(helper, level, x, name, pod -> {}, away, back, () -> {});
    }

    /**
     * A pod drills the slab under it for {@link #HALF_SLAB} ticks, is moved {@code away} to a slab it does not face (not centred on
     * it), and one tick later is moved {@code back}. Drill progress follows the slab being bored, whatever moved the pod, so the
     * slab it faced at first takes a whole drill time again from the tick the pod is back.
     */
    private static void boreInterruptedBy(
            GameTestHelper helper,
            ServerLevel level,
            int x,
            String name,
            Consumer<PodEntity> prepare,
            BiConsumer<PodEntity, Integer> away,
            BiPredicate<PodEntity, Integer> back,
            Runnable cleanup) {
        int needed = expectedTicks(level, FLOOR - 1);
        Rig rig = Rig.await(helper, level, new Vec3(x, FLOOR, Z), 0f, name, SPRINT, prepare);
        int[] started = {-1};
        int[] movedAt = {-1};
        int[] backAt = {-1};
        TestTicks.each(helper, () -> {
            if (!rig.pod.isPresent()) {
                return;
            }
            PodEntity pod = rig.pod.get();
            if (started[0] < 0 && pod.drilling()) {
                started[0] = pod.tickCount;
            }
            if (started[0] < 0) {
                return;
            }
            if (movedAt[0] < 0 && pod.tickCount - started[0] >= HALF_SLAB) {
                away.accept(pod, x);
                movedAt[0] = pod.tickCount;
            } else if (movedAt[0] >= 0 && backAt[0] < 0 && pod.tickCount > movedAt[0] && back.test(pod, x)) {
                backAt[0] = pod.tickCount;
            }
            if (count(level, x - 1, x, FLOOR - 1, FLOOR - 1, Z - 1, Z, Blocks.AIR) == 4 && backAt[0] >= 0) {
                int ticks = pod.tickCount - backAt[0];
                if (ticks < needed - 3) {
                    throw failure(
                            helper,
                            "the slab the pod faced was bored %d ticks after the pod was back on it, a whole slab needs %d: "
                                    + "progress from before it was moved carried over",
                            ticks,
                            needed);
                }
                pod.discard();
                cleanup.run();
                helper.succeed();
            }
        });
    }

    private static int expectedTicks(ServerLevel level, int y) {
        return PodDrill.drillTicks(
                PodStats.base(),
                Blocks.STONE.defaultBlockState().getDestroySpeed(level, BlockPos.ZERO),
                Depth.of(level, y));
    }

    private static void expectNear(GameTestHelper helper, int actual, int expected, String label) {
        if (Math.abs(actual - expected) > 3) {
            throw failure(helper, "%s bore took %d ticks, expected about %d", label, actual, expected);
        }
    }

    private static void expectTicks(GameTestHelper helper, int actual, int expected) {
        if (actual != expected) {
            throw failure(helper, "drill time is %d ticks, expected %d", actual, expected);
        }
    }

    /** Stone up to and including y=floor-1 under a 9 x 9 around (x, Z), and air for 10 blocks above it. */
    private static void room(ServerLevel level, int x, int floor, int radius) {
        RoomCarver.carve(level, x - radius, x + radius + 1, floor - 8, floor - 1, Z - radius, Z + radius, Blocks.STONE);
        RoomCarver.carve(level, x - radius, x + radius + 1, floor, floor + 10, Z - radius, Z + radius, Blocks.AIR);
    }

    /** Only the stone bed, for pods that drill straight down in open air. */
    private static void stoneBed(ServerLevel level, int x, int floor) {
        RoomCarver.carve(level, x - 4, x + 3, floor - 8, floor - 1, Z - 4, Z + 3, Blocks.STONE);
        RoomCarver.carve(level, x - 4, x + 3, floor, floor + 10, Z - 4, Z + 3, Blocks.AIR);
    }

    /** A stone wall across the room, from xFrom to xTo, floor to top, z within three of {@code z}. */
    private static void wall(ServerLevel level, int xFrom, int xTo, int z, int floor, int top) {
        box(level, xFrom, xTo, floor, top, z - 3, z + 3, Blocks.STONE);
    }

    private static void box(ServerLevel level, int x1, int x2, int y1, int y2, int z1, int z2, Block block) {
        for (int x = x1; x <= x2; x++) {
            for (int y = y1; y <= y2; y++) {
                for (int z = z1; z <= z2; z++) {
                    level.setBlock(new BlockPos(x, y, z), block.defaultBlockState(), 2);
                }
            }
        }
    }

    private static int count(ServerLevel level, int x1, int x2, int y1, int y2, int z1, int z2, Block block) {
        int found = 0;
        for (int x = x1; x <= x2; x++) {
            for (int y = y1; y <= y2; y++) {
                for (int z = z1; z <= z2; z++) {
                    if (level.getBlockState(new BlockPos(x, y, z)).is(block)) {
                        found++;
                    }
                }
            }
        }
        return found;
    }
}
