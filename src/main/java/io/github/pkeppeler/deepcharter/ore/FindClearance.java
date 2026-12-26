package io.github.pkeppeler.deepcharter.ore;

import io.github.pkeppeler.deepcharter.scanner.LateGround;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

/**
 * Keeps finds (#1659) out of the walls of the hollows the game itself makes: a claim shaft, an outpost's hall, the
 * Conduit. A find is a detour, so none is left within {@link #BLOCKS} of one, where a pilot passing by would meet it
 * without leaving the way. A find there goes back to the rock it sits in. A pilot's own bore cannot be known when the
 * rock is made; the fill's per-block roll keeps the share it crosses small (mechanics.md, Finds).
 */
public final class FindClearance {
    /** How far from a hollow no find is left: its wall and the block behind it. */
    public static final int BLOCKS = 2;

    private FindClearance() {}

    /**
     * Turns every find in {@code chunk} within {@link #BLOCKS} of the box from {@code min} to {@code max} (both
     * inclusive) back into its host rock. Only the chunk is written (ADR 0088), with no updates: for worldgen and a
     * chunk's own load.
     */
    public static void clear(ChunkAccess chunk, BlockPos min, BlockPos max) {
        ChunkPos at = chunk.getPos();
        int fromX = Math.max(min.getX() - BLOCKS, at.getMinBlockX());
        int toX = Math.min(max.getX() + BLOCKS, at.getMaxBlockX());
        int fromZ = Math.max(min.getZ() - BLOCKS, at.getMinBlockZ());
        int toZ = Math.min(max.getZ() + BLOCKS, at.getMaxBlockZ());
        int fromY = Math.max(min.getY() - BLOCKS, chunk.getMinY());
        int toY = Math.min(max.getY() + BLOCKS, chunk.getMinY() + chunk.getHeight() - 1);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = fromX; x <= toX; x++) {
            for (int z = fromZ; z <= toZ; z++) {
                for (int y = fromY; y <= toY; y++) {
                    BlockState state = chunk.getBlockState(pos.set(x, y, z));
                    if (state.is(FindRegistry.FINDS)) {
                        chunk.setBlockState(pos, OreBlock.hostRock(state), 0);
                    }
                }
            }
        }
    }

    /**
     * The same round a box cut into a live level (an outpost's hall): each find goes back to its rock through the
     * level, so players see it. Only loaded chunks are read; the builder has loaded the ones its hall stands in. The
     * finds in one beside them that is on its way go once it is there.
     */
    public static void clear(ServerLevel level, BlockPos min, BlockPos max) {
        BlockPos from = min.offset(-BLOCKS, -BLOCKS, -BLOCKS);
        BlockPos to = max.offset(BLOCKS, BLOCKS, BLOCKS);
        clearLoaded(level, from, to);
        if (LoadedBlocks.isOnItsWay(level, from, to)) {
            LateGround.whenHere(level, from, to, () -> clearLoaded(level, from, to));
        }
    }

    private static void clearLoaded(ServerLevel level, BlockPos from, BlockPos to) {
        for (BlockPos pos : BlockPos.betweenClosed(from, to)) {
            if (!LoadedBlocks.isLoaded(level, pos)) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            if (state.is(FindRegistry.FINDS)) {
                // Rock for rock changes no neighbour's shape, and telling one could load its chunk.
                level.setBlock(pos, OreBlock.hostRock(state), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        }
    }
}
