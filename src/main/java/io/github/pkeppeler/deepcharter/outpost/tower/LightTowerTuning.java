package io.github.pkeppeler.deepcharter.outpost.tower;

/**
 * Tunables for the light tower (#1614), read as {@code LightTowerTuning.DEFAULT.thing()}. The radius is the user's
 * (2026-11-28): 24 blocks. A tower burns pod fuel by its litres (data, {@code pod_fuel/*.json}), so a coal burns
 * {@code 2 * secondsPerLitre} seconds.
 *
 * <p>A tower carries the tuning it was made with, so a test can shorten the burn without touching the shipped numbers.
 *
 * @param radius blocks from the lamp that the tower lights, and that Moloch's things keep out of while it burns; a
 *     place at exactly this distance is inside
 * @param latticeSpacing blocks between two of the tower's glows along each axis: a cubic lattice round the lamp, one
 *     glow in the air nearest each lattice point; 7 keeps the darkest open cell at block light 6 or more (a cell is at
 *     most 3 + 3 + 3 steps from a glow of 15)
 * @param glowLevel the block light of each glow, read once when the glow block is registered
 * @param surveyPointsPerTick lattice points a burning tower looks at each tick, so the light spreads over a few seconds
 *     and no tick pays for the whole sphere
 * @param glowRemovalsPerTick glows a tower that has gone dark puts out each tick
 * @param tankLitres litres the tower holds: a full tank burns {@code tankLitres * secondsPerLitre} seconds
 * @param secondsPerLitre seconds one litre of fuel burns
 * @param lowWarningSeconds seconds of fuel left at which the people near it are warned once
 * @param tellBlocks blocks from the lamp within which a person is told it runs low or goes dark: past its light, so a
 *     pilot working just outside it learns the light went out
 */
public record LightTowerTuning(
        int radius,
        int latticeSpacing,
        int glowLevel,
        int surveyPointsPerTick,
        int glowRemovalsPerTick,
        float tankLitres,
        float secondsPerLitre,
        int lowWarningSeconds,
        int tellBlocks) {
    public static final LightTowerTuning DEFAULT = new LightTowerTuning(24, 7, 15, 2, 8, 6f, 300f, 60, 64);

    public LightTowerTuning {
        if (radius < 1
                || latticeSpacing < 2
                || glowLevel < 1
                || glowLevel > 15
                || surveyPointsPerTick < 1
                || glowRemovalsPerTick < 1
                || !(tankLitres > 0)
                || !(secondsPerLitre > 0)
                || lowWarningSeconds < 0
                || tellBlocks < radius) {
            throw new IllegalArgumentException("light tower tuning out of range: " + this);
        }
    }

    /** Litres one tick of burning takes. */
    public float litresPerTick() {
        return 1f / (secondsPerLitre * 20f);
    }

    /** Whole minutes, rounded up, that {@code litres} burn: what the readout shows. */
    public int minutesOf(float litres) {
        return (int) Math.ceil(litres * secondsPerLitre / 60f);
    }
}
