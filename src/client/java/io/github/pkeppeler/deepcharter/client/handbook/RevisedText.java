package io.github.pkeppeler.deepcharter.client.handbook;

import io.github.pkeppeler.deepcharter.handbook.Revisions;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

/** The handbook's text as a revision prints it (#2753). */
final class RevisedText {
    private RevisedText() {}

    /** The key of the text {@code base} has at {@code revision}. */
    static String key(String base, int revision) {
        return Revisions.key(base, revision, Language.getInstance()::has);
    }

    /** {@code text}, a translatable line, as {@code revision} prints it, with the same arguments. */
    static Component of(Component text, int revision) {
        if (text.getContents() instanceof TranslatableContents line) {
            String key = key(line.getKey(), revision);
            if (!key.equals(line.getKey())) {
                return Component.translatable(key, line.getArgs());
            }
        }
        return text;
    }
}
