package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.market.Money;
import java.lang.reflect.Field;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;

/**
 * The lines the client's chat has received, oldest first. {@code ChatComponent.getRecentChat} is what the player typed, not what the
 * server sent, so this reads the private {@code allMessages} list.
 */
public final class ChatLines {
    private ChatLines() {}

    /**
     * Waits for the hangar's offer of the tow job (#2204), then clears chat. A charter is told once, soon after it has
     * reached layer 1, so a test that compares pixels where chat is drawn calls this before its first picture, and no
     * line arrives between two of them.
     */
    public static void clearTheJobOffer(ClientGameTestContext context) {
        String offer = Component.translatable(
                        "deepcharter.hangar.job.offer", Money.format(HangarTuning.DEFAULT.jobBounty()))
                .getString();
        ClientWait.until(
                context,
                "the tow job's offer in chat",
                client -> received(client).contains(offer));
        context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
    }

    public static List<String> received(Minecraft client) {
        try {
            Field field = client.gui.hud.getChat().getClass().getDeclaredField("allMessages");
            field.setAccessible(true);
            List<?> messages = (List<?>) field.get(client.gui.hud.getChat());
            return messages.stream()
                    .map(message -> ((GuiMessage) message).content().getString())
                    .toList();
        } catch (ReflectiveOperationException e) {
            throw new LinkageError("the chat has no allMessages list; the test reads it by name", e);
        }
    }
}
