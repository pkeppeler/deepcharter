package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.test.support.AbsoluteWrites;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tells {@link AbsoluteWrites} while a chunk finishes its generation, so the writes of that step are not charged to the
 * test whose tick loaded the chunk. Target: {@code LevelChunk.postProcessGeneration}, at its head and its return; it
 * runs as a chunk becomes full and in 26.3 ticks each fluid worldgen marked for it: lava facing a cave flows from there
 * (#1966). A throw out of it skips the return: {@link AbsoluteWrites#enter} clears the span at the next test tick.
 */
@Mixin(value = LevelChunk.class, remap = false)
public abstract class LevelChunkPostProcessMixin {
    @Inject(method = "postProcessGeneration(Lnet/minecraft/server/level/ServerLevel;)V", at = @At("HEAD"))
    private void deepcharter$startGenerating(ServerLevel level, CallbackInfo ci) {
        AbsoluteWrites.generating(true);
    }

    @Inject(method = "postProcessGeneration(Lnet/minecraft/server/level/ServerLevel;)V", at = @At("RETURN"))
    private void deepcharter$stopGenerating(ServerLevel level, CallbackInfo ci) {
        AbsoluteWrites.generating(false);
    }
}
