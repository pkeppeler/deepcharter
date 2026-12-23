package io.github.pkeppeler.deepcharter.client.ui;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.Arrays;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.KeybindContents;
import net.minecraft.network.chat.contents.TranslatableContents;

/** Words the keys a line names: in the objective line, the block hints and the server's chat and action bar lines. */
public final class KeyWords {
    private KeyWords() {}

    public static void init() {
        // The chat and action bar lines the server sends name keys too.
        ClientReceiveMessageEvents.MODIFY_GAME.register(
                (message, overlay) -> message.getContents() instanceof TranslatableContents words
                                && words.getKey().contains(DeepCharter.MOD_ID + ".")
                        ? worded(Minecraft.getInstance().options, message)
                        : message);
    }

    /**
     * {@code text} with each key it names worded for the player: an unchanged binding reads as the plain action or key
     * ("right-click", "Space"), a rebound one in brackets.
     */
    public static Component worded(Options options, Component text) {
        // Rebuilt around the same style and siblings, so a line keeps its colors, its hover and its click.
        MutableComponent said = switch (text.getContents()) {
            case KeybindContents keybind ->
                Arrays.stream(options.keyMappings)
                        .filter(mapping -> mapping.getName().equals(keybind.getName()))
                        .findFirst()
                        .map(mapping -> keyName(mapping).copy())
                        .orElseGet(() -> MutableComponent.create(keybind));
            case TranslatableContents words ->
                Component.translatableWithFallback(
                        words.getKey(),
                        words.getFallback(),
                        Arrays.stream(words.getArgs())
                                .map(arg -> arg instanceof Component part ? worded(options, part) : arg)
                                .toArray());
            default -> MutableComponent.create(text.getContents());
        };
        said.setStyle(text.getStyle());
        text.getSiblings().forEach(sibling -> said.append(worded(options, sibling)));
        return said;
    }

    private static Component keyName(KeyMapping mapping) {
        if (!mapping.isDefault()) {
            return Component.literal("[")
                    .append(mapping.getTranslatedKeyMessage())
                    .append("]");
        }
        return mapping.getName().equals("key.use")
                ? Component.translatable("hud.deepcharter.objective.right_click")
                : mapping.getTranslatedKeyMessage();
    }
}
