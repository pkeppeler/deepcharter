package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.network.chat.Component;

/**
 * What the repair station shows, read as a player reads it: the scroll line it draws, its narration and its buttons.
 */
public final class RepairRows {
    /** The scroll line starts "3-5 OF 9": the first and last row shown, and the count (lang key {@code screen.deepcharter.repair.scroll}). */
    private static final Pattern SCROLL = Pattern.compile("^(\\d+)-\\d+ OF (\\d+)");

    private RepairRows() {}

    /** The index of the first row shown: the scroll line's first number less one, or 0 when the list fits and the screen draws no scroll line. Client thread. */
    public static int firstRow(RepairStationScreen screen) {
        for (RepairStationScreen.TextLine line : screen.textLines()) {
            Matcher matcher = SCROLL.matcher(line.text());
            if (matcher.find()) {
                return Integer.parseInt(matcher.group(1)) - 1;
            }
        }
        return 0;
    }

    /**
     * How many rows the shown tab's list holds: the scroll line's count, or, when the list fits and draws none, the row
     * buttons shown (all of them, less the tabs and CLOSE). Client thread.
     */
    public static int rowCount(RepairStationScreen screen) {
        for (RepairStationScreen.TextLine line : screen.textLines()) {
            Matcher matcher = SCROLL.matcher(line.text());
            if (matcher.find()) {
                return Integer.parseInt(matcher.group(2));
            }
        }
        int tabs = tabbed(screen) ? RepairStationScreen.Tab.values().length : 0;
        return ClientChecks.buttons(screen).size() - tabs - 1;
    }

    /** Whether the screen has the station's tabs: the Company Store's is one list without them. */
    private static boolean tabbed(RepairStationScreen screen) {
        return ClientChecks.buttons(screen).stream()
                .anyMatch(button -> button.getMessage().getString().equals(label(RepairStationScreen.Tab.REPAIRS)));
    }

    /**
     * The tab shown, which the narration names; the Store's one list reads as SUPPLIES. Client thread.
     */
    public static RepairStationScreen.Tab tab(RepairStationScreen screen) {
        if (!tabbed(screen)) {
            return RepairStationScreen.Tab.SUPPLIES;
        }
        String narration = screen.getNarrationMessage().getString();
        for (RepairStationScreen.Tab tab : RepairStationScreen.Tab.values()) {
            if (narration.contains(label(tab) + " tab")) {
                return tab;
            }
        }
        throw new AssertionError("the narration names no tab: " + narration);
    }

    /** The tab's label as its button reads. */
    public static String label(RepairStationScreen.Tab tab) {
        return Component.translatable(
                        "screen.deepcharter.repair.tab." + tab.name().toLowerCase(Locale.ROOT))
                .getString();
    }
}
