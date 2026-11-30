package io.github.pkeppeler.deepcharter.client.theme;

import io.github.pkeppeler.deepcharter.pod.HullPaint;
import io.github.pkeppeler.deepcharter.theme.ThemeData;
import java.util.Arrays;
import java.util.List;

/**
 * The colours of the hull paints ({@code theme/pod.json}, #383, #1601): one key per {@link HullPaint}, named for its id
 * ({@code "rust": "#B5503C"}). Each pod wears the paint its coat names ({@code PodCoat}), and a pack restyles a paint
 * on F3+T. The set of paints is the server's: a pack recolours them and cannot add one.
 *
 * <p>The mod's own colours stay inside the Mars-at-dusk palette and read apart from one another and against the
 * terminal's dark glass, where the pod switch shows a chip of each ({@code ThemeLooksTest} holds both).
 *
 * @param paints the colour of each paint as opaque ARGB, in {@link HullPaint} order, one for every paint
 */
public record PodPaintLook(List<Integer> paints) {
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
        return new PodPaintLook(Arrays.stream(HullPaint.values())
                .map(paint -> d.color(paint.id()))
                .toList());
    }

    /** The colour of {@code paint}, opaque ARGB. */
    public int colorOf(HullPaint paint) {
        return paints.get(paint.ordinal());
    }
}
