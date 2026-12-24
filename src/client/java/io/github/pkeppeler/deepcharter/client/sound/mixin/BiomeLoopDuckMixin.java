package io.github.pkeppeler.deepcharter.client.sound.mixin;

import io.github.pkeppeler.deepcharter.client.sound.DreadBed;
import io.github.pkeppeler.deepcharter.client.sound.VoiceDuck;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.DroneShare;
import io.github.pkeppeler.deepcharter.sound.SoundTuning;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.BiomeAmbientSoundsHandler;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The biome ambient loops, two changes. The layer's drone ducks under the Retained's dread bed (#1450), and under
 * Hal's radio, a transmission or a terminal's hum (#2304); the surface's wind ducks under the bed alone (ADR 0109).
 * Target: the tail of {@code BiomeAmbientSoundsHandler.LoopSoundInstance.tick()}, which sets the loop's volume afresh
 * from its own fade each tick, so the duck multiplies in once and never compounds.
 *
 * <p>And the surface's wind plays on the Weather slider, not Ambient/Environment (#1942): players turn Weather down to
 * quiet it. It stays the biome loop, so it keeps vanilla's fade between biomes; only the slider it reports changes. The
 * sound engine reads the source through {@code getSource()} each time, when it files the sound and for its volume.
 */
@Mixin(BiomeAmbientSoundsHandler.LoopSoundInstance.class)
public abstract class BiomeLoopDuckMixin extends AbstractTickableSoundInstance {
    protected BiomeLoopDuckMixin(SoundEvent event, SoundSource source, RandomSource random) {
        super(event, source, random);
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void deepcharter$duck(CallbackInfo ci) {
        float dread = DreadBed.droneGain();
        volume *= isSurfaceWind() ? dread : DroneShare.lowest(SoundTuning.DEFAULT, dread, VoiceDuck.level());
    }

    @Override
    public SoundSource getSource() {
        return isSurfaceWind() ? SoundSource.WEATHER : super.getSource();
    }

    @Unique
    private boolean isSurfaceWind() {
        return getIdentifier().equals(DeepSound.AMBIENT_SURFACE_LOOP.event().location());
    }
}
