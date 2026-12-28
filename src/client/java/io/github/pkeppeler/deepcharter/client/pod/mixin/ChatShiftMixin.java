package io.github.pkeppeler.deepcharter.client.pod.mixin;

import io.github.pkeppeler.deepcharter.client.pod.ChatKeepsClear;
import java.util.function.Consumer;
import net.minecraft.client.gui.components.ChatComponent;
import org.joml.Matrix3x2f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Chat starts right of the panel at the left of its rows (#2731). Target: the pose chat sets before it fills or draws
 * anything, in the one private {@code extractRenderState} behind both its drawing and {@code captureClickableText}, so
 * the lines, their backdrops, what the pointer hovers and what a click hits all move together.
 */
@Mixin(ChatComponent.class)
abstract class ChatShiftMixin {
    @ModifyArg(
            method =
                    "extractRenderState(Lnet/minecraft/client/gui/components/ChatComponent$ChatGraphicsAccess;IILnet/minecraft/client/gui/components/ChatComponent$DisplayMode;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/client/gui/components/ChatComponent$ChatGraphicsAccess;updatePose(Ljava/util/function/Consumer;)V"))
    private Consumer<Matrix3x2f> deepcharter$beside(Consumer<Matrix3x2f> vanilla) {
        return pose -> {
            pose.translate(ChatKeepsClear.shift(), 0f);
            vanilla.accept(pose);
        };
    }
}
