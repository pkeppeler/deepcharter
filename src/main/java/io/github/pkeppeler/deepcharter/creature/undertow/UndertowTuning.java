package io.github.pkeppeler.deepcharter.creature.undertow;

/**
 * Tunables for the Undertow (#922), read as {@code UndertowTuning.DEFAULT.thing()}. Speeds are blocks a tick, times are
 * ticks.
 *
 * @param lairBlocks  how far from where it was woken, across the floor, a pod or a person is part of the fight
 * @param sleepTicks  ticks with nobody of a crew there after which it sleeps again
 * @param stirTicks   ticks from waking to the first circle: the warning, in which it does nothing
 * @param circleTicks ticks it circles between two draws
 * @param vainTicks   ticks with no pod for its water to carry, circling and drawing, after which it gives up the pod it
 *     swims round for one that it can reach
 * @param sinkTicks   ticks it sinks for once it is driven down
 * @param body        how big it is and how it swims
 * @param draw        how it breathes the water in
 * @param coil        what it does to a pod it has drawn in
 * @param thrash      what a charge makes it do
 * @param will        how much it takes to drive it down
 */
public record UndertowTuning(
        double lairBlocks,
        int sleepTicks,
        int stirTicks,
        int circleTicks,
        int vainTicks,
        int sinkTicks,
        Body body,
        Draw draw,
        Coil coil,
        Thrash thrash,
        Will will) {
    public static final UndertowTuning DEFAULT = new UndertowTuning(
            72,
            1200,
            200,
            160,
            260,
            80,
            new Body(25, 2.5, 4, 20, 0.25, 0.3, 0.3),
            new Draw(60, 200, 26, 12, 0.09, 5),
            new Coil(3, 30, 60, 20, 0.025f, 0.2f, 120),
            new Thrash(60, 30, 0.45, 4, 12, 0.08f),
            new Will(6, 3, 8, 5));

    /**
     * How big it is and how it swims.
     *
     * @param points  the points of its middle line, head first
     * @param spacing blocks between two points
     * @param girth   blocks from its middle line to its side where it is thickest
     * @param circle  blocks from the crew at which it circles, and so lies when it draws
     * @param speed   how fast it swims
     * @param closing how fast it comes nearer to, or gets farther from, the crew
     * @param follow  how fast the middle of its circle goes after the crew
     */
    public record Body(
            int points, double spacing, double girth, double circle, double speed, double closing, double follow) {
        /** Half the body's width at point {@code index}: a blunt head, then thinner to the end of the tail. */
        public double girthAt(int index) {
            double along = index / (double) (points - 1);
            double head = Math.min(1, 0.4 + along * 6);
            return girth * head * (1 - 0.85 * along * along);
        }
    }

    /**
     * How it draws the water in.
     *
     * @param siltTicks ticks the silt drifts toward its mouth before the water carries anything
     * @param ticks  ticks the water then carries for, when nothing ends it
     * @param reach  blocks from its mouth within which the water moves
     * @param least  blocks from its mouth to the nearest pod as it lies down, at least: none is coiled with no pull
     * @param pull   how fast the water carries a pod toward it: under a pod's cruise in water, well under its sprint
     * @param grasp  blocks between its mouth and a hull at which it closes round the pod
     */
    public record Draw(int siltTicks, int ticks, double reach, double least, double pull, double grasp) {}

    /**
     * What it does to a pod in its coils.
     *
     * @param coils      coils it lays round a pod
     * @param cutTicks   ticks of the drill key that cut one
     * @param graceTicks ticks it holds before the first crush
     * @param crushTicks ticks between two crushes
     * @param hullShare  share of its whole hull that a crush takes from a pod
     * @param cutLitres  litres of fuel the drill burns to cut one, never under the tank's reserve
     * @param numbTicks  ticks it still holds a pod that has gone dry or that nobody minds, before it lets go
     */
    public record Coil(
            int coils, int cutTicks, int graceTicks, int crushTicks, float hullShare, float cutLitres, int numbTicks) {}

    /**
     * How it throws the water when it is hurt.
     *
     * @param warnTicks ticks between a charge that hurts it and the water it throws
     * @param throwTicks ticks the water throws for
     * @param speed     how fast the water carries a pod off
     * @param freeRun   blocks a pod may be thrown and strike rock at no cost
     * @param fullRun   blocks thrown from which rock costs the whole {@code hullShare}
     * @param hullShare the most of its whole hull that rock takes from a pod thrown at it
     */
    public record Thrash(int warnTicks, int throwTicks, double speed, double freeRun, double fullRun, float hullShare) {
        /** The share of its whole hull that a pod thrown {@code run} blocks into rock loses. */
        public float cost(double run) {
            return hullShare * (float) Math.clamp((run - freeRun) / (fullRun - freeRun), 0, 1);
        }
    }

    /**
     * What drives it down: each charge that bursts on it, and each pod that cuts itself out of its coils, is one blow.
     *
     * @param blows      the blows it takes with one pod there
     * @param perPod     the blows more for each pod past the first
     * @param mostPods   pods past this count for nothing
     * @param blastReach blocks from its middle line within which a blast is a blow
     */
    public record Will(int blows, int perPod, int mostPods, double blastReach) {
        /** The blows that drive it down with {@code pods} pods there. */
        public int whole(int pods) {
            return blows + perPod * (Math.clamp(pods, 1, mostPods) - 1);
        }
    }

    public UndertowTuning {
        if (body.points() < 2 || !(body.spacing() > 0) || !(body.circle() < draw.reach())) {
            throw new IllegalArgumentException(
                    "it lies where its own draw reaches the crew: circle " + body.circle() + ", reach " + draw.reach());
        }
        if (coil.coils() < 1 || coil.cutTicks() < 1 || coil.crushTicks() < 1) {
            throw new IllegalArgumentException("a coil can be cut, and crushes at some pace");
        }
        if (!(thrash.freeRun() < thrash.fullRun())) {
            throw new IllegalArgumentException("a longer throw costs more");
        }
    }
}
