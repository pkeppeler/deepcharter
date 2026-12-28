package io.github.pkeppeler.deepcharter.client.pod.mixin;

import java.util.List;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Rewraps chat's lines to its width now (#1888). {@code rescaleChat} does the same and says so by scrolling chat back
 * to the bottom; the rewrap alone ends there too, its lines being added back to an empty chat, so a cap that changes
 * under an open chat reads the scroll first and puts it back (#2731). And the wrapped lines themselves, which say how
 * high chat stands now (#2557).
 */
@Mixin(ChatComponent.class)
public interface ChatComponentAccess {
    @Accessor("trimmedMessages")
    List<GuiMessage.Line> deepcharter$trimmedMessages();

    @Accessor("chatScrollbarPos")
    int deepcharter$chatScrollbarPos();

    /** Whether a message arrived since the player scrolled back, which colours the scroll bar. */
    @Accessor("newMessageSinceScroll")
    boolean deepcharter$newMessageSinceScroll();

    @Accessor("newMessageSinceScroll")
    void deepcharter$setNewMessageSinceScroll(boolean newMessage);

    @Invoker("refreshTrimmedMessages")
    void deepcharter$refreshTrimmedMessages();
}
