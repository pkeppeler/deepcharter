package io.github.pkeppeler.deepcharter.test.support.balance;

import java.util.EnumMap;
import java.util.Map;

/**
 * The numbers of the progression model that are judgments and not the game's: how a person plays. A number that the
 * game holds is never here: the model reads it. balance/snapshot.txt says how far each moves the climb.
 *
 * <p>These are the ones a pilot can differ in. The judgments that are the same for every pilot stand beside what they
 * decide, and this is the whole list:
 * <ul>
 * <li>what a pilot sees in a cave, in the survey: {@link CaveWalk#GIVE_UP}, {@link CaveWalk#REACH},
 * {@link CaveWalk#CAVE_PLACES}, {@link CaveWalk#ENOUGH};
 * <li>which parts they want and when: {@link Buy#PART_FROM_LAYER}, {@link Buy#FIRST} (also {@link Buy#CORE}) and each
 * {@link Buy#fromLayer}, and that the next chassis comes before a part of the same price ({@link ProgressionModel});
 * <li>which chassis works which layer: {@link CaveSurvey#podOf};
 * <li>what the fight for the Lymphium uses up: {@link Buy#FIGHT_STICKS};
 * <li>how they weigh ores against each other: {@link Luck#LOOK}.
 * </ul>
 */
public enum Assumption {
    /**
     * From an ore in sight to the drill on it: notice it, fly over, line up. The flight between seams is measured. It
     * was chosen so that the first sale falls near the one timed playtest's, so that mark is no test of the model.
     */
    AIM_SECONDS(8, "seconds to notice an ore on a wall, reach it and line up the drill"),
    /** The pilot leaves the cheap half: a full hold is short of lift, not of ore. */
    SEEN_PER_TAKEN(2, "ores in sight for each one taken (the pilot takes the dearest)"),
    /** What a bore loses to a vein missed by a block, Company rock to go round and dead ends. */
    BORE_YIELD(0.7, "share of the ore in a bore's path that reaches the hold"),
    /** From landing to leaving again: drive to the terminals, sell, mend, refuel, shop, back to the shaft. */
    TOWN_SECONDS(60, "seconds in town between two dives"),
    /** A dive ends with this much of the tank left over the climb home. */
    SPARE_TANK(0.2, "share of the tank kept over what the climb home burns"),
    /** The rotor of a pilot who takes no ore that nearly grounds them. The hard limit is half the engine's power. */
    LEAST_CLIMB(0.5, "share of the pod's best climb that it keeps under a full load"),
    /** Finding the tow job's wreck in the middle of layer 1, hitching it and flying it home. */
    TOW_SECONDS(300, "seconds the first tow takes, for the tow job's pay"),
    /** Small bumps on the way: gas, lava and falls are {@link Hazards}'. */
    HULL_LOST(5, "hull points lost to small bumps on a dive"),
    /**
     * As the bore bot that reacts after half a second and climbs out measured it: 55 ticks in lava a bore over 1.06
     * contacts (docs/design/mechanics.md, "The heat shield vs. the ladder").
     */
    LAVA_SECONDS(2.6, "seconds in lava each time a bore opens some"),
    /**
     * As the bore bot with liner 2 and a full rack laid them: 14 bricks of two blocks each in a bore that opens lava
     * about six times (docs/design/mechanics.md, "Lava and the taller Mole's lining"). Both of these were measured with
     * liner 2 only; that it also lines in a fall, and liner 1 does not, is in neither.
     */
    LINER_BLOCKS(5, "blocks a liner bricks up for each opening of lava"),
    /** 0.24 contacts in such a bore, with a ring every 3 slabs. */
    LINER_MISSES(0.0135, "share of the openings that get past a liner, for each slab between two of its rings"),
    /**
     * With a brick press (#2508): what is still pressed in town is pressed there for nothing, so a pilot stops for a
     * batch only when the next opening of lava would find the rack short.
     */
    PRESS_AT(1, "openings of lava that the bricks left still pay for when a pilot stops to press more"),
    /** Of the pockets a sounder marked, the bot with one stepped round three for each one it set off. */
    GAS_HEARD(0.75, "share of the gas pockets that a sounder marks which the pilot steps round"),
    /** A pilot holds the rotor on when a bore breaks into a cave, but for the odd time. */
    LANDINGS_MISSED(0.05, "share of the drops into a cave that a pilot does not brake"),
    /**
     * The beat of layer 7 (#2813, ADR 0339) is seen and heard two seconds ahead, and a pilot is looking for ore: no
     * playtest has counted it.
     */
    BEATS_MISSED(0.1, "share of the beats in bone that a pilot drills on into"),
    /** As {@code BeatTest} flew it with a pilot who lets go eight ticks ahead: 9.0 s over 8 beats, 19.1 s over 18. */
    BEAT_REST(1.1, "seconds that the drill rests for each beat that a pilot waits out"),
    /** A pilot whose brace leaves this little of a jar stops waiting for beats. */
    BEAT_SHRUGGED(0.01, "most of a whole hull that a jar takes when a pilot drills on through every beat"),
    /** One more blast would end the pod about here, so the pilot takes home what they have. */
    TURN_BACK(0.4, "share of the hull left at which a pilot goes home"),
    /** Blasting charges, bought as they are used, in a zone that has Company rock. */
    CHARGES(1, "blasting charges used on a dive where there is Company rock"),
    /** The three that say when a pod is {@link Ready} for a layer. Half a load still beats staying. */
    READY_HAUL(0.5, "share of the layer's best undisturbed haul that a pod ready for it brings home"),
    /** Over {@link #SPARE_TANK}, so that a wrong turn does not strand a pilot who is new to the layer. */
    READY_TANK(0.3, "share of the tank that a pod ready for a layer lands with"),
    /** One dive in twenty: about once in the time a layer takes. */
    READY_WRECK(0.05, "chance of a wreck on a dive that a pod ready for the layer may run"),
    /**
     * From layer 2 on a pilot has been through a breach and knows what a deeper layer asks of a pod. In layer 1 they
     * have not, and buy what is cheap. The report says what one who knows it from the first dive would give.
     */
    MENDS_FROM_LAYER(2, "first layer in which a pilot buys what their pod is short of for the next one"),
    /** A figure that takes two parts to mend: a first step of this size is worth saving for, and a smaller is not. */
    MENDS_BY(0.05, "least step towards what a layer asks that a pilot saves for, as a share of what it asks"),
    /**
     * The terminal says of the bay "HAULS MORE IF THE ENGINE LIFTS IT", and that line is all that stops a pilot. One
     * who buys the fifth bay first, in layer 4, gets 0.1% more haul for $45,000 and 22% less survival. With this they
     * buy it in layer 5; nothing here shows that it pays in layer 4 with the engine in. No lower bay is regretted.
     */
    BAY_WAITS_FROM(5, "lowest tier of the cargo bay that a pilot buys only once the engine is of that tier too"),
    /**
     * Friends who share an account finish the pod that holds them all up. A pod that is ready for the next layer gets
     * no
     * more while a crewmate is short of something for it, and a crewmate who is short does not wait for the first pilot
     * to land when the account holds enough for both. With 0 the ready ones buy on, and nobody buys what the first
     * pilot has not.
     */
    READY_SHARES(1, "whether a crew spends on the pod that is not ready before the ones that are, 1 for yes");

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

        /** This pilot, who knows from the first dive what the next layer asks. */
        public Pilot mendingFromLayerOne() {
            return with(MENDS_FROM_LAYER, 1 / MENDS_FROM_LAYER.value);
        }

        /** This pilot, in a crew where whoever lands buys for their own pod. */
        public Pilot sharingNothing() {
            return with(READY_SHARES, 0);
        }

        /** True when they know in {@code layer} what the next one asks of a pod. */
        boolean mendsIn(int layer) {
            return layer >= Math.round(get(MENDS_FROM_LAYER));
        }

        double get(Assumption assumption) {
            return values.getOrDefault(assumption, assumption.value);
        }
    }
}
