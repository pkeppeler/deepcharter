package io.github.pkeppeler.deepcharter.layer.gen;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.FindClearance;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

/**
 * Keeps crate caves (#1899) out of the casing of the Conduit and its wall. {@link CrateCaveFeature} runs on a
 * worldgen thread and reads no saved data, so it cannot keep away from the Conduit; the casing is set later, on the
 * chunk's load. That load fills the part of a crate cave within {@link FindClearance#BLOCKS} of the casing with the
 * layer's rock, as it turns finds there back into rock (#1659), so a pod boring beside the Conduit meets no cave
 * there, and the casing never cuts one open.
 *
 * <p>A crate cave is told from other air by its shape alone, since nothing records it: the hollow it belongs to,
 * through air and crates face to face, holds a cave crate, fits in the largest box {@link CrateCaveFeature.Cave} can
 * carve, and keeps {@link CrateCaveFeature#EDGE} blocks from its chunk's sides, as a cave's air does. A cavern, a
 * shaft, a wreck's chamber or a pilot's bore fails that and is left alone; so is a crate cave a pilot has opened onto a
 * bore taller or wider than a cave. Every rule is a guard against filling a hollow that is not a cave; the search
 * never reads past the chunk.
 */
public final class CrateCaveClearance {
    private CrateCaveClearance() {}

    /**
     * Fills the cells of each crate cave in {@code chunk} that lie within {@link FindClearance#BLOCKS} of the box from
     * {@code min} to {@code max} (both inclusive) with the layer's rock. Only the chunk is written (ADR 0088), with no
     * updates, as {@link FindClearance#clear(ChunkAccess, BlockPos, BlockPos)} does; rows outside a layer are left.
     */
    public static void clear(Level level, ChunkAccess chunk, BlockPos min, BlockPos max) {
        ChunkPos at = chunk.getPos();
        int fromX = Math.max(min.getX() - FindClearance.BLOCKS, at.getMinBlockX());
        int toX = Math.min(max.getX() + FindClearance.BLOCKS, at.getMaxBlockX());
        int fromZ = Math.max(min.getZ() - FindClearance.BLOCKS, at.getMinBlockZ());
        int toZ = Math.min(max.getZ() + FindClearance.BLOCKS, at.getMaxBlockZ());
        int fromY = Math.max(min.getY() - FindClearance.BLOCKS, chunk.getMinY());
        int toY = Math.min(max.getY() + FindClearance.BLOCKS, chunk.getMinY() + chunk.getHeight() - 1);
        if (fromX > toX || fromZ > toZ) {
            return;
        }
        LongSet judged = new LongOpenHashSet();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = fromX; x <= toX; x++) {
            for (int z = fromZ; z <= toZ; z++) {
                for (int y = fromY; y <= toY; y++) {
                    long cell = BlockPos.asLong(x, y, z);
                    if (judged.contains(cell) || !isHollow(chunk.getBlockState(pos.set(x, y, z)))) {
                        continue;
                    }
                    LongList cave = caveFrom(chunk, cell, judged);
                    for (int i = 0; i < cave.size(); i++) {
                        pos.set(cave.getLong(i));
                        if (pos.getX() >= fromX
                                && pos.getX() <= toX
                                && pos.getZ() >= fromZ
                                && pos.getZ() <= toZ
                                && pos.getY() >= fromY
                                && pos.getY() <= toY) {
                            Optional<Block> rock = LayerBlocks.layerGroundOf(level, pos.getY());
                            if (rock.isPresent()) {
                                chunk.setBlockState(pos, rock.get().defaultBlockState(), 0);
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * The cells of the crate cave that holds {@code start}, or none when its hollow is no crate cave. Every cell the
     * search reaches joins {@code judged}: a later search that meets one is in a hollow already judged no cave (a cave
     * is closed, so no other search can reach it), and stops there, so a cavern by the casing costs one search, not one
     * per cell.
     */
    private static LongList caveFrom(ChunkAccess chunk, long start, LongSet judged) {
        ChunkPos at = chunk.getPos();
        LongSet reached = new LongOpenHashSet();
        LongList cells = new LongArrayList();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        reached.add(start);
        queue.enqueue(start);
        int minX = BlockPos.getX(start);
        int maxX = minX;
        int minY = BlockPos.getY(start);
        int maxY = minY;
        int minZ = BlockPos.getZ(start);
        int maxZ = minZ;
        boolean crate = false;
        boolean cave = true;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        search:
        while (!queue.isEmpty()) {
            long cell = queue.dequeueLong();
            cells.add(cell);
            int x = BlockPos.getX(cell);
            int y = BlockPos.getY(cell);
            int z = BlockPos.getZ(cell);
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
            if (maxX - minX >= CrateCaveFeature.MAX_SPAN
                    || maxZ - minZ >= CrateCaveFeature.MAX_SPAN
                    || maxY - minY >= CrateCaveFeature.MAX_HEIGHT
                    || x < at.getMinBlockX() + CrateCaveFeature.EDGE
                    || x > at.getMaxBlockX() - CrateCaveFeature.EDGE
                    || z < at.getMinBlockZ() + CrateCaveFeature.EDGE
                    || z > at.getMaxBlockZ() - CrateCaveFeature.EDGE
                    || y == chunk.getMinY()
                    || y == chunk.getMinY() + chunk.getHeight() - 1) {
                cave = false;
                break;
            }
            crate |= chunk.getBlockState(pos.set(x, y, z)).is(LayerBlocks.CAVE_CRATE);
            for (Direction side : Direction.values()) {
                long next = BlockPos.offset(cell, side);
                if (reached.contains(next) || !isHollow(chunk.getBlockState(pos.set(next)))) {
                    continue;
                }
                if (judged.contains(next)) {
                    cave = false;
                    break search;
                }
                reached.add(next);
                queue.enqueue(next);
            }
        }
        judged.addAll(reached);
        return cave && crate ? cells : LongList.of();
    }

    /** What a crate cave is made of: its air and its crates. */
    private static boolean isHollow(BlockState state) {
        return state.isAir() || state.is(LayerBlocks.CAVE_CRATE);
    }
}
