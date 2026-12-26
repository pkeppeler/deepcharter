package io.github.pkeppeler.deepcharter.client.pod.mixin;

import java.util.List;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Rewraps chat's lines to its width now (#1888). {@code rescaleChat} does the same but also scrolls chat back to the
 * bottom, which a cap that changes under an open chat must not do. And the wrapped lines themselves, which say how
 * high chat stands now (#2557).
 */
@Mixin(ChatComponent.class)
public interface ChatComponentAccess {
    @Accessor("trimmedMessages")
    List<GuiMessage.Line> deepcharter$trimmedMessages();

    @Invoker("refreshTrimmedMessages")
    void deepcharter$refreshTrimmedMessages();
}
