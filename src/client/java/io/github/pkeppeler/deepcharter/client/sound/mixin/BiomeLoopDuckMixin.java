package io.github.pkeppeler.deepcharter.client.sound.mixin;

import io.github.pkeppeler.deepcharter.client.sound.DreadBed;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.BiomeAmbientSoundsHandler;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The layer's drone ducks under the Retained's dread bed (#1450, ADR 0109). Target: the tail of {@code
 * BiomeAmbientSoundsHandler.LoopSoundInstance.tick()}, which sets the loop's volume afresh from its own fade each tick,
 * so the duck multiplies in once and never compounds.
 */
@Mixin(BiomeAmbientSoundsHandler.LoopSoundInstance.class)
public abstract class BiomeLoopDuckMixin extends AbstractTickableSoundInstance {
    protected BiomeLoopDuckMixin(SoundEvent event, SoundSource source, RandomSource random) {
        super(event, source, random);
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void deepcharter$duck(CallbackInfo ci) {
        volume *= DreadBed.droneGain();
    }
}
