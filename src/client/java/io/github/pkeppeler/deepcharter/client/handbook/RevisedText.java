package io.github.pkeppeler.deepcharter.client.handbook;

import io.github.pkeppeler.deepcharter.handbook.Revisions;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;

/** The handbook's text as a revision prints it (#2753), and the read marks of what a page has changed. */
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

    /** The read marks of the passages of {@code page} that {@code revision} has changed: none on a book as issued. */
    static List<Identifier> passages(HandbookPage page, int revision) {
        Stream<String> keys = switch (page) {
            case HandbookPage.ChapterText text ->
                Stream.of(
                        HandbookScreen.textKey(text.id(), text.part()),
                        HandbookScreen.textMarginKey(text.id(), text.part()));
            case HandbookPage.Contract contract -> {
                String clauses = HandbookScreen.contractKey(contract.part());
                yield Stream.of(clauses, clauses + ".margin");
            }
            default -> Stream.of();
        };
        return keys.flatMap(base -> {
                    String key = key(base, revision);
                    return key.equals(base) ? Stream.of() : Stream.of(Revisions.passage(key));
                })
                .toList();
    }
}
