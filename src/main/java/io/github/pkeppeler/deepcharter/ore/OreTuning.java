package io.github.pkeppeler.deepcharter.ore;

/**
 * Tunables for the ore feature, read as {@code OreTuning.DEFAULT.thing()}.
 *
 * @param massScale        pod units of mass for each unit of the original's ore mass: the original's pod outweighs
 *                         its ore by far, but here an engine lifts 100, so a full bay of deep ore must be too heavy
 * @param slowdownPerMass  fraction of walking speed lost for each unit of ore mass carried
 * @param maxSlowdown      the most walking speed that ore can take away; a loaded player still moves
 * @param feltSlowdown     the least slowdown a load costs: a load that would slow a player by less is carried free,
 *                         and the Ore/Fuel status shows only from here (#1952). (A) 5%: one coal took 1.2% and a
 *                         few 2 to 4%, which no one feels and players read as a bug; under 2.5 mass (four coal) walks
 *                         free, and every ore at its own mass (5 or more) still slows
 * @param gasDamagePerMetre hull points a gas blast costs for each metre of depth, at radiator factor 1. The original
 *                         charges (depth - 3000 ft) / 15, which here would be nothing in layer 1 and far more than
 *                         the 100-point hull below it; a flat 1/20 a foot, 0.164 a metre (#1604), gives about 20
 *                         points at the top of Deep Claim
 * @param blastRadius      a gas blast clears the blocks within this many of the pocket on each axis, so 1 is 3 x 3 x 3
 */
public record OreTuning(
        float massScale,
        double slowdownPerMass,
        double maxSlowdown,
        double feltSlowdown,
        float gasDamagePerMetre,
        int blastRadius) {
    public static final OreTuning DEFAULT = new OreTuning(5f, 0.02, 0.8, 0.05, 0.164f, 1);

    public OreTuning {
        if (!(feltSlowdown >= 0 && feltSlowdown <= maxSlowdown)) {
            throw new IllegalArgumentException(
                    "the felt slowdown lies between 0 and the cap " + maxSlowdown + ", got " + feltSlowdown);
        }
    }

    /**
     * The share of walking speed a carried mass takes: none under {@link #feltSlowdown}, then {@link #slowdownPerMass}
     * for each unit, up to {@link #maxSlowdown}. The one rule for the slowdown, its status and the status's tooltip.
     */
    public double slowdown(float mass) {
        double slowdown = Math.min(maxSlowdown, mass * slowdownPerMass);
        return slowdown < feltSlowdown ? 0 : slowdown;
    }
}
