package io.github.pkeppeler.deepcharter.client.ui;

import java.util.Optional;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.navigation.ScreenRectangle;

/**
 * The place of the latest click that changed the page, held for as long as a second click there is the other half of a
 * double click (ADR 0292). It outlives the screen: that click lands on the next one, where vanilla flags no double
 * click. Client thread only.
 */
public final class DoubleClickHold {
    private record Held(ScreenRectangle place, long millis) {}

    private static Optional<Held> held = Optional.empty();

    private DoubleClickHold() {}

    /** A click in {@code place} at {@code millis} changed the page. */
    public static void hold(ScreenRectangle place, long millis) {
        held = Optional.of(new Held(place, millis));
    }

    /** Whether a click at {@code x}, {@code y} at {@code millis} is that click's second half, and presses nothing. */
    public static boolean holds(double x, double y, long millis) {
        return held.filter(last -> millis - last.millis() < MouseHandler.DOUBLE_CLICK_THRESHOLD_MS
                        && last.place().containsPoint((int) x, (int) y))
                .isPresent();
    }
}
