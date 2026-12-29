package io.github.pkeppeler.deepcharter.outpost;

import java.util.List;

/**
 * Tunables for the ratings (#989, ADR 0076), read as {@code RatingTuning.DEFAULT.thing()}.
 *
 * @param layers  what each built layer asks of a block, layer 1 first: index 0 is layer 1. The surface asks nothing, and a depth with no
 *                entry has no rated material yet. A test pins its length to the layers the campaign world builds, so a new layer cannot
 *                ship without ratings
 * @param maxLevel the highest level a block tag can give: tags {@code rating/<axis>/1} up to this one are read
 */
public record RatingTuning(List<Ratings> layers, int maxLevel) {
    /**
     * (A) Ratings bite from layer 3 (CREATURES section 9: "below layer 2"; the earlier note "rated materials matter
     * from layer 3 on"), so layers 1 and 2 ask nothing. Layer 3 (#972) asks pressure and quake 2 of its huge caverns
     * and heat and flooding 1: green shale, slag brick and the Company kit hold there, layer 1's packed shale does not.
     * Layer 4 (#2162) is flooded and deeper, so flooding and pressure step up to 2 and 3: the pod's seals (#2163)
     * hold it from a tier 3 hull. The Company's blocks and slag brick are rated pressure 3, so the kit and its fix
     * hold layer 4; of the rock, only basalt and layer 4's own siltstone do, and green shale stops at 2.
     * Layer 5 (#2563) is dry crystal, cold and deeper: pressure and quake step up to 4 and 3, heat and flooding stay.
     * That leaves a stock suit the 60 s dry that every row has to. The Company's blocks and slag brick go up with it,
     * so the kit and its fix still hold every built layer.
     */
    public static final RatingTuning DEFAULT = new RatingTuning(
            List.of(
                    Ratings.NONE,
                    Ratings.NONE,
                    new Ratings(1, 2, 1, 2),
                    new Ratings(1, 3, 2, 2),
                    new Ratings(1, 4, 2, 3),
                    new Ratings(3, 4, 2, 3),
                    new Ratings(3, 4, 2, 4)),
            5);

    public RatingTuning {
        layers = List.copyOf(layers);
        if (maxLevel < 1) {
            throw new IllegalArgumentException("maxLevel must be at least 1, got " + maxLevel);
        }
        for (Ratings ratings : layers) {
            for (RatingAxis axis : RatingAxis.values()) {
                if (ratings.of(axis) > maxLevel) {
                    throw new IllegalArgumentException("a layer asks " + axis + " " + ratings.of(axis)
                            + ", above the highest tag level " + maxLevel);
                }
            }
        }
        for (int i = 1; i < layers.size(); i++) {
            for (RatingAxis axis : RatingAxis.values()) {
                if (layers.get(i).of(axis) < layers.get(i - 1).of(axis)) {
                    throw new IllegalArgumentException(
                            "depth never asks less: layer " + (i + 1) + " asks less " + axis + " than layer " + i);
                }
            }
        }
    }
}
