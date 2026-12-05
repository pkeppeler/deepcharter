package io.github.pkeppeler.deepcharter.client.pod.mixin;

import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Rewraps chat's lines to its width now (#1888). {@code rescaleChat} does the same but also scrolls chat back to the
 * bottom, which a cap that changes under an open chat must not do.
 */
@Mixin(ChatComponent.class)
public interface ChatComponentAccess {
    @Invoker("refreshTrimmedMessages")
    void deepcharter$refreshTrimmedMessages();
}
