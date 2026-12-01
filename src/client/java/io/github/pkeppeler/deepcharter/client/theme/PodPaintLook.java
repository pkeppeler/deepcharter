package io.github.pkeppeler.deepcharter.client.theme;

import io.github.pkeppeler.deepcharter.pod.HullPaint;
import io.github.pkeppeler.deepcharter.theme.ThemeData;
import java.util.Arrays;
import java.util.List;

/**
 * The colours of the hull paints ({@code theme/pod.json}, #383, #1601): one key per {@link HullPaint}, named for its id
 * ({@code "rust": "#9E4634"}). Each pod wears the paint its coat names ({@code PodCoat}), and a pack restyles a paint
 * on F3+T. The set of paints is the server's: a pack recolours them and cannot add one.
 *
 * <p>{@code ThemeLooksTest} holds the mod's own colours apart, in the dark and under red-green colour blindness, and
 * against the terminal's glass.
 *
 * @param paints            the colour of each paint as opaque ARGB, in {@link HullPaint} order, one for every paint
 * @param swatchBorderColor the thin neutral frame round a paint's swatch on a screen, so a dark paint stands off the
 *                          glass without a green tint
 */
public record PodPaintLook(List<Integer> paints, int swatchBorderColor) {
    public PodPaintLook {
        if (paints.size() != HullPaint.values().length) {
            throw new IllegalArgumentException("the pod paint palette needs a colour for each of "
                    + List.of(HullPaint.values()) + ", got " + paints.size());
        }
        paints = List.copyOf(paints);
    }

    public static PodPaintLook current() {
        return UiTheme.current().pod();
    }

    public static PodPaintLook of(ThemeData d) {
        return new PodPaintLook(
                Arrays.stream(HullPaint.values())
                        .map(paint -> d.color(paint.id()))
                        .toList(),
                d.color("swatchBorderColor"));
    }

    /** The colour of {@code paint}, opaque ARGB. */
    public int colorOf(HullPaint paint) {
        return paints.get(paint.ordinal());
    }
}
