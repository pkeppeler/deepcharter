package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.test.support.PlainLightMap;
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

/**
 * Undoes {@code DataLayerStorageMapMixin} for an engine built in {@link PlainLightMap#with}, so a test can compare the two.
 * Inert otherwise. It applies after the mod's own mixin (a higher priority), so its hand is the last on the field.
 */
@Mixin(value = DataLayerStorageMap.class, priority = 1500)
public abstract class PlainLightMapMixin {
    @Shadow
    @Final
    @Mutable
    protected Long2ObjectOpenHashMap<DataLayer> map;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void deepcharter$keepVanillas(Long2ObjectOpenHashMap<DataLayer> given, CallbackInfo ci) {
        if (given instanceof PlainLightMap) {
            map = given;
        } else if (PlainLightMap.wanted()) {
            map = new PlainLightMap();
        }
    }
}
