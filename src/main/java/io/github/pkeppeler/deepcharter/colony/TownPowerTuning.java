package io.github.pkeppeler.deepcharter.colony;

/**
 * How the town lights up.
 *
 * @param blocksPerSecond how fast the light runs outward from the breaker: the far corner is some 80 blocks away
 * @param clunkTicks      ticks between the thuds of lamp banks coming on
 * @param breakerVolume   the breaker's slam, a sound meant to carry across the town: 1 is heard 16 blocks away
 */
public record TownPowerTuning(double blocksPerSecond, int clunkTicks, float breakerVolume) {
    public static final TownPowerTuning DEFAULT = new TownPowerTuning(18, 6, 5);

    public TownPowerTuning {
        if (!(blocksPerSecond > 0) || clunkTicks < 1 || !(breakerVolume > 0)) {
            throw new IllegalArgumentException("the town lights at " + blocksPerSecond
                    + " blocks a second, a thud every " + clunkTicks + " ticks, breaker volume " + breakerVolume);
        }
    }
}
