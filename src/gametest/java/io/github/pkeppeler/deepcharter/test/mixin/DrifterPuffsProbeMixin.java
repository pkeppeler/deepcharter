package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.client.creature.DrifterPuffs;
import io.github.pkeppeler.deepcharter.test.support.ChainProbe;
import io.github.pkeppeler.deepcharter.test.support.SacProbe;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets {@link SacProbe} count the specks a spore sac breathes out (#1205), as each is made, and {@link ChainProbe} note
 * where a link of a chain pops (#1206). Test code only.
 */
@Mixin(value = DrifterPuffs.class, remap = false)
public abstract class DrifterPuffsProbeMixin {
    @Inject(
            method = "breatheOut",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/client/multiplayer/ClientLevel;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
    private static void deepcharter$countSpeck(CallbackInfo ci) {
        SacProbe.speck();
    }

    @Inject(method = "pop", at = @At("HEAD"))
    private static void deepcharter$notePop(Vec3 at, CallbackInfo ci) {
        ChainProbe.popped(at);
    }
}
