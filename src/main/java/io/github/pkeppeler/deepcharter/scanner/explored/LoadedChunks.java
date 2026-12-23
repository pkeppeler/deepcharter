package io.github.pkeppeler.deepcharter.scanner.explored;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import org.jspecify.annotations.Nullable;

/**
 * As {@link io.github.pkeppeler.deepcharter.scanner.LoadedBlocks}, for many reads in one tick: each chunk is looked up
 * once. A wide scan reads a hundred thousand blocks out of a dozen chunks. Make one for a tick and let it go.
 */
final class LoadedChunks implements BlockGetter {
    private final ServerLevel level;
    private final Long2ObjectOpenHashMap<Optional<LevelChunk>> chunks = new Long2ObjectOpenHashMap<>();
    private long lastKey = ChunkPos.INVALID_CHUNK_POS;
    private Optional<LevelChunk> last = Optional.empty();

    LoadedChunks(ServerLevel level) {
        this.level = level;
    }

    ServerLevel level() {
        return level;
    }

    /** The chunk of the block column ({@code x}, {@code z}), or empty when it is not loaded. */
    private Optional<LevelChunk> chunk(int x, int z) {
        int chunkX = SectionPos.blockToSectionCoord(x);
        int chunkZ = SectionPos.blockToSectionCoord(z);
        long key = ChunkPos.pack(chunkX, chunkZ);
        if (key != lastKey) {
            last = chunks.computeIfAbsent(
                    key, any -> Optional.ofNullable(level.getChunkSource().getChunkNow(chunkX, chunkZ)));
            lastKey = key;
        }
        return last;
    }

    /** Whether {@code pos} can be read: in a loaded chunk, and inside the world. */
    boolean knows(BlockPos pos) {
        return !level.isOutsideBuildHeight(pos) && chunk(pos.getX(), pos.getZ()).isPresent();
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        Optional<LevelChunk> chunk = chunk(pos.getX(), pos.getZ());
        return chunk.isPresent() && !level.isOutsideBuildHeight(pos)
                ? chunk.get().getBlockState(pos)
                : Blocks.AIR.defaultBlockState();
    }

    @Override
    public FluidState getFluidState(BlockPos pos) {
        return getBlockState(pos).getFluidState();
    }

    @Override
    public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
        return null;
    }

    @Override
    public int getHeight() {
        return level.getHeight();
    }

    @Override
    public int getMinY() {
        return level.getMinY();
    }
}
