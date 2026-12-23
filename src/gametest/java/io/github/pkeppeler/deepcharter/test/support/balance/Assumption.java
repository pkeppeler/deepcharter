package io.github.pkeppeler.deepcharter.test.support.balance;

import java.util.EnumMap;
import java.util.Map;

/**
 * Every number of the progression model that is a judgment and not the game's: how a person plays. All of them are here,
 * so the audit (docs/design/balance.md) can list them and say how far the curve moves when one is off by a third. A
 * number that the game holds is never here: the model reads it.
 */
public enum Assumption {
    /** From an ore in sight to the drill on it: notice it, fly over, line up. The flight between seams is measured. */
    AIM_SECONDS(8, "seconds to notice an ore on a wall, reach it and line up the drill"),
    /** The pilot leaves the cheap half: a full hold is short of lift, not of ore. */
    SEEN_PER_TAKEN(2, "ores in sight for each one taken (the pilot takes the dearest)"),
    /** What a bore loses to a vein missed by a block, Company rock to go round and dead ends. */
    BORE_YIELD(0.7, "share of the ore in a bore's path that reaches the hold"),
    /** From landing to leaving again: drive to the terminals, sell, mend, refuel, shop, back to the shaft. */
    TOWN_SECONDS(60, "seconds in town between two dives"),
    /** A dive ends with this much of the tank left over the climb home. */
    SPARE_TANK(0.2, "share of the tank kept over what the climb home burns"),
    /** Bumps, gas and lava, mended at the station after each dive. */
    HULL_LOST(20, "hull points lost on a dive and mended after it"),
    /** Blasting charges, bought as they are used, in a zone that has Company rock. */
    CHARGES(1, "blasting charges used on a dive where there is Company rock");

    private final double value;
    private final String meaning;

    Assumption(double value, String meaning) {
        this.value = value;
        this.meaning = meaning;
    }

    public double value() {
        return value;
    }

    public String meaning() {
        return meaning;
    }

    /** A pilot: a value for every assumption. */
    public record Pilot(Map<Assumption, Double> values) {
        /** The pilot of the snapshot: every assumption as it is. */
        public static final Pilot TYPICAL = new Pilot(Map.of());

        /** A third quicker with their hands and in town than {@link #TYPICAL}. */
        public static final Pilot QUICK = TYPICAL.with(AIM_SECONDS, 2 / 3.0).with(TOWN_SECONDS, 2 / 3.0);

        /** A third slower. */
        public static final Pilot SLOW = TYPICAL.with(AIM_SECONDS, 4 / 3.0).with(TOWN_SECONDS, 4 / 3.0);

        public Pilot {
            values = Map.copyOf(values);
        }

        /** This pilot with {@code assumption} at {@code factor} times its value. */
        public Pilot with(Assumption assumption, double factor) {
            Map<Assumption, Double> changed = new EnumMap<>(Assumption.class);
            changed.putAll(values);
            changed.put(assumption, assumption.value * factor);
            return new Pilot(changed);
        }

        double get(Assumption assumption) {
            return values.getOrDefault(assumption, assumption.value);
        }
    }
}
