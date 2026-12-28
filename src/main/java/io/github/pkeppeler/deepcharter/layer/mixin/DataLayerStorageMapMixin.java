package io.github.pkeppeler.deepcharter.layer.mixin;

import io.github.pkeppeler.deepcharter.layer.SharedSectionMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.DataLayerStorageMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Gives the light engine's section map a copy that shares what did not change: {@link SharedSectionMap}, ADR 0308. */
@Mixin(DataLayerStorageMap.class)
public abstract class DataLayerStorageMapMixin {
    @Shadow
    @Final
    @Mutable
    protected Long2ObjectOpenHashMap<DataLayer> map;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void deepcharter$shareTheSections(Long2ObjectOpenHashMap<DataLayer> given, CallbackInfo ci) {
        if (!(given instanceof SharedSectionMap)) {
            map = SharedSectionMap.of(given);
        }
    }
}
