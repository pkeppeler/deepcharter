package io.github.pkeppeler.deepcharter.test.mixin;

import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ChunkHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Holds a chunk's save back, as the game does while something is still writing to the chunk. For WreckLocatorTest. */
@Mixin(value = ChunkHolder.class, remap = false)
public interface ChunkHolderAccess {
    @Invoker("addSaveDependency")
    void deepcharter$addSaveDependency(CompletableFuture<?> until);
}
