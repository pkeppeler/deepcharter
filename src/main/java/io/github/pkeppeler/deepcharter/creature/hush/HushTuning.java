package io.github.pkeppeler.deepcharter.creature.hush;

/**
 * Tunables for the Hush (#920), read as {@code HushTuning.DEFAULT.thing()}.
 *
 * @param restAboveFloor blocks over the Quiet's lowest row that the resting skin hangs at
 * @param tipRadius      blocks round the middle of the lowered lobe that are its blunt tip
 */
public record HushTuning(double restAboveFloor, double tipRadius) {
    public static final HushTuning DEFAULT = new HushTuning(48, 2.5);
}
