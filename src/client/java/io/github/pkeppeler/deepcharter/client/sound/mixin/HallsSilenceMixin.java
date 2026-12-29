package io.github.pkeppeler.deepcharter.client.sound.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pkeppeler.deepcharter.client.sound.HallsSilence;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.BiomeAmbientSoundsHandler;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.registries.BuiltInRegistries;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Leaves the Singing Halls' chime out for a charter that has driven the Great Listener off (#929). Target: the one
 * {@code SoundManager.play} in {@code BiomeAmbientSoundsHandler.tick()}, which plays a biome's additions when their
 * roll comes up; the mood sound's is in a lambda of its own.
 */
@Mixin(BiomeAmbientSoundsHandler.class)
public abstract class HallsSilenceMixin {
    @Shadow
    @Final
    private LocalPlayer player;

    @WrapOperation(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/client/sounds/SoundManager;play(Lnet/minecraft/client/resources/sounds/SoundInstance;)Lnet/minecraft/client/sounds/SoundEngine$PlayResult;"))
    private SoundEngine.PlayResult deepcharter$leaveOut(
            SoundManager sounds, SoundInstance sound, Operation<SoundEngine.PlayResult> play) {
        boolean out = BuiltInRegistries.SOUND_EVENT
                .getOptional(sound.getIdentifier())
                .filter(event -> HallsSilence.leavesOut(player, event))
                .isPresent();
        return out ? SoundEngine.PlayResult.NOT_STARTED : play.call(sounds, sound);
    }
}
