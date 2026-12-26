package io.github.pkeppeler.deepcharter.creature.hush;

/**
 * Tunables for the Hush (#920), read as {@code HushTuning.DEFAULT.thing()}. Speeds are blocks a tick.
 *
 * @param restAboveFloor blocks over the Quiet's lowest row that the resting skin hangs at
 * @param tipRadius      blocks round the middle of the lowered lobe that are its blunt tip
 * @param hearingBlocks  how far from the Badger, across the floor, a noise is part of its fight
 * @param patienceTicks  ticks of silence after which it stops looking for a noise, and lets go of what it holds
 * @param lookTicks      ticks between two looks at what makes a noise
 * @param aimBlocks      how near over a noise the tip has to be before it comes all the way down
 * @param smotherTicks   ticks it lies on a decoy before the decoy is silent
 * @param speed          how it moves
 * @param noise          how loud each thing is to it
 * @param hold           what it does to what it has reached
 * @param nerve          what a charge does to it
 * @param growth         how the Badger is grown in
 */
public record HushTuning(
        double restAboveFloor,
        double tipRadius,
        double hearingBlocks,
        int patienceTicks,
        int lookTicks,
        double aimBlocks,
        int smotherTicks,
        Speed speed,
        Noise noise,
        Hold hold,
        Nerve nerve,
        Growth growth) {
    public static final HushTuning DEFAULT = new HushTuning(
            48,
            2.5,
            72,
            50,
            5,
            6,
            160,
            new Speed(0.28, 0.17, 0.1, 0.9, 0.35),
            new Noise(6, 18, 24, 30, 26, 40, 44, 50, 60, 90, 60, 100, 160, 0.4),
            new Hold(30, 20, 1.5f, 0.03f, 120f, 40, 60),
            new Nerve(5, 0.5, 0.25, 8, 400, 600),
            new Growth(8, 5, 15));

    /**
     * Each speed is what the loudest thing gets ({@link Noise#decoy}); a quieter one gets its share of it.
     *
     * @param across how fast the tip crosses the roof toward a noise
     * @param down   how fast it comes down over one
     * @param up     how fast it rises when it hears nothing
     * @param recoil how fast it rises when a charge has driven it off
     * @param least  the share that the faintest noise it hears gets
     */
    public record Speed(double across, double down, double up, double recoil, double least) {
        /** The share of its speed that a noise gets which is {@code loudness} of a decoy's, 0 to 1. */
        double share(double loudness) {
            return Math.min(1, least + (1 - least) * loudness);
        }
    }

    /**
     * How loud each thing is. What is {@code falloff} louder for each block nearer to the tip is what it goes to.
     *
     * @param walk       a step on foot; one who sneaks or stands makes none
     * @param sprint     a run
     * @param dig        a block broken by hand
     * @param cut        a cut at the Badger's growth
     * @param pod        a pod under its pilot's hand
     * @param bang       a bolt or a launcher fired, a pod that crashes ({@code DrawSources.BANG})
     * @param tow        a pod that tows
     * @param drill      a pod's drill
     * @param decoy      a decoy or a winch ({@code DrawSources}), which it goes to before all of these
     * @param ping       a sonar ping: over all but a decoy and a charge
     * @param pingTicks  ticks it goes on looking for a ping
     * @param blast      a charge, which it goes to before a decoy
     * @param blastTicks ticks it goes on looking for a blast
     * @param falloff    loudness lost for each block from the tip, across the floor
     */
    public record Noise(
            double walk,
            double sprint,
            double dig,
            double cut,
            double pod,
            double bang,
            double tow,
            double drill,
            double decoy,
            double ping,
            int pingTicks,
            double blast,
            int blastTicks,
            double falloff) {}

    /**
     * What it does to what it has reached.
     *
     * @param graceTicks   ticks it holds before the first crush
     * @param crushTicks   ticks between two crushes
     * @param personDamage health a crush takes from a person
     * @param hullShare    share of its whole hull that a crush takes from a pod
     * @param loadMass     how heavy its hold weighs on a person, as ore does
     * @param regripTicks  ticks after its grip slipped in which a new one goes on from the old, with no new grace
     * @param reprieveTicks ticks it hears nothing after silence has freed someone, for them to get away
     */
    public record Hold(
            int graceTicks,
            int crushTicks,
            float personDamage,
            float hullShare,
            float loadMass,
            int regripTicks,
            int reprieveTicks) {}

    /**
     * What a charge into the lowered body does. One charge takes 1 of its nerve; it has 1 for one pod with one person
     * on foot, and more for each beyond.
     *
     * @param reachBlocks  how near the lowered body a blast has to be
     * @param perPod       nerve for each pod past the first
     * @param perPerson    nerve for each person on foot past the first
     * @param mostPeople   people and pods past this count for nothing
     * @param recoilTicks  ticks it stays up and deaf once its nerve is gone
     * @param steadyTicks  ticks after a charge at which it has its nerve back
     */
    public record Nerve(
            double reachBlocks, double perPod, double perPerson, int mostPeople, int recoilTicks, int steadyTicks) {
        /** The charges that drive it off, for {@code pods} pods and {@code people} people on foot. */
        public double whole(int pods, int people) {
            int counted = Math.min(people, mostPeople);
            return 1 + perPod * Math.max(0, Math.min(pods, mostPeople) - 1) + perPerson * Math.max(0, counted - 1);
        }
    }

    /**
     * How the Badger is grown in.
     *
     * @param strands      strands of growth that hold the Badger
     * @param cutsEach     cuts a strand takes
     * @param cutTicks     ticks between two cuts of one person
     */
    public record Growth(int strands, int cutsEach, int cutTicks) {
        public int cuts() {
            return strands * cutsEach;
        }

        /** The strands that still hold with {@code cutsLeft} cuts to go. */
        public int standing(int cutsLeft) {
            return Math.ceilDiv(Math.max(0, cutsLeft), cutsEach);
        }
    }

    public HushTuning {
        if (tipRadius <= 0 || patienceTicks < lookTicks || lookTicks < 1 || growth.cutsEach() < 1) {
            throw new IllegalArgumentException("hush tuning out of range: " + tipRadius);
        }
    }
}
