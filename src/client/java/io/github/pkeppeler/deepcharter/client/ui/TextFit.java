package io.github.pkeppeler.deepcharter.client.ui;

/**
 * How a lang line fits the panel that draws it (#1559): {@code over} is how many pixels it runs past the panel, 0 or
 * less when it fits, and {@code room} names the panel's room at the size it was laid out at.
 */
public record TextFit(int over, String room) {
    /** A line its panel does not draw at this size (a sheet too narrow for the margin column): nothing to overflow. */
    public static TextFit notDrawn(String why) {
        return new TextFit(Integer.MIN_VALUE, why);
    }

    public boolean overflows() {
        return over > 0;
    }
}
