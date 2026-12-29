package io.github.pkeppeler.deepcharter.test.support;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.test.support.DrawnText.Drawn;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import net.minecraft.client.input.KeyEvent;

/** Turns the sheets of an initialised handbook, and reads its page counter from the text it draws. Client thread. */
public final class HandbookSheets {
    private static final Pattern COUNTER = Pattern.compile("(\\d+) / (\\d+)");

    private HandbookSheets() {}

    /** The number the counter shows for the sheet in view. */
    public static int number(HandbookScreen screen) {
        return counter(screen, 1);
    }

    /** How many sheets the counter says the book has. */
    public static int total(HandbookScreen screen) {
        return counter(screen, 2);
    }

    private static int counter(HandbookScreen screen, int group) {
        for (Drawn drawn : DrawnText.of(screen)) {
            Matcher matcher = COUNTER.matcher(drawn.text());
            if (matcher.matches()) {
                return Integer.parseInt(matcher.group(group));
            }
        }
        throw new AssertionError("the handbook draws no page counter: " + text(screen));
    }

    /** What the sheet in view draws, joined into one line. */
    public static String text(HandbookScreen screen) {
        return DrawnText.of(screen).stream()
                .map(Drawn::text)
                .collect(Collectors.joining(" "))
                .replaceAll("\\s+", " ");
    }

    /** Opens page {@code page} on its first sheet and lets the flip end. */
    public static void open(HandbookScreen screen, int page) {
        screen.goTo(page);
        settle(screen);
    }

    /** Turns to the next sheet with the right arrow and lets the flip end. Returns whether there was one. */
    public static boolean next(HandbookScreen screen) {
        int before = number(screen);
        screen.keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, 0, 0));
        settle(screen);
        return number(screen) != before;
    }

    /** From the first sheet of page {@code page}, turns to the first sheet on which every one of {@code words} is. */
    public static void turnTo(HandbookScreen screen, int page, List<String> words) {
        open(screen, page);
        while (!words.stream().allMatch(text(screen)::contains)) {
            if (!next(screen)) {
                throw new AssertionError("no sheet from page " + page + " on has all of " + words);
            }
        }
    }

    /** Lets a running flip end: until then the screen draws the sheet it leaves. */
    public static void settle(HandbookScreen screen) {
        for (int tick = 0; tick < HandbookScreenTuning.current().flipTicks(); tick++) {
            screen.tick();
        }
    }
}
