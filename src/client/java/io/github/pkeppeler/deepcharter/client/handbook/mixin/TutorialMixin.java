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
 * Keeps vanilla's beginner tutorial off in a Deep Charter world (#2255, ADR 0221): it sends a new player to find a
 * tree, and the surface has none. Target: the head of {@code Tutorial.tick()}, the only place that starts a step. With
 * no step running nothing moves the tutorial on, so the player's saved {@code tutorialStep} stays as it was for their
 * other worlds.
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
        // The server sends its dimension types, so a server without the mod has no layers here.
        if (level != null && LayerChain.count(level.registryAccess()) > 0) {
            stop();
            ci.cancel();
        }
    }
}
