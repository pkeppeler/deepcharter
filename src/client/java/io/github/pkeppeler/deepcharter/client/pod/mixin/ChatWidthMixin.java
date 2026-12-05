package io.github.pkeppeler.deepcharter.client.pod.mixin;

import io.github.pkeppeler.deepcharter.client.pod.ChatKeepsClear;
import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Chat wraps short of the cockpit's readout plate (#1888, ADR 0147). Target: the return of the instance
 * {@code ChatComponent.getWidth()}, the width in GUI pixels that both the wrap of a new line and the drawing of every
 * line and its backdrop read, so the two never disagree.
 */
@Mixin(ChatComponent.class)
abstract class ChatWidthMixin {
    @Inject(method = "getWidth()I", at = @At("RETURN"), cancellable = true)
    private void deepcharter$keepClear(CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(ChatKeepsClear.width(cir.getReturnValueI()));
    }
}
