package io.github.pkeppeler.deepcharter.creature.greatlistener;

/** Tunables of the Great Listener (#929), read as {@code GreatListenerTuning.DEFAULT.thing()}. */
public record GreatListenerTuning(Lair lair, Legs legs, Strike strike, Will will, Call call) {
    public static final GreatListenerTuning DEFAULT =
            new GreatListenerTuning(Lair.DEFAULT, Legs.DEFAULT, Strike.DEFAULT, Will.DEFAULT, Call.DEFAULT);

    public GreatListenerTuning {
        if (lair.landBlocks() >= call.answers()) {
            throw new IllegalArgumentException("a crew that comes in is to be answered from its lair");
        }
    }

    /**
     * Blocks across from a crew that comes in, within which its lair is laid where one can be. It is worked out from how
     * far a ping is answered, so that the two never part.
     */
    public int nearBlocks() {
        return call.answers() - lair.landBlocks();
    }

    /**
     * Its lair: a clearing of the Singing Halls, with a floor that it has grown over the wells under it.
     *
     * @param radius       blocks from the middle to the edge of the floor
     * @param height       rows of open air over the floor that it hangs in
     * @param lowColumns   columns under it that may have less than that
     * @param feetLeast    blocks from the middle, along each of the two axes, at which a foot stands at the least
     * @param feetMost     and at the most
     * @param mound        rows over the floor at which a foot may stand, on a mound that was there
     * @param cells        cells of six chunks each way round a crew that are looked at
     * @param lookTicks    ticks between two looks for a lair, each at one clearing
     * @param belowRows    rows right under the floor in which nobody may ever have been: a body that falls passes at
     *                     most 3 of them between two notes of its owner's map, at 3.92 blocks a tick
     * @param awayBlocks   how far off everybody has kept from a clearing that somebody has only seen
     * @param patientLooks looks with nothing left to choose before less is asked
     * @param unseenBlocks how far off somebody may see the floor come: past it the Halls' fog hides it
     * @param landBlocks   how much farther off than where they came in a crew may be when it first pings
     */
    public record Lair(
            int radius,
            int height,
            int lowColumns,
            int feetLeast,
            int feetMost,
            int mound,
            int cells,
            int lookTicks,
            int belowRows,
            double awayBlocks,
            int patientLooks,
            double unseenBlocks,
            int landBlocks) {
        static final Lair DEFAULT = new Lair(20, 32, 20, 6, 11, 6, 3, 20, 8, 48, 30, 112, 48);

        public Lair {
            if (height < 1
                    || lowColumns < 0
                    || feetLeast < 2
                    || feetMost < feetLeast
                    || Math.hypot(feetMost, feetMost) >= radius
                    || mound < 0
                    || cells < 1
                    || lookTicks < 1
                    || belowRows < 4
                    || !(awayBlocks > 0)
                    || patientLooks < 1
                    || !(unseenBlocks > 0)
                    || landBlocks < 0) {
                throw new IllegalArgumentException("the feet stand on the lair's floor, out of its middle");
            }
        }
    }

    /**
     * How noise brings its legs down, and what they do. Times are ticks.
     *
     * @param arenaBlocks how far from its middle a noise, a pod or a person is part of the fight: it never follows
     * @param emptyTicks  with nobody there after which it warns whoever comes back before it does anything
     * @param wakeBlocks  how far off a drill in crystal or a charge wakes it, once for each charter
     * @param warnTicks   from waking to the first leg: the warning, in which it does nothing
     * @param downTicks   from the first noise until all four stand
     * @param quietTicks  of quiet after which they lift again
     * @param foldTicks   for which a leg whose node was blown stays folded
     * @param riseTicks   the last of those, in which it comes up again and can be walked away from
     * @param nodeUp      from a foot to the middle of its node
     * @param nodeSize    blocks across a node
     * @param fuseTicks   that a charge burns on a node
     * @param shutTicks   for which a node stays shut
     * @param shutBlocks  how near a working pod or something thrown shuts one
     * @param engineSpeed blocks a tick from which a pod on the ground is under way, and rings
     */
    public record Legs(
            double arenaBlocks,
            double wakeBlocks,
            int emptyTicks,
            int warnTicks,
            int downTicks,
            int quietTicks,
            int foldTicks,
            int riseTicks,
            double nodeUp,
            double nodeSize,
            int fuseTicks,
            int shutTicks,
            double shutBlocks,
            double engineSpeed) {
        static final Legs DEFAULT = new Legs(24, 48, 200, 200, 60, 200, 1500, 60, 2.5, 2, 60, 80, 12, 0.03);
    }

    /**
     * A leg that strikes the place that rang.
     *
     * @param liftTicks  for which it hangs over the place first
     * @param restTicks  until the next
     * @param radius     blocks round the place that it reaches
     * @param hullShare  of a pod's whole hull that it takes
     * @param damage     that a person takes, two to a heart
     * @param shove      blocks a tick that it throws a person or a pod aside
     * @param shoveTicks for which it carries a pod
     * @param rimBlocks  from the edge of the floor inside which it throws nobody outward: beyond it are the wells
     * @param most       legs that strike at once
     * @param decoy      strikes that a decoy lasts
     */
    public record Strike(
            int liftTicks,
            int restTicks,
            double radius,
            float hullShare,
            float damage,
            double shove,
            int shoveTicks,
            double rimBlocks,
            int most,
            int decoy) {
        static final Strike DEFAULT = new Strike(60, 80, 4, 0.1f, 8, 0.5, 8, 7, 3, 4);
    }

    /**
     * How a crew that has heard nothing of it finds it.
     *
     * @param answers    a ping this near its lair, in blocks across, is answered
     * @param near       blocks round it within which it is heard with no sonar, fainter farther off
     * @param soundTicks how long the sound plays, which must match its file (test_soundgen.py)
     * @param restTicks  of quiet between two of them near it
     */
    public record Call(int answers, double near, int soundTicks, int restTicks) {
        static final Call DEFAULT = new Call(192, 64, 100, 300);
    }

    /**
     * What it takes to drive it off.
     *
     * @param blows      for one pod and one person on foot
     * @param morePod    for each pod past the first
     * @param morePerson for each person on foot past the first
     * @param mostPeople who count at the most
     * @param mostBlows  however many there are
     * @param rounds     of strikes in a whole fight: each blow but the last shuts every node for its share of them, so
     *                   that a fight is as long for a large crew as for one
     * @param countTicks for which a pod or a person counts after they were last there
     * @param sleepTicks with nobody there after which it sleeps
     * @param stunTicks  that a sonar burst holds it
     * @param leaveTicks that it takes to draw up into the roof for good
     */
    public record Will(
            int blows,
            int morePod,
            int morePerson,
            int mostPeople,
            int mostBlows,
            int rounds,
            int countTicks,
            int sleepTicks,
            int stunTicks,
            int leaveTicks) {
        static final Will DEFAULT = new Will(4, 2, 1, 8, 12, 12, 1200, 1200, 100, 100);

        /** The rounds of strikes for which every node stays shut after one of {@code whole} blows. */
        public int shutFor(int whole) {
            return Math.ceilDiv(rounds, whole - 1);
        }

        /** The blows that {@code pods} pods and {@code people} on foot need. */
        public int whole(int pods, int people) {
            int more = morePod * Math.max(0, Math.min(mostPeople, pods) - 1)
                    + morePerson * Math.max(0, Math.min(mostPeople, people) - 1);
            return Math.min(mostBlows, blows + more);
        }
    }
}
