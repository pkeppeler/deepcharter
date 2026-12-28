package io.github.pkeppeler.deepcharter.layer.gen;

import java.util.Arrays;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Writes the many blocks of a layer's feature into its own chunk, straight into the section where that is all
 * {@code ProtoChunk.setBlockState} would do: a chunk not yet lit keeps no light, and every heightmap it keeps ignores a
 * block two or more under its height ({@code Heightmap.update}). A layer lies deep under its columns' tops, so nearly
 * every write skips the lock and the heightmaps' work (#2162, #2563, as ADR 0090 does for the surface rule). A chunk
 * that is no plain unlit {@code ProtoChunk}, or lacks a heightmap, is written through {@code setBlockState}.
 */
public final class ChunkWrites {
    private final ChunkAccess chunk;
    private final int firstX;
    private final int firstZ;
    /** For each column ({@code x * 16 + z}), the Y below which a write goes straight into the section. */
    private final int[] below;

    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    public ChunkWrites(ChunkAccess chunk) {
        this.chunk = chunk;
        this.firstX = chunk.getPos().getMinBlockX();
        this.firstZ = chunk.getPos().getMinBlockZ();
        this.below = directBelow(chunk);
    }

    /** Writes {@code state} in row {@code y} of the chunk's column {@code x}, {@code z}, each 0 to 15. */
    public void set(int x, int y, int z, BlockState state) {
        set(chunk.getSection(chunk.getSectionIndex(y)), x, y, z, state);
    }

    /**
     * The same for a caller that holds {@code section}, the chunk's own at row {@code y}: to look it up for each of
     * the 30,000 blocks a flood writes in a chunk was a fifth of the flood's time (#2563).
     */
    public void set(LevelChunkSection section, int x, int y, int z, BlockState state) {
        if (y < below[x * 16 + z]) {
            // false: no ThreadingDetector lock, as ADR 0090's surface writes; nothing else changes.
            section.setBlockState(x, y & 15, z, state, false);
        } else {
            chunk.setBlockState(pos.set(firstX + x, y, firstZ + z), state, Block.UPDATE_CLIENTS);
            // It may have lowered a heightmap, so the column's later writes go this way too.
            below[x * 16 + z] = Integer.MIN_VALUE;
        }
    }

    private static int[] directBelow(ChunkAccess chunk) {
        int[] below = new int[256];
        Arrays.fill(below, Integer.MIN_VALUE);
        if (chunk.getClass() != ProtoChunk.class
                || chunk.getPersistedStatus().isOrAfter(ChunkStatus.INITIALIZE_LIGHT)) {
            return below;
        }
        Set<Heightmap.Types> kept = chunk.getPersistedStatus().heightmapsAfter();
        for (Heightmap.Types type : kept) {
            if (!chunk.hasPrimedHeightmap(type)) {
                return below;
            }
        }
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int lowest = Integer.MAX_VALUE;
                for (Heightmap.Types type : kept) {
                    lowest = Math.min(lowest, chunk.getHeight(type, x, z));
                }
                below[x * 16 + z] = lowest;
            }
        }
        return below;
    }
}
