package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;

/**
 * Tunables for the rescue tug (#1627, ADR 0128), read as {@code TugTuning.DEFAULT.thing()}. The tug burns fuel at the
 * Mole's rates, but its tank keeps back the climb home: it never burns below {@link #reserveLitres} for the depth it is
 * at, and it is held from going deeper than that reserve can bring it back from ({@link PodTug}). {@code RescueTugTest}
 * measures the climb, the reserve and the hold.
 *
 * @param towLoad          the load a towed wreck puts on the tug, whatever the wreck holds: in the unit of engine
 *                         power, under the climb limit of a stock rotor with room to spare, so no hold pins the tug
 * @param homeMarginBlocks blocks of climb above sea level the reserve also keeps, for the hangar's height over the sea
 *                         and the drive to the bay; so the reserve is never empty, and the tug is never stranded
 * @param reserveFactor    how much more fuel a block of the reserve keeps than a block of climb at full speed burns,
 *                         for the climb's first ticks, before the rotor reaches its speed
 * @param travelSeconds    seconds of driving the tank holds beyond the reserve of the deepest floor, to find the wreck
 */
public record TugTuning(float towLoad, int homeMarginBlocks, float reserveFactor, float travelSeconds) {
    public static final TugTuning DEFAULT = new TugTuning(30f, 48, 1.5f, 300f);

    private static final float TICKS_PER_SECOND = 20f;

    public TugTuning {
        if (!(towLoad >= 0f)) {
            throw new IllegalArgumentException("the tug's tow load must not be negative, got " + towLoad);
        }
        if (homeMarginBlocks < 1) {
            throw new IllegalArgumentException(
                    "the reserve keeps at least a block above sea level, got " + homeMarginBlocks);
        }
        if (!(reserveFactor >= 1f)) {
            throw new IllegalArgumentException("the reserve keeps at least the climb's own burn, got " + reserveFactor);
        }
        if (!(travelSeconds >= 0f)) {
            throw new IllegalArgumentException("the travel budget must not be negative, got " + travelSeconds);
        }
    }

    /**
     * Litres the reserve keeps for each block of climb: the moving burn over a block at the rotor's top climb speed,
     * times the factor.
     */
    public float litresPerBlock(PodStats stats) {
        return stats.movingLitresPerSecond() / TICKS_PER_SECOND / stats.maxClimbSpeed() * reserveFactor;
    }

    /**
     * Litres the tug keeps back at {@code depth} metres below sea level: the climb from there, and the margin above sea
     * level.
     */
    public float reserveLitres(PodStats stats, int depth) {
        return litresPerBlock(stats) * (Math.max(0, depth) + homeMarginBlocks);
    }

    /** The deepest floor of the campaign world, in metres below sea level: the bottom of its last layer. */
    public static int deepestCampaignDepth() {
        return LayerTuning.DEFAULT.seaLevel()
                - CampaignBands.layer(CampaignBands.lastLayer()).minY();
    }

    /**
     * The tug's tank: the reserve of the deepest floor of the campaign world, and {@link #travelSeconds} of driving on
     * top. So a tug that goes straight down to a wreck on the deepest floor and drives that long to it still has the
     * climb home with it in tow.
     */
    public float tankLitres(PodStats stats) {
        return reserveLitres(stats, deepestCampaignDepth()) + travelSeconds * stats.movingLitresPerSecond();
    }
}
