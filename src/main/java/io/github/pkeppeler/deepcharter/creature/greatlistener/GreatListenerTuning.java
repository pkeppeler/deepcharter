package io.github.pkeppeler.deepcharter.creature.greatlistener;

/** Tunables of the Great Listener (#929), read as {@code GreatListenerTuning.DEFAULT.thing()}. */
public record GreatListenerTuning(Lair lair) {
    public static final GreatListenerTuning DEFAULT = new GreatListenerTuning(Lair.DEFAULT);

    /**
     * Its lair: a clearing of the Singing Halls, with a floor that it has grown over the wells under it.
     *
     * @param radius       blocks from the middle to the edge of the floor
     * @param height       rows of open air over the floor that it hangs in
     * @param lowColumns   columns under it that may have less than that
     * @param feetLeast    blocks from the middle, along each of the two axes, at which a foot stands at the least
     * @param feetMost     and at the most
     * @param mound        rows over the floor at which a foot may stand, on a mound that was there
     * @param cells        cells of six chunks each way round a crew that are looked at
     * @param lookTicks    ticks between two looks for a lair, each at one clearing
     * @param unseenBlocks how far off somebody may see the floor come: past it the Halls' fog hides it
     */
    public record Lair(
            int radius,
            int height,
            int lowColumns,
            int feetLeast,
            int feetMost,
            int mound,
            int cells,
            int lookTicks,
            double unseenBlocks) {
        static final Lair DEFAULT = new Lair(20, 32, 20, 6, 11, 6, 3, 20, 112);

        public Lair {
            if (height < 1
                    || lowColumns < 0
                    || feetLeast < 2
                    || feetMost < feetLeast
                    || Math.hypot(feetMost, feetMost) >= radius
                    || mound < 0
                    || cells < 1
                    || lookTicks < 1
                    || !(unseenBlocks > 0)) {
                throw new IllegalArgumentException("the feet stand on the lair's floor, out of its middle");
            }
        }
    }
}
