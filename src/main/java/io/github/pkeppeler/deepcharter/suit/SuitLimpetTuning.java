package io.github.pkeppeler.deepcharter.suit;

/**
 * Tunables of a limpet on a person's suit (#921), read as {@code SuitLimpetTuning.DEFAULT.thing()}.
 *
 * @param crackSeconds seconds it sits there before the suit's seal cracks
 * @param drain        how many times as fast a suit with a cracked seal drains
 * @param pulls        pulls of a person's own hand that get it off; a crewmate's takes one
 * @param drySeconds   seconds out of the water after which it lets go
 */
public record SuitLimpetTuning(int crackSeconds, float drain, int pulls, int drySeconds) {
    /** (A) Four seconds to look down and pull; left on, the suit's time halves. */
    public static final SuitLimpetTuning DEFAULT = new SuitLimpetTuning(4, 2f, 3, 3);

    public SuitLimpetTuning {
        if (crackSeconds < 1 || !(drain > 1f) || pulls < 1 || drySeconds < 1) {
            throw new IllegalArgumentException("suit limpet tuning out of range");
        }
    }
}
