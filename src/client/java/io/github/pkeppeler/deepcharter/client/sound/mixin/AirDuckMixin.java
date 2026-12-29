package io.github.pkeppeler.deepcharter.client.sound.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pkeppeler.deepcharter.client.sound.AirDuck;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Starts the loud sounds of the Great Listener's fight lower while the player's air runs out (#929, {@link AirDuck}).
 * Target: {@code SoundEngine.calculateVolume(SoundInstance)}, which the engine asks once as a sound starts, and again
 * when a slider moves. How far off a sound is heard is worked out elsewhere, and stays.
 */
@Mixin(SoundEngine.class)
public abstract class AirDuckMixin {
    @WrapOperation(
            method = "calculateVolume(Lnet/minecraft/client/resources/sounds/SoundInstance;)F",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/resources/sounds/SoundInstance;getVolume()F"))
    private float deepcharter$duck(SoundInstance sound, Operation<Float> volume) {
        // The engine takes a volume over 1 for 1, once it has worked out how far that is heard.
        float share = AirDuck.share(sound.getIdentifier(), sound.getSource());
        return share < 1 ? share * Math.min(1f, volume.call(sound)) : volume.call(sound);
    }
}
