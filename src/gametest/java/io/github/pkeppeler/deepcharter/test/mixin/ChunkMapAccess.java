package io.github.pkeppeler.deepcharter.test.mixin;

import java.util.Queue;
import java.util.function.BooleanSupplier;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * For {@link ChunkMapUnloadMixin} and {@link ChunkMapSaveMixin}: the unload queue, its runner, and one chunk save; the light report reads
 * a chunk's holder; and the offer vanilla makes when a chunk comes to tick, which SeamDataAheadTest makes on demand.
 */
@Mixin(value = ChunkMap.class, remap = false)
public interface ChunkMapAccess {
    @Accessor("unloadQueue")
    Queue<Runnable> deepcharter$unloadQueue();

    @Invoker("save")
    boolean deepcharter$save(ChunkAccess chunk);

    @Invoker("processUnloads")
    void deepcharter$processUnloads(BooleanSupplier hasMoreTime);

    @Invoker("onChunkReadyToSend")
    void deepcharter$onChunkReadyToSend(ChunkHolder holder, LevelChunk chunk);

    @Invoker("getVisibleChunkIfPresent")
    @Nullable
    ChunkHolder deepcharter$visibleHolder(long chunk);
}
