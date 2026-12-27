package io.github.pkeppeler.deepcharter.layer.gen;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.RoomSeal;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

/**
 * A square of a flooded cavern's floor in layer 4, for a feature to stand something on (#2550): found in a chunk that
 * is being generated, made level, and cleared to still water when it has to be.
 *
 * @param x    the square's lowest column
 * @param z    likewise
 * @param side its blocks across
 * @param y    the row over the floor
 */
record FloodedFloor(int x, int z, int side, int y) {
    /**
     * The floor under the open water of the square: the middle of the rows where its columns first meet rock, going
     * down from {@code from} to {@code to}. A column that is rock at the start (a pillar) says nothing, and a square
     * of such columns gets {@code fallback}.
     */
    static FloodedFloor below(ChunkAccess chunk, int x, int z, int side, int from, int to, int fallback) {
        List<Integer> floors = new ArrayList<>();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < side; dx++) {
            for (int dz = 0; dz < side; dz++) {
                if (!open(chunk.getBlockState(at.set(x + dx, from, z + dz)))) {
                    continue;
                }
                for (int row = from - 1; row >= to; row--) {
                    if (!open(chunk.getBlockState(at.set(x + dx, row, z + dz)))) {
                        floors.add(row + 1);
                        break;
                    }
                }
            }
        }
        floors.sort(Integer::compare);
        return new FloodedFloor(x, z, side, floors.isEmpty() ? fallback : floors.get(floors.size() / 2));
    }

    /** Fills what is open in the row under the square with the row's rock, so what stands on it does not hang. */
    void lay(ChunkAccess chunk, Band band) {
        BlockState rock = LayerBlocks.stratum(band, y - 1).defaultBlockState();
        for (BlockPos at : BlockPos.betweenClosed(x, y - 1, z, x + side - 1, y - 1, z + side - 1)) {
            BlockState state = chunk.getBlockState(at);
            if (state.isAir() || !state.getFluidState().isEmpty() || RoomSeal.needsSealing(state)) {
                set(chunk, at, rock);
            }
        }
    }

    /**
     * Clears {@code rows} rows over the floor to still water, after the shell round them is sealed against lava and
     * gas.
     */
    void clear(ChunkAccess chunk, Band band, int rows) {
        for (BlockPos at : BlockPos.betweenClosed(x - 1, y - 1, z - 1, x + side, y + rows, z + side)) {
            BlockState state = chunk.getBlockState(at);
            if (RoomSeal.needsSealing(state) && !state.is(Blocks.WATER)) {
                set(chunk, at, LayerBlocks.stratum(band, at.getY()).defaultBlockState());
            }
        }
        for (BlockPos at : BlockPos.betweenClosed(x, y, z, x + side - 1, y + rows - 1, z + side - 1)) {
            if (!chunk.getBlockState(at).is(Blocks.WATER)) {
                set(chunk, at, Blocks.WATER.defaultBlockState());
            }
        }
    }

    private static boolean open(BlockState state) {
        return state.isAir() || state.is(Blocks.WATER);
    }

    static void set(ChunkAccess chunk, BlockPos at, BlockState state) {
        chunk.setBlockState(at.immutable(), state, Block.UPDATE_CLIENTS);
    }
}
