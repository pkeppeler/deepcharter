package io.github.pkeppeler.deepcharter.creature;

import io.github.pkeppeler.deepcharter.layer.Zones;
import java.util.List;

/**
 * Tunables for the Drifters and the alarm (#973), read as {@code DrifterTuning.DEFAULT.thing()}. The numbers and why are in
 * {@code docs/design/mechanics.md}, "Drifters and the alarm".
 *
 * @param maxHealth       health of a bladder: an arrow from a bow pops it, a fist takes four blows
 * @param driftSpeed      blocks a tick it drifts toward a noise
 * @param wanderSpeed     blocks a tick it drifts when nothing makes a noise
 * @param noise           what each noise draws them from
 * @param armTicks        ticks it swells before it can burst on touch: the tell, at least 3 seconds. A tick in which it
 *                        hears nothing does not count
 * @param noticeTicks     ticks a person or a pod must have been within reach of the swell before it bursts on them,
 *                        however long it has been full for someone else
 * @param sinkPerTick     ticks of its swell it loses each tick once it is no longer drawn
 * @param huskTicks       ticks the torn body plays its burst, harming and blocking nothing, before it is gone
 * @param calmTicks       ticks after the last noise it heard that it counts as drawn; then it drifts on, harmless
 * @param touchBlocks     how far past its skin a pod or a person must be to touch it
 * @param drilledBeside   a drifter this close to the hull (the gap between the two boxes) of a pod that is drilling bursts
 * @param hissTicks       ticks between hisses, at most; the hiss is the tell by ear
 * @param bodies          the size of each {@link DrifterVariant} and of the gas it leaves, in the variants' order
 * @param cloud           the spore gas, whatever the form
 * @param spawn           how they appear
 * @param alarm           what a kill does to the zone
 */
public record DrifterTuning(
        float maxHealth,
        double driftSpeed,
        double wanderSpeed,
        Noise noise,
        int armTicks,
        int noticeTicks,
        int sinkPerTick,
        int huskTicks,
        int calmTicks,
        double touchBlocks,
        double drilledBeside,
        int hissTicks,
        List<Body> bodies,
        Cloud cloud,
        Spawn spawn,
        Alarm alarm) {
    public static final DrifterTuning DEFAULT = new DrifterTuning(
            4f,
            0.08,
            0.02,
            Noise.DEFAULT,
            60,
            20,
            2,
            10,
            40,
            0.2,
            2.5,
            80,
            List.of(
                    // The bell and its lobes; the tendrils hang below it.
                    new Body(1.6, 1.4, 0.97, 4.5),
                    // The bag and its gills.
                    new Body(1.8, 1.8, 0.28, 5.5),
                    // The middle of the string, whose ends trail past it.
                    new Body(1.2, 1.2, 1.03, 3.5)),
            Cloud.DEFAULT,
            Spawn.DEFAULT,
            Alarm.DEFAULT);

    public DrifterTuning {
        bodies = List.copyOf(bodies);
        if (maxHealth <= 0
                || driftSpeed <= 0
                || wanderSpeed < 0
                || wanderSpeed >= driftSpeed
                || armTicks < 60
                || noticeTicks < 0
                || noticeTicks > armTicks
                || sinkPerTick < 1
                || huskTicks < 1
                || bodies.size() != DrifterVariant.values().length
                || calmTicks < 1
                || touchBlocks < 0
                || drilledBeside <= 0
                || hissTicks < 1) {
            throw new IllegalArgumentException("drifter tuning out of range: " + this);
        }
    }

    /**
     * How far each noise carries to a drifter, in blocks.
     *
     * @param drill       a pod drilling: the loudest thing in the hollows
     * @param sprint      a person on foot sprinting
     * @param footstep    a person on foot walking; one who sneaks, or stands still, makes none
     * @param footstepMin blocks a tick a person must cover to be heard walking
     * @param footstepMax blocks a tick a person can cover on foot: more is a teleport, which makes no noise
     * @param lookTicks   ticks between two looks at what makes a noise
     * @param outpost     an outpost's machine heard through a gap in its shell (ADR 0179): quieter than a drill, louder
     *                    than a sprint, since it runs whether or not anyone moves
     */
    public record Noise(
            double drill,
            double sprint,
            double footstep,
            double footstepMin,
            double footstepMax,
            int lookTicks,
            double outpost) {
        public static final Noise DEFAULT = new Noise(28, 20, 10, 0.1, 1.0, 5, 24);

        public Noise {
            if (!(drill > sprint
                    && sprint > footstep
                    && footstep > 0
                    && footstepMin > 0
                    && footstepMax > footstepMin
                    && lookTicks > 0
                    && outpost > 0)) {
                throw new IllegalArgumentException("noise tuning out of range: " + this);
            }
        }
    }

    /**
     * The size of one form, which follows its drawn body ({@code tools/drifter_forms}).
     *
     * @param width     blocks across, of the box that is touched, hit and stopped by rock
     * @param height    blocks from the box's bottom to its top
     * @param hang      blocks over the ground it carries the box where it can, for what trails below it
     * @param gasRadius blocks its gas reaches from the middle of the box
     */
    public record Body(double width, double height, double hang, double gasRadius) {
        public Body {
            if (width <= 0 || height <= 0 || hang < 0 || gasRadius <= 0) {
                throw new IllegalArgumentException("drifter body out of range: " + this);
            }
        }
    }

    /**
     * The gas a burst leaves. How far it reaches is the form's ({@link Body#gasRadius}).
     *
     * @param ticks         how long it hangs
     * @param hullPerSecond hull a pod loses a second while its box is in the gas, for each cloud
     * @param poisonTicks   a person on foot in the gas is poisoned for this long, renewed each look
     * @param blindTicks    and blinded for this long
     * @param lookTicks     ticks between two looks at who is in the gas
     */
    public record Cloud(int ticks, float hullPerSecond, int poisonTicks, int blindTicks, int lookTicks) {
        public static final Cloud DEFAULT = new Cloud(160, 3f, 80, 40, 10);

        public Cloud {
            if (ticks < 1 || hullPerSecond <= 0 || poisonTicks < 1 || blindTicks < 1 || lookTicks < 1) {
                throw new IllegalArgumentException("cloud tuning out of range: " + this);
            }
        }
    }

    /**
     * How a pod draws them. A source of noise is a pod drilling with a person aboard, once however many people sit in it, plus one for
     * every crew on foot that makes a noise: the count is of pods, not of people (CREATURES.md section 4).
     *
     * @param checkTicks     ticks between two looks at the sources of a level
     * @param perMinute      for a source, the drifters a minute placed in the top, middle and bottom zone of the layer
     * @param zoneCap        the most drifters alive in the top, middle and bottom zone of a layer, whatever the sources
     * @param perSource      the most alive in a zone for each source in it
     * @param minBlocks      the nearest a drifter is placed to a source
     * @param maxBlocks      and the farthest
     * @param tries          places tried for each placement
     * @param variantWeights the weight of each {@link DrifterVariant}, in its order, that a placement draws its form
     *                       by: equal thirds
     */
    public record Spawn(
            int checkTicks,
            List<Double> perMinute,
            List<Integer> zoneCap,
            int perSource,
            double minBlocks,
            double maxBlocks,
            int tries,
            List<Double> variantWeights) {
        public static final Spawn DEFAULT =
                new Spawn(100, List.of(0.25, 1.0 / 3.0, 0.5), List.of(2, 3, 4), 1, 18, 36, 24, List.of(1.0, 1.0, 1.0));

        public Spawn {
            perMinute = List.copyOf(perMinute);
            zoneCap = List.copyOf(zoneCap);
            variantWeights = List.copyOf(variantWeights);
            if (checkTicks < 1
                    || perMinute.size() != Zones.count(Drifters.LAYER)
                    || zoneCap.size() != Zones.count(Drifters.LAYER)
                    || perMinute.stream().anyMatch(rate -> !(rate > 0))
                    || zoneCap.stream().anyMatch(cap -> cap < 1)
                    || perSource < 1
                    || minBlocks <= 0
                    || maxBlocks <= minBlocks
                    || tries < 1
                    || variantWeights.size() != DrifterVariant.values().length
                    || variantWeights.stream().anyMatch(weight -> !(weight >= 0 && Double.isFinite(weight)))
                    || variantWeights.stream().noneMatch(weight -> weight > 0)) {
                throw new IllegalArgumentException("drifter spawn tuning out of range: " + this);
            }
        }

        /** The chance that one look at a source places a drifter in zone {@code zone} (0 is the top), before the alarm. */
        public double chancePerCheck(int zone) {
            return perMinute.get(zone) * checkTicks / (60.0 * 20.0);
        }
    }

    /**
     * What a killed drifter does to its zone.
     *
     * @param ticks      how long the alarm lasts from the last kill; a kill while it rings starts it again, never longer
     * @param chanceMult how much more often a source places a drifter
     * @param extraEach  drifters more that one source may have alive
     * @param senseMult  how much farther the drifters of the zone hear
     * @param droneTicks ticks between two beats of the drone
     */
    public record Alarm(int ticks, double chanceMult, int extraEach, double senseMult, int droneTicks) {
        public static final Alarm DEFAULT = new Alarm(3600, 3, 1, 1.5, 100);

        public Alarm {
            if (ticks < 1 || chanceMult < 1 || extraEach < 0 || senseMult < 1 || droneTicks < 1) {
                throw new IllegalArgumentException("alarm tuning out of range: " + this);
            }
        }
    }

    /** The size of {@code variant}. */
    public Body body(DrifterVariant variant) {
        return bodies.get(variant.ordinal());
    }

    /**
     * How far off, past where it would burst, a drifter begins to swell: what it drifts while it swells, so that it is
     * full as it arrives.
     */
    public double swellBlocks() {
        return driftSpeed * armTicks;
    }

    /** The hull a pod loses for each tick it sits in one cloud. */
    public float hullPerTick() {
        return cloud.hullPerSecond() / 20f;
    }
}
