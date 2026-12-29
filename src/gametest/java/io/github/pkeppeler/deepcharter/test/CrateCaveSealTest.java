package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.gen.AirFaceLiningFeature;
import io.github.pkeppeler.deepcharter.layer.gen.CrateCaveFeature;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.Fluids;
import org.jspecify.annotations.Nullable;

/**
 * A crate cave leaves no fluid facing its air (#2028). The zone fill runs before the caves are carved, and since #2024
 * it places no fluid where it would face a cell it could flow into; a crate cave opens cells after it, so the carve
 * must seal what the fill left round them, or a lava source hangs still on the cave's wall, where nothing ticks it.
 * Both tests run in layer 2, whose fill places the most lava.
 */
public class CrateCaveSealTest {
    /** The layer: its fill places lava all through it. */
    private static final int LAYER = 2;

    /** The low corner, x = z, of the 4 x 4 fresh chunks the worldgen case reads. */
    private static final int SCAN = 62720;

    /** The chunks along each side of the worldgen case's square. */
    private static final int SCAN_CHUNKS = 4;

    /** The high corner, x = z, of the worldgen case's square. */
    private static final int SCAN_LAST = SCAN + 16 * SCAN_CHUNKS - 1;

    /** How far {@link #lavaNear} looks from an air cell, in blocks. */
    private static final int LAVA_REACH = 2;

    /** The low corner, x = z, of the chunk the carve case builds in. */
    private static final int SITE = 62656;

    /** The carve case's centre row, above layer 2's floor. */
    private static final int SITE_ROW = 120;

    /**
     * More open cells than a crate cave holds (its box: the widest half width, a block of jitter each way, and the
     * tallest half height): a pocket this big is a cavern, not a crate cave.
     */
    private static final int CRATE_CAVE_CELLS = (2 * CrateCaveFeature.MAX_HALF_WIDTH + 3)
            * (2 * CrateCaveFeature.MAX_HALF_WIDTH + 3)
            * (2 * CrateCaveFeature.MAX_HALF_HEIGHT + 1);

    /** Vanilla's lava delay outside an ultrawarm dimension, in ticks. */
    private static final int LAVA_DELAY = 30;

    /** The opened cell holds lava within this many ticks of the break. */
    private static final int FLOW_TICKS = 2 * LAVA_DELAY + 5;

    /** The cells next to an open cell that a fluid would flow into it from: above it and its four sides. */
    private static final Direction[] INTO = {
        Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST
    };

    /**
     * In the fresh chunks of layer 2 the worldgen case reads, no crate cave's air has a fluid above it or beside it, so
     * no lava hangs still on its walls. Lava lies within two blocks of some cave's air, so the rock round the caves
     * held lava for the carve to seal.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS)
    public void aFreshCrateCaveHasNoFluidFacingItsAir(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, LAYER);
        LayerChain.Band band = TestLayers.band(level, LAYER);
        FarChunks.whenBlocksLoaded(helper, FarChunks.overBlocks(level, SCAN, SCAN, SCAN_LAST, SCAN_LAST), () -> {
            Set<BlockPos> seen = new HashSet<>();
            List<String> faults = new ArrayList<>();
            int caves = 0;
            int nearLava = 0;
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int y = band.minY() + 1; y < band.maxY(); y++) {
                for (int x = SCAN; x <= SCAN_LAST; x++) {
                    for (int z = SCAN; z <= SCAN_LAST; z++) {
                        if (!level.getBlockState(pos.set(x, y, z)).is(LayerBlocks.CAVE_CRATE)) {
                            continue;
                        }
                        for (Direction side : Direction.values()) {
                            BlockPos start = pos.relative(side);
                            if (!readable(start)
                                    || seen.contains(start)
                                    || !level.getBlockState(start).isAir()) {
                                continue;
                            }
                            Set<BlockPos> air = pocket(level, start, seen);
                            if (air.size() > CRATE_CAVE_CELLS) {
                                continue;
                            }
                            caves++;
                            nearLava += lavaNear(level, air) ? 1 : 0;
                            for (BlockPos open : air) {
                                facing(level, open).ifPresent(faults::add);
                            }
                        }
                    }
                }
            }
            expect(
                    helper,
                    faults.isEmpty(),
                    "a crate cave in layer %d at %s faces a fluid: %s",
                    LAYER,
                    SCAN,
                    faults.stream().limit(5).toList());
            expect(
                    helper,
                    caves > 0 && nearLava > 0,
                    "%d crate caves in layer %d at %s, %d of them with lava within two blocks: the case is not met",
                    caves,
                    LAYER,
                    SCAN,
                    nearLava);
            helper.succeed();
        });
    }

    /**
     * The largest cave, carved by the feature's own code into rock laced with lava sources (one in every other cell,
     * each sealed in rock on all sides), leaves no fluid above or beside its air; and lava behind its wall flows into
     * the wall once the wall is broken.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + FLOW_TICKS)
    public void theCarveSealsLavaAndLavaBehindTheWallFlowsWhenOpened(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, LAYER);
        LayerChain.Band band = TestLayers.band(level, LAYER);
        BlockPos centre = new BlockPos(SITE + 8, band.minY() + SITE_ROW, SITE + 8);
        BlockPos[] wall = {null};
        FarChunks.awaitEntityTicking(helper, level, centre, () -> wall[0] = carveIntoLava(helper, level, band, centre));
        int[] ticks = {0};
        TestTicks.each(helper, () -> {
            BlockPos opened = wall[0];
            if (opened == null) {
                return;
            }
            int now = ++ticks[0];
            if (now == 1) {
                expect(helper, level.destroyBlock(opened, false), "the wall cell %s did not break", opened);
                return;
            }
            if (level.getFluidState(opened).is(FluidTags.LAVA)) {
                helper.succeed();
                return;
            }
            expect(
                    helper,
                    now < FLOW_TICKS,
                    "the lava behind the cave's wall did not flow into %s, broken %d ticks ago (vanilla: %d); it holds"
                            + " %s",
                    opened,
                    now,
                    LAVA_DELAY,
                    level.getBlockState(opened));
        });
    }

    /**
     * Laces the rows round {@code centre} with sealed lava, carves the largest cave there, checks no fluid faces its
     * air, and answers a wall cell of rock that has cave air on one side and lava behind it on another.
     */
    private static BlockPos carveIntoLava(
            GameTestHelper helper, ServerLevel level, LayerChain.Band band, BlockPos centre) {
        int half = CrateCaveFeature.MAX_HALF_HEIGHT;
        int lowest = centre.getY() - half - 2;
        int highest = centre.getY() + half + 2;
        // Rock first, through rows a row above and below the lava, so no lava is ever placed beside air.
        for (int y = lowest; y <= highest; y++) {
            BlockState rock = LayerBlocks.stratum(band, y).defaultBlockState();
            for (int x = SITE; x < SITE + 16; x++) {
                for (int z = SITE; z < SITE + 16; z++) {
                    level.setBlock(new BlockPos(x, y, z), rock, Block.UPDATE_CLIENTS);
                }
            }
        }
        int laced = 0;
        for (int y = lowest + 1; y < highest; y++) {
            for (int x = SITE + 1; x < SITE + 15; x++) {
                for (int z = SITE + 1; z < SITE + 15; z++) {
                    if ((x + y + z) % 2 == 0) {
                        level.setBlock(new BlockPos(x, y, z), Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
                        laced++;
                    }
                }
            }
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(SITE >> 4, SITE >> 4);
        if (chunk == null) {
            throw failure(helper, "the chunk at %s is not loaded", centre);
        }
        CrateCaveFeature.Cave largest = new CrateCaveFeature.Cave(
                LAYER, 0, 0, 2, 3, 1.0F, 1, CrateCaveFeature.MAX_HALF_WIDTH, CrateCaveFeature.MAX_HALF_HEIGHT);
        expect(
                helper,
                CrateCaveFeature.carve(chunk, RandomSource.create(0), centre, largest, band, List.of()),
                "the feature would not carve its largest cave at %s in rock laced with %d lava sources",
                centre,
                laced);
        List<BlockPos> air = new ArrayList<>();
        List<String> faults = new ArrayList<>();
        @Nullable BlockPos wall = null;
        for (int y = lowest; y <= highest; y++) {
            for (int x = SITE; x < SITE + 16; x++) {
                for (int z = SITE; z < SITE + 16; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!level.getBlockState(pos).isAir()) {
                        continue;
                    }
                    air.add(pos);
                    facing(level, pos).ifPresent(faults::add);
                    wall = wall != null ? wall : wallBefore(level, pos);
                }
            }
        }
        expect(helper, !air.isEmpty(), "the feature carved no air at %s", centre);
        expect(
                helper,
                faults.isEmpty(),
                "%d cells of the cave carved at %s face a fluid, for example %s",
                faults.size(),
                centre,
                faults.stream().limit(5).toList());
        if (wall == null) {
            throw failure(helper, "no wall cell of the cave at %s has lava behind it: the case is not met", centre);
        }
        return wall;
    }

    /**
     * A rock cell beside the open cell {@code open}, on a side, with a lava source behind it on another side, or null.
     */
    private static @Nullable BlockPos wallBefore(ServerLevel level, BlockPos open) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos wall = open.relative(side);
            if (!level.getBlockState(wall).is(LayerBlocks.GROUND)) {
                continue;
            }
            for (Direction behind : Direction.Plane.HORIZONTAL) {
                if (behind != side.getOpposite()
                        && level.getFluidState(wall.relative(behind)).isSourceOfType(Fluids.LAVA)) {
                    return wall;
                }
            }
        }
        return null;
    }

    /**
     * Why the open cell {@code open} is a fault, if a cell above it or beside it holds a fluid that would flow into it.
     * An open cell is one the zone fill's rule calls open (#2024): no fluid in it, and air, growth or any other block
     * a fluid replaces.
     */
    private static Optional<String> facing(ServerLevel level, BlockPos open) {
        BlockState there = level.getBlockState(open);
        if (!there.getFluidState().isEmpty()
                || !(there.is(AirFaceLiningFeature.OPEN) || there.canBeReplaced(Fluids.LAVA))) {
            return Optional.empty();
        }
        for (Direction side : INTO) {
            BlockPos next = open.relative(side);
            if (!level.getFluidState(next).isEmpty()) {
                return Optional.of(level.getBlockState(next) + " at " + next + " faces the air at " + open);
            }
        }
        return Optional.empty();
    }

    /**
     * The air cells joined to {@code start} that are {@link #readable}, stopping a little past a crate cave's size;
     * each is added to {@code seen}. A cell that is not readable counts as a wall.
     */
    private static Set<BlockPos> pocket(ServerLevel level, BlockPos start, Set<BlockPos> seen) {
        Set<BlockPos> air = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(start);
        seen.add(start);
        while (!queue.isEmpty() && air.size() <= CRATE_CAVE_CELLS) {
            BlockPos pos = queue.poll();
            air.add(pos);
            for (Direction side : Direction.values()) {
                BlockPos next = pos.relative(side);
                if (readable(next)
                        && !seen.contains(next)
                        && level.getBlockState(next).isAir()) {
                    seen.add(next);
                    queue.add(next);
                }
            }
        }
        return air;
    }

    /**
     * Whether every read round {@code pos} ({@link #LAVA_REACH} blocks) stays inside the scanned square's loaded
     * chunks.
     */
    private static boolean readable(BlockPos pos) {
        return Math.min(pos.getX(), pos.getZ()) >= SCAN + LAVA_REACH
                && Math.max(pos.getX(), pos.getZ()) <= SCAN_LAST - LAVA_REACH;
    }

    /** Whether a lava source lies within {@link #LAVA_REACH} blocks of any of {@code air}, straight along an axis. */
    private static boolean lavaNear(ServerLevel level, Set<BlockPos> air) {
        for (BlockPos pos : air) {
            for (Direction side : Direction.values()) {
                for (int step = 1; step <= LAVA_REACH; step++) {
                    if (level.getFluidState(pos.relative(side, step)).isSourceOfType(Fluids.LAVA)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
