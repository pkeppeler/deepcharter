package io.github.pkeppeler.deepcharter.client.theme;

import io.github.pkeppeler.deepcharter.theme.ThemeData;

/**
 * How a find set's plinth reads ({@code theme/plinth.json}, #1878): the plaque on its front, engraved with the set's
 * count and "???" until the set is whole, and with the set's name after. Colours are ARGB; the text's size is a share
 * of a block.
 *
 * @param countColor the count ("4 OF 6") and the "???" of a set still growing
 * @param wholeColor the name of a whole set
 * @param textScale the size of one font pixel on the plaque, in blocks
 */
public record PlinthLook(int countColor, int wholeColor, double textScale) {
    public static PlinthLook current() {
        return UiTheme.current().plinth();
    }

    public static PlinthLook of(ThemeData d) {
        return new PlinthLook(d.color("countColor"), d.color("wholeColor"), d.decimal("textScale", 0.002, 0.05));
    }
}
