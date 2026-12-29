package io.github.pkeppeler.deepcharter.test.mixin;

import java.util.List;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** What chat holds and the width it wraps to and draws at, for the test that keeps it clear of the plate (#1888). */
@Mixin(ChatComponent.class)
public interface ChatComponentTestAccess {
    @Accessor("allMessages")
    List<GuiMessage> deepcharter$allMessages();

    @Accessor("trimmedMessages")
    List<GuiMessage.Line> deepcharter$trimmedMessages();

    @Accessor("chatScrollbarPos")
    int deepcharter$chatScrollbarPos();

    @Accessor("newMessageSinceScroll")
    boolean deepcharter$newMessageSinceScroll();

    @Invoker("getWidth")
    int deepcharter$width();
}
