package io.github.pkeppeler.deepcharter.client.handbook.mixin;

import io.github.pkeppeler.deepcharter.layer.LayerChain;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.tutorial.Tutorial;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps vanilla's beginner tutorial off in a Deep Charter world (#2255). Target: the head of {@code Tutorial.tick()}.
 * The reasons are in ADR 0221.
 */
@Mixin(Tutorial.class)
public abstract class TutorialMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    public abstract void stop();

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void deepcharter$keepOff(CallbackInfo ci) {
        ClientLevel level = minecraft.level;
        if (level != null && LayerChain.count(level.registryAccess()) > 0) {
            stop();
            ci.cancel();
        }
    }
}
