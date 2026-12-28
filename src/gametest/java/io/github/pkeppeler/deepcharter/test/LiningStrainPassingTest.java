package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.ore.SlagBrickBlock;
import io.github.pkeppeler.deepcharter.pod.LiningStrain;
import io.github.pkeppeler.deepcharter.pod.LiningStrainTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UnloadedChunk;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for a lining (#715) that a pod only passes, hangs beside on a cable, or leaves behind unloaded. Each
 * bore in layer 5 has slag brick with lava behind it in every row of its east wall.
 */
public class LiningStrainPassingTest {
    private static final LiningStrainTuning TUNING = LiningStrainTuning.DEFAULT;
    private static final int LAYER = 5;
    private static final int X = 36624;
    private static final int Z = 35608;
    private static final int STEP = 32;
    /** One look short of the limit: the next look that counts cracks a brick. */
    private static final double START = 1 - (double) TUNING.lookTicks() / TUNING.limitTicks(LAYER, 0);

    private static final int TALL = 60;
    /** Rows over the floor at which a falling pod is caught. */
    private static final int CATCH = 5;

    private static final int SHORT = 6;

    private static BlockPos feet(int room) {
        return new BlockPos(X + room * STEP, TestLayers.worldY(LAYER, 60), Z);
    }

    private static void bore(ServerLevel level, BlockPos feet, int rows) {
        RoomCarver.carve(level, feet.offset(-5, -4, -5), feet.offset(4, rows + 3, 4), Blocks.STONE.defaultBlockState());
        RoomCarver.carve(level, feet.offset(-1, 0, -1), feet.offset(0, rows - 1, 0), Blocks.AIR.defaultBlockState());
        for (int row = 0; row < rows; row++) {
            for (int z = -1; z <= 0; z++) {
                BlockPos wall = feet.offset(1, row, z);
                level.setBlock(wall, SlagBrick.BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
                level.setBlock(wall.east(), Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    private static PodEntity pod(ServerLevel level, BlockPos feet) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(Vec3.atLowerCornerOf(feet));
        level.addFreshEntity(pod);
        return pod;
    }

    private static MockPlayer pilot(GameTestHelper helper, String name, BlockPos feet) {
        MockPlayer pilot = MockPlayers.join(helper, name);
        // It waits in the rock till the bore is cut.
        pilot.player().setPermanentlyInvulnerable(true);
        pilot.teleportTo(TestLayers.level(helper, LAYER), Vec3.atLowerCornerOf(feet), 0f, 0f);
        return pilot;
    }

    private static void strain(PodEntity pod) {
        pod.setAttached(LiningStrain.STATE, Versioned.of(new LiningStrain.State(START, Optional.empty())));
    }

    private static boolean isUntouched(PodEntity pod) {
        return LiningStrain.sign(pod).map(LiningStrain.Sign::phase).isEmpty()
                && Versioned.readable(pod, LiningStrain.STATE).orElseThrow().share() == START;
    }

    /** A pod falls past 60 rows of it for a look and more and adds nothing; at rest at the foot, a brick cracks. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 900)
    public void aPodThatFallsPastAddsNoStrain(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, LAYER);
        BlockPos feet = feet(0);
        MockPlayer pilot = pilot(helper, "strain-faller", feet);
        PodEntity[] pod = {null};
        int[] falling = {0};
        int[] landed = {0};
        TestTicks.each(helper, () -> {
            if (pod[0] == null) {
                return;
            }
            if (landed[0] == 0 && pod[0].getY() < feet.getY() + CATCH) {
                // Caught before the floor, or the landing would wreck it.
                pod[0].setDeltaMovement(Vec3.ZERO);
            }
            boolean fast = pod[0].getDeltaMovement().length() > TUNING.stillSpeed();
            if (landed[0] == 0 && !pod[0].onGround()) {
                if (fast && falling[0]++ == 0) {
                    strain(pod[0]);
                }
                expect(
                        helper,
                        !fast || isUntouched(pod[0]),
                        "after %s ticks of falling the strain is %s, the crack %s",
                        falling[0],
                        Versioned.readable(pod[0], LiningStrain.STATE),
                        LiningStrain.sign(pod[0]).map(LiningStrain.Sign::phase));
                return;
            }
            if (falling[0] == 0) {
                return;
            }
            if (landed[0]++ == 3 * TUNING.lookTicks()) {
                expect(helper, falling[0] >= TUNING.lookTicks(), "it fell for %s ticks", falling[0]);
                expect(
                        helper,
                        LiningStrain.sign(pod[0]).map(LiningStrain.Sign::phase).isPresent(),
                        "at rest beside the wall no brick cracks");
                pod[0].discard();
                helper.succeed();
            }
        });
        FarChunks.awaitEntityTicking(helper, level, feet, () -> {
            bore(level, feet, TALL);
            pod[0] = pod(level, feet.above(TALL - 4));
            expect(helper, pilot.player().startRiding(pod[0], true, false), "the pilot could not board");
        });
    }

    /** A crewed pod that hangs on a cable beside it adds nothing until the cable is off. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 900)
    public void aPodOnACableAddsNoStrain(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, LAYER);
        BlockPos feet = feet(1);
        MockPlayer pilot = pilot(helper, "strain-towed", feet);
        PodEntity[] pods = {null, null};
        int[] tick = {0};
        int look = TUNING.lookTicks();
        TestTicks.each(helper, () -> {
            if (pods[0] == null) {
                return;
            }
            tick[0]++;
            if (tick[0] == 5 * look) {
                // It hangs still by now.
                strain(pods[0]);
            }
            if (tick[0] > 5 * look && tick[0] <= 10 * look) {
                expect(helper, PodTowing.isTowed(pods[0]), "the cable came off by itself");
                expect(
                        helper,
                        pods[0].getDeltaMovement().length() <= TUNING.stillSpeed(),
                        "the towed pod moves at %s",
                        pods[0].getDeltaMovement());
                expect(
                        helper,
                        isUntouched(pods[0]),
                        "on the cable the strain is %s",
                        Versioned.readable(pods[0], LiningStrain.STATE));
            }
            if (tick[0] == 10 * look) {
                PodTowing.detach(pods[0]);
            }
            if (tick[0] == 16 * look) {
                expect(
                        helper,
                        LiningStrain.sign(pods[0]).map(LiningStrain.Sign::phase).isPresent(),
                        "off the cable no brick cracks");
                pods[0].discard();
                pods[1].discard();
                helper.succeed();
            }
        });
        FarChunks.awaitEntityTicking(helper, level, feet, () -> {
            bore(level, feet, 20);
            // The tower stands on a floor across the bore, which a towed pod hangs through.
            for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-1, 12, -1), feet.offset(0, 12, 0))) {
                level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            pods[1] = pod(level, feet.above(13));
            pods[0] = pod(level, feet.above(6));
            expect(helper, pilot.player().startRiding(pods[0], true, false), "the pilot could not board");
            PodTowing.attach(pods[1], pods[0]);
        });
    }

    /**
     * The chunk goes while a brick spits at a crewed pod. Loaded again, the brick has stopped glowing, and nothing is
     * at work: no phase, no burning hull and no lava in the bore.
     */
    @GameTest(maxTicks = 2 * FarChunks.AWAIT_BUDGET_TICKS + 900)
    public void aShaftUnloadedInTheMiddleOfAWeepIsQuietWhenItLoads(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, LAYER);
        BlockPos feet = feet(2);
        MockPlayer pilot = pilot(helper, "strain-unloaded", feet);
        PodEntity[] staged = {null};
        BlockPos[] brick = {null};
        UUID[] id = {null};
        UnloadedChunk.cycle(
                helper,
                level,
                feet,
                () -> {
                    if (staged[0] == null) {
                        bore(level, feet, SHORT);
                        staged[0] = pod(level, feet);
                        id[0] = staged[0].getUUID();
                        expect(helper, pilot.player().startRiding(staged[0], true, false), "no pilot aboard");
                        strain(staged[0]);
                    }
                    return staged[0].hullBurning();
                },
                new UnloadedChunk.Stages(
                        () -> {
                            brick[0] = BlockPos.betweenClosedStream(feet.offset(1, 0, -1), feet.offset(1, SHORT - 1, 0))
                                    .filter(pos -> SlagBrickBlock.isCracked(level.getBlockState(pos)))
                                    .findFirst()
                                    .orElseThrow()
                                    .immutable();
                            pilot.player().stopRiding();
                            MockPlayers.backToStructure(helper);
                        },
                        () -> expect(helper, level.getEntity(id[0]) == null, "the pod is still loaded"),
                        () -> level.getEntity(id[0]) instanceof PodEntity back
                                && back.tickCount > 2 * TUNING.closeTicks(),
                        () -> "the pod " + level.getEntity(id[0]),
                        () -> {
                            PodEntity back = TestEntities.require(level, id[0], PodEntity.class);
                            expect(helper, back != staged[0], "the pod never left");
                            expect(
                                    helper,
                                    LiningStrain.sign(back)
                                            .map(LiningStrain.Sign::phase)
                                            .isEmpty(),
                                    "a crack is at work");
                            expect(helper, !back.hullBurning(), "the hull burns");
                            expect(
                                    helper,
                                    level.getBlockState(brick[0]).getValue(SlagBrickBlock.CRACK)
                                            == SlagBrickBlock.HAIRLINE,
                                    "the brick is %s",
                                    level.getBlockState(brick[0]));
                            for (BlockPos pos :
                                    BlockPos.betweenClosed(feet.offset(-1, 0, -1), feet.offset(0, SHORT - 1, 0))) {
                                expect(helper, !level.getFluidState(pos).is(FluidTags.LAVA), "lava at %s", pos);
                            }
                            back.discard();
                        }));
    }
}
