package io.github.pkeppeler.deepcharter.test.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.pkeppeler.deepcharter.test.support.StageClock;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.chunk.storage.SerializableChunkData;
import org.spongepowered.asm.mixin.Mixin;

/** Study of #233, throwaway: times a chunk's encoding for its save. */
@Mixin(value = SerializableChunkData.class, remap = false)
@SuppressWarnings("UnusedMethod")
public abstract class StageSaveMixin {
    @WrapMethod(method = "write")
    private CompoundTag deepcharter$write(Operation<CompoundTag> original) {
        long from = StageClock.now();
        CompoundTag tag = original.call();
        StageClock.add("save.encode", from);
        return tag;
    }
}
