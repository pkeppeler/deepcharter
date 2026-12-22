package io.github.pkeppeler.deepcharter.surface;

/**
 * Tunables for the surface feature, read as {@code SurfaceTuning.DEFAULT.thing()}.
 *
 * @param greatStalkChance  the chance that a fungal stalk the world grows is a great stalk, when the ground and the air above it have room
 * @param ordinaryMaxHeight the most blocks in an ordinary stalk column
 * @param scatterSpeed      how fast a burst block's drops fly out, in blocks a tick
 * @param lotCrates         the salvage crates a player's lot sets down in the yard (#1945): a Mole and a scanner for 9
 *                          players in 10 ({@code SalvageLotsTest} measures it)
 * @param lotPatchCrates    the crates of one patch of a lot, as many as a worldgen patch of the yard tries for
 * @param lotSpread         how far a lot's crate may stand from its patch's centre, in blocks east and south
 * @param lotRerolls        how many times a patch whose ground takes too few crates moves to a new centre
 * @param yardInner         the yard's inner radius from the colony's centre: {@code surface/yard.json}'s
 *                          {@code min_inclusive}
 * @param yardOuter         the yard's outer radius, the same file's {@code max_exclusive}
 */
public record SurfaceTuning(
        double greatStalkChance,
        int ordinaryMaxHeight,
        double scatterSpeed,
        int lotCrates,
        int lotPatchCrates,
        int lotSpread,
        int lotRerolls,
        int yardInner,
        int yardOuter) {
    public static final SurfaceTuning DEFAULT = new SurfaceTuning(0.02, 6, 0.1, 24, 8, 4, 16, 100, 160);

    public SurfaceTuning {
        if (lotCrates < 1 || lotPatchCrates < 1 || lotSpread < 0 || lotRerolls < 0) {
            throw new IllegalArgumentException(
                    "a salvage lot needs crates, patches of at least one, and no negative spread or rerolls");
        }
        if (yardOuter - yardInner <= 3 * (lotSpread + 2)) {
            throw new IllegalArgumentException("the yard ring " + yardInner + " to " + yardOuter
                    + " is too narrow for a patch spread of " + lotSpread);
        }
    }
}
