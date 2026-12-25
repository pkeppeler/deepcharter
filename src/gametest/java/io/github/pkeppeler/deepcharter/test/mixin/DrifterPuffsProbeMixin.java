package io.github.pkeppeler.deepcharter.test.mixin;

import com.geckolib.renderer.base.GeoRenderState;
import io.github.pkeppeler.deepcharter.client.creature.DrifterPuffs;
import io.github.pkeppeler.deepcharter.test.support.PuffProbe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lets {@link PuffProbe} count the specks a spore sac breathes out (#1205), as each is made. Test code only. */
@Mixin(value = DrifterPuffs.class, remap = false)
public abstract class DrifterPuffsProbeMixin {
    @Inject(
            method = "breatheOut",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/client/multiplayer/ClientLevel;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
    private static void deepcharter$countSpeck(GeoRenderState state, CallbackInfo ci) {
        PuffProbe.speck();
    }
}
