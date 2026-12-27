package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.test.support.DrawnText.Drawn;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The hangar terminal's price and Mole status lines as the screen draws them ({@link DrawnText}). A block opens with
 * the text of its lang key before the first argument and closes with the line that ends in the last word of the key's
 * text after the last argument, or, for a text that ends with an argument, with the last of the lines a line height
 * apart. The screen must be laid out. Client thread.
 */
public final class HangarDrawn {
    private static final String ARGUMENT = "\u0000";
    private static final String PRICES_KEY = "screen.deepcharter.hangar.restore_prices";
    private static final int PRICES_ARGUMENTS = 10;

    private HangarDrawn() {}

    /**
     * The wrapped lines of the status of the player's Mole as {@code key} words them, top to bottom; empty when the
     * screen draws none.
     */
    public static List<Drawn> moleLines(Screen screen, String key, int arguments) {
        return block(DrawnText.of(screen), key, arguments);
    }

    /** The wrapped lines of the restore prices, top to bottom; empty when the screen draws none. */
    public static List<Drawn> priceLines(Screen screen) {
        return block(DrawnText.of(screen), PRICES_KEY, PRICES_ARGUMENTS);
    }

    private static List<Drawn> block(List<Drawn> drawn, String key, int arguments) {
        Object[] marks = new Object[arguments];
        Arrays.fill(marks, ARGUMENT);
        String pattern = Component.translatable(key, marks).getString();
        // A text with no argument opens with its own first word and closes with its last.
        int firstMark = arguments == 0 ? pattern.indexOf(' ') : pattern.indexOf(ARGUMENT);
        String start = pattern.substring(0, firstMark);
        String lastWord = lastWord(arguments == 0 ? pattern : pattern.substring(pattern.lastIndexOf(ARGUMENT) + 1));
        int first = -1;
        for (int index = 0; index < drawn.size(); index++) {
            if (drawn.get(index).text().startsWith(start)) {
                first = index;
                break;
            }
        }
        if (first < 0) {
            return List.of();
        }
        if (lastWord.isEmpty()) {
            // The text ends with an argument, so no word marks its last line: the block is the lines under the first,
            // one line height apart at the same x.
            int step = Minecraft.getInstance().font.lineHeight
                    + CrtTuning.current().lineSpacing();
            int last = first;
            while (last + 1 < drawn.size()
                    && drawn.get(last + 1).box().x() == drawn.get(first).box().x()
                    && drawn.get(last + 1).box().y() == drawn.get(last).box().y() + step) {
                last++;
            }
            return drawn.subList(first, last + 1);
        }
        for (int index = first; index < drawn.size(); index++) {
            if (drawn.get(index).text().endsWith(lastWord)) {
                return drawn.subList(first, index + 1);
            }
        }
        throw new AssertionError("the block '" + start + "...' opens but no drawn line ends in '" + lastWord + "': "
                + drawn.subList(first, drawn.size()));
    }

    private static String lastWord(String tail) {
        String trimmed = tail.trim();
        return trimmed.substring(trimmed.lastIndexOf(' ') + 1);
    }
}
