package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.layer.HandDrill;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.AirFaceLiningFeature;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;

/**
 * An opened worldgen lava source flows (#1966). Each test loads a chunk that no test has touched. Two find, in layer 2, a
 * lava source the zone fill placed in the top third of the layer, sealed in rock on every side, and open the rock
 * beside it: once by the call the pod drill clears a cell with ({@code level.destroyBlock}, {@code PodDrill}) and once
 * by a player's hand break. The lava must spread into the opened cell within twice vanilla's lava delay (30 ticks
 * outside an ultrawarm dimension), and the sealed source must have stood still until then: a source nothing opened is
 * not a bug. Two more check, in layers 1 and 2, that the fill leaves no lava source facing a cave, where it would hang
 * still.
 */
public class OpenedLavaFlowsTest {
    /** Vanilla's lava delay outside an ultrawarm dimension, in ticks. */
    private static final int LAVA_DELAY = 30;
    /** The opened cell holds lava within this many ticks of the break. */
    private static final int FLOW_TICKS = 2 * LAVA_DELAY + 5;
    /** Ticks the sealed source is watched before it is opened, to show it stands still. */
    private static final int SEALED_TICKS = LAVA_DELAY + 5;
    /** The layer whose zone fill places lava in its top third. */
    private static final int LAYER = 2;
    /** The top third of the layer. */
    private static final int ZONE = 0;
    /** Local columns kept off the chunk's edge, so the flow stays in the chunk the test claims. */
    private static final int EDGE = 4;

    /** A worldgen lava source and the rock beside it that the test opens. */
    private record Target(BlockPos lava, BlockPos rock) {}

    /** A drilled cell: the pod drill's own call. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + SEALED_TICKS + FLOW_TICKS)
    public void aWorldgenLavaSourceFlowsIntoACellTheDrillOpensBesideIt(GameTestHelper helper) {
        run(helper, 62464, (level, target) -> {
            expect(
                    helper,
                    level.destroyBlock(target.rock(), false),
                    "the drill's call did not clear %s",
                    target.rock());
        });
    }

    /** A cell broken by hand, through the server's own break path, with a drill that cuts layer 2's rock. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + SEALED_TICKS + FLOW_TICKS)
    public void aWorldgenLavaSourceFlowsIntoACellBrokenByHandBesideIt(GameTestHelper helper) {
        MockPlayer miner = MockPlayers.join(helper, "Lava miner");
        run(helper, 62528, (level, target) -> {
            miner.teleportTo(level, Vec3.atCenterOf(target.rock()), 0f, 0f);
            miner.player().setGameMode(GameType.CREATIVE);
            miner.player()
                    .setItemInHand(
                            InteractionHand.MAIN_HAND,
                            new ItemStack(BuiltInRegistries.ITEM.getValue(HandDrill.ROCK_DRILL.itemId())));
            expect(
                    helper,
                    miner.player().gameMode.destroyBlock(target.rock()),
                    "the hand break of %s was refused",
                    target.rock());
        });
    }

    /**
     * The fill leaves no lava source facing a cell it could flow into, in layer 1, where the lava is Deep Claim's, in
     * the bottom third. A crate cave, carved after the fill, seals its own shell (#2028), so one in the chunk is held
     * to the same rule.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS)
    public void theFillLeavesNoLavaFacingACaveInLayer1(GameTestHelper helper) {
        assertNoLavaFacesACave(helper, 1, 62656);
    }

    /** The same in layer 2, whose lava is in the top third. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS)
    public void theFillLeavesNoLavaFacingACave(GameTestHelper helper) {
        assertNoLavaFacesACave(helper, LAYER, 62592);
    }

    /**
     * In a fresh chunk of {@code layer} at block {@code x, x}, every lava source has rock below it and on each side,
     * none of them air, growth or another block lava replaces, so none hangs still on a cave wall. The chunk has lava
     * and open cells both, so the case is met.
     */
    private static void assertNoLavaFacesACave(GameTestHelper helper, int layer, int x) {
        ServerLevel level = TestLayers.level(helper, layer);
        LayerChain.Band band = TestLayers.band(level, layer);
        BlockPos corner = new BlockPos(x, band.minY(), x);
        FarChunks.awaitEntityTicking(helper, level, corner, () -> {
            List<BlockPos> facing = new ArrayList<>();
            int sources = 0;
            int open = 0;
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int y = band.minY() + 1; y < band.maxY(); y++) {
                for (int dx = 0; dx < 16; dx++) {
                    for (int dz = 0; dz < 16; dz++) {
                        pos.set(corner.getX() + dx, y, corner.getZ() + dz);
                        if (level.getBlockState(pos).isAir()) {
                            open++;
                        }
                        if (!level.getFluidState(pos).isSourceOfType(Fluids.LAVA)) {
                            continue;
                        }
                        sources++;
                        for (Direction side : FLOW_SIDES) {
                            BlockState next = level.getBlockState(pos.relative(side));
                            if (next.getFluidState().isEmpty()
                                    && (next.is(AirFaceLiningFeature.OPEN) || next.canBeReplaced(Fluids.LAVA))) {
                                facing.add(pos.immutable());
                                break;
                            }
                        }
                    }
                }
            }
            expect(
                    helper,
                    facing.isEmpty(),
                    "%d of %d worldgen lava sources at %s face a cell lava could flow into, for example %s",
                    facing.size(),
                    sources,
                    corner,
                    facing.stream().limit(5).toList());
            expect(
                    helper,
                    sources > 0 && open > 0,
                    "the chunk at %s holds %d lava sources and %d open cells: the case is not met",
                    corner,
                    sources,
                    open);
            helper.succeed();
        });
    }

    /** The cells a lava source flows into: below and the four sides. */
    private static final Direction[] FLOW_SIDES = {
        Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST
    };

    /**
     * Loads the chunk at block {@code x, x} of layer 2, finds a sealed lava source there, watches it stand still for
     * {@link #SEALED_TICKS}, opens the rock beside it with {@code open}, and succeeds once lava is in the opened cell.
     */
    private static void run(GameTestHelper helper, int x, BiConsumer<ServerLevel, Target> open) {
        ServerLevel level = TestLayers.level(helper, LAYER);
        LayerChain.Band band = TestLayers.band(level, LAYER);
        BlockPos corner = new BlockPos(x, band.minY(), x);
        Target[] target = {null};
        int[] ticks = {0};
        FarChunks.awaitEntityTicking(
                helper,
                level,
                corner,
                () -> target[0] = find(level, band, corner)
                        .orElseThrow(() -> failure(
                                helper, "no sealed lava source in the top third of layer %d at %s", LAYER, corner)));
        TestTicks.each(helper, () -> {
            Target found = target[0];
            if (found == null) {
                return;
            }
            int now = ++ticks[0];
            expect(
                    helper,
                    level.getFluidState(found.lava()).isSourceOfType(Fluids.LAVA),
                    "the lava source at %s is gone after %d ticks",
                    found.lava(),
                    now);
            if (now < SEALED_TICKS) {
                expect(
                        helper,
                        !level.getFluidState(found.rock()).is(FluidTags.LAVA),
                        "the sealed source at %s spread into %s before anything opened it",
                        found.lava(),
                        found.rock());
                return;
            }
            if (now == SEALED_TICKS) {
                open.accept(level, found);
                return;
            }
            if (level.getFluidState(found.rock()).is(FluidTags.LAVA)) {
                helper.succeed();
                return;
            }
            expect(
                    helper,
                    now - SEALED_TICKS < FLOW_TICKS,
                    "the lava source at %s did not flow into %s, opened %d ticks ago (vanilla: %d); the cell holds %s",
                    found.lava(),
                    found.rock(),
                    now - SEALED_TICKS,
                    LAVA_DELAY,
                    level.getBlockState(found.rock()));
        });
    }

    /**
     * A lava source in the zone's rows of the chunk at {@code corner}, kept {@link #EDGE} off the chunk's edge, with no
     * air or fluid on any side and layer rock on one side to open.
     */
    private static Optional<Target> find(ServerLevel level, LayerChain.Band band, BlockPos corner) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = band.minY() + 1; y < band.maxY(); y++) {
            if (Zones.index(band.minY(), band.height(), y) != ZONE) {
                continue;
            }
            for (int dx = EDGE; dx < 16 - EDGE; dx++) {
                for (int dz = EDGE; dz < 16 - EDGE; dz++) {
                    pos.set(corner.getX() + dx, y, corner.getZ() + dz);
                    if (!level.getFluidState(pos).isSourceOfType(Fluids.LAVA) || !sealed(level, pos)) {
                        continue;
                    }
                    for (Direction side : Direction.Plane.HORIZONTAL) {
                        BlockPos rock = pos.relative(side);
                        if (level.getBlockState(rock).is(LayerBlocks.GROUND)) {
                            return Optional.of(new Target(pos.immutable(), rock));
                        }
                    }
                }
            }
        }
        return Optional.empty();
    }

    /** No side of {@code pos} is air or holds a fluid. */
    private static boolean sealed(ServerLevel level, BlockPos pos) {
        for (Direction side : Direction.values()) {
            BlockState state = level.getBlockState(pos.relative(side));
            if (state.isAir() || !state.getFluidState().isEmpty()) {
                return false;
            }
        }
        return true;
    }
}
