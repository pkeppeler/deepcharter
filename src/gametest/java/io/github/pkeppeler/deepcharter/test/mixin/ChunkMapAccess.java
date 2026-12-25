package io.github.pkeppeler.deepcharter.test.mixin;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import java.util.Queue;
import java.util.function.BooleanSupplier;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * For {@link ChunkMapUnloadMixin} and {@link ChunkMapSaveMixin}: the unload queue, its runner, and one chunk save; the light report reads
 * a chunk's holder; and the offer vanilla makes when a chunk comes to tick and the drop of a chunk from a player's
 * view, which SeamDataAheadTest makes on demand. WreckLocatorTest looks for a chunk among those waiting to be saved.
 */
@Mixin(value = ChunkMap.class, remap = false)
public interface ChunkMapAccess {
    @Accessor("unloadQueue")
    Queue<Runnable> deepcharter$unloadQueue();

    @Accessor("pendingUnloads")
    Long2ObjectLinkedOpenHashMap<ChunkHolder> deepcharter$pendingUnloads();

    @Invoker("save")
    boolean deepcharter$save(ChunkAccess chunk);

    @Invoker("processUnloads")
    void deepcharter$processUnloads(BooleanSupplier hasMoreTime);

    @Invoker("onChunkReadyToSend")
    void deepcharter$onChunkReadyToSend(ChunkHolder holder, LevelChunk chunk);

    @SuppressWarnings("DoNotCallSuggester") // the body is replaced by Mixin
    @Invoker("dropChunk")
    static void deepcharter$dropChunk(ServerPlayer player, ChunkPos chunk) {
        throw new AssertionError("replaced by the mixin");
    }

    @Invoker("getVisibleChunkIfPresent")
    @Nullable
    ChunkHolder deepcharter$visibleHolder(long chunk);
}
