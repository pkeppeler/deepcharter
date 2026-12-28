package io.github.pkeppeler.deepcharter.pod;

/**
 * Tunables for rock that is hot to cut ({@link HotRock}, ADR 0311), read as {@code HotRockTuning.DEFAULT.thing()}.
 *
 * @param hullPerSlab hull that a slab of it costs the pod that bores it, before a radiator
 * @param tellTicks   ticks between two lines on the bar that say so while a pilot goes on boring
 */
public record HotRockTuning(float hullPerSlab, int tellTicks) {
    public static final HotRockTuning DEFAULT = new HotRockTuning(120f, 200);

    public HotRockTuning {
        if (!(hullPerSlab >= 0f) || tellTicks < 1) {
            throw new IllegalArgumentException("hot rock costs no less than no hull, and is told of now and then, got "
                    + hullPerSlab + " and " + tellTicks);
        }
    }
}
