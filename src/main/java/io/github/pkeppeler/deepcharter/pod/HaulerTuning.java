package io.github.pkeppeler.deepcharter.pod;

/**
 * Tunables for the Hauler chassis (#2550), read as {@code HaulerTuning.DEFAULT.thing()}. The SPEC's table leans it
 * toward cargo; {@link PodHauler} applies the lean in the stat pipeline (ADR 0010).
 *
 * @param oreWeightShare the share of the hold's weight on a Hauler's rotor against any other chassis' with the same
 *                       cargo bay, so 0.6 lets it climb with two thirds more. The lean is weight and not slots: deep
 *                       ore is so heavy that every pod leaves layer 4 on weight, and half as many slots again moved
 *                       nothing in the balance model
 * @param hullTimes      a Hauler's hull against any other chassis' with the same hull part. A pod with only its main
 *                       parts comes home from layer 4 on its hull, long before its hold is heavy, so without a hull
 *                       to match the lean a new Hauler earned 3% less than the Badger before it. With every part its
 *                       dives are half as long again, and this keeps the harm they take the same share of its hull
 */
public record HaulerTuning(float oreWeightShare, float hullTimes) {
    public static final HaulerTuning DEFAULT = new HaulerTuning(0.6f, 1.55f);

    public HaulerTuning {
        if (!(oreWeightShare > 0f && oreWeightShare < 1f)) {
            throw new IllegalArgumentException(
                    "the Hauler leans toward cargo: its share of the ore's weight is under 1, got " + oreWeightShare);
        }
        if (!(hullTimes >= 1f)) {
            throw new IllegalArgumentException("a Hauler's hull is no thinner than another's, got " + hullTimes);
        }
    }
}
