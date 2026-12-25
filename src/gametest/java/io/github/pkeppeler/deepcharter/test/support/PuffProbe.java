package io.github.pkeppeler.deepcharter.test.support;

/** How many specks the spore sacs have breathed out on this client (#1205). Render thread only. Test code only. */
public final class PuffProbe {
    private static int specks;

    private PuffProbe() {}

    public static void speck() {
        specks++;
    }

    public static int specks() {
        return specks;
    }
}
