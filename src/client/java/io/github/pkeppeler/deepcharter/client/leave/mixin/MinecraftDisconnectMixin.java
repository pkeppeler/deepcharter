package io.github.pkeppeler.deepcharter.client.leave.mixin;

import io.github.pkeppeler.deepcharter.client.leave.ClientDisconnect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every way out of a world or server passes here, on the render thread (ADR 0254). */
@Mixin(Minecraft.class)
public class MinecraftDisconnectMixin {
    @Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;ZZ)V", at = @At("HEAD"))
    private void deepcharter$leaving(Screen next, boolean keepResourcePacks, boolean stopSounds, CallbackInfo ci) {
        ClientDisconnect.leaving();
    }
}
