package io.github.pkeppeler.deepcharter.creature.listener;

import java.util.List;

/**
 * Tunables of the Listeners (#928), read as {@code ListenerTuning.DEFAULT.thing()}: what rings and how far, what one
 * does, and where they stand.
 */
public record ListenerTuning(Ringing ringing, Body body, Stands stands) {
    public static final ListenerTuning DEFAULT = new ListenerTuning(Ringing.DEFAULT, Body.DEFAULT, Stands.DEFAULT);

    /**
     * What rings, in blocks it is heard, and for how long. A ping carries as far as it is heard ({@code
     * SonarTuning.noiseBlocks}) and a decoy as far as it pulls.
     *
     * @param crystal       a drill in crystal
     * @param damped        a damped head in crystal
     * @param rock          a drill in anything else
     * @param blast         a charge, or a pocket of gas
     * @param hand          crystal broken by hand
     * @param quietTicks    ticks a drill still rings after it stops: the moment between two slabs is no silence
     * @param echoTicks     ticks a ping or a blast rings on
     * @param handTicks     ticks crystal broken by hand rings on
     * @param most          the farthest anything is heard, the alarm included: it caps the search for a way
     * @param graceGapTicks ticks without crystal under the drill that end the first run of it, which a pod that has
     *                      come into the layer cuts unheard
     */
    public record Ringing(
            double crystal,
            double damped,
            double rock,
            double blast,
            double hand,
            int quietTicks,
            int echoTicks,
            int handTicks,
            double most,
            int graceGapTicks) {
        static final Ringing DEFAULT = new Ringing(40, 12, 8, 48, 16, 20, 80, 40, 64, 200);

        public Ringing {
            if (!(rock > 0)
                    || damped < rock
                    || crystal <= damped
                    || blast <= 0
                    || hand <= 0
                    || most < Math.max(crystal, blast)
                    || quietTicks < 1
                    || echoTicks < 1
                    || handTicks < 1
                    || graceGapTicks < 1) {
                throw new IllegalArgumentException("ringing tuning out of range");
            }
        }
    }

    /**
     * What one is and does.
     *
     * @param health       what a blast has to take to break it; nothing else hurts it
     * @param wakeTicks    ticks it takes to wake, which nothing shortens: the tell
     * @param speed        blocks a tick it walks
     * @param giveUpTicks  ticks it stands frozen before it gives up
     * @param raiseTicks   ticks from touching what rings to the cut: silence in that time stops it
     * @param cutTicks     ticks from one raise to the next
     * @param hull         hull a cut takes
     * @param personDamage health a cut takes
     * @param reachBlocks  how near its body has to be to cut
     * @param ringBlocks   how near the ring's place a hull or a person has to be to be cut: it is blind, and cuts there
     * @param awake        awake near one ring at once, for each crewed pod there
     * @param awakeAlarm   more of them under the alarm
     * @param alarmHearing how much farther they hear under the alarm
     * @param wakeEvery    ticks between two that one ring wakes
     * @param homeTicks    ticks one walks home at most before it falls to dust
     * @param restTicks    ticks it stands deaf once it is home, so that whoever waited it out is rid of it
     * @param dustTicks    ticks a broken one stays while it falls
     */
    public record Body(
            double health,
            int wakeTicks,
            double speed,
            int giveUpTicks,
            int raiseTicks,
            int cutTicks,
            float hull,
            float personDamage,
            double reachBlocks,
            double ringBlocks,
            int awake,
            int awakeAlarm,
            double alarmHearing,
            int wakeEvery,
            int homeTicks,
            int restTicks,
            int dustTicks) {
        /**
         * (A) It walks 3 blocks a second, where a person walks 4.3. Two cut a tier 4 Badger's 1,400 hull away in 20 s.
         * With the second that a drill rings on, it gives up after 10 s of silence.
         */
        static final Body DEFAULT = new Body(10, 60, 0.15, 180, 20, 40, 70f, 5f, 0.8, 3, 2, 1, 1.5, 60, 1200, 1200, 20);

        public Body {
            if (health <= 0
                    || wakeTicks < 60
                    || speed <= 0
                    || giveUpTicks < 1
                    || raiseTicks < 1
                    || cutTicks <= raiseTicks
                    || hull <= 0
                    || personDamage <= 0
                    || reachBlocks <= 0
                    || ringBlocks <= 0
                    || awake < 1
                    || awakeAlarm < 0
                    || alarmHearing < 1
                    || wakeEvery < 1
                    || homeTicks < 1
                    || restTicks < 0
                    || dustTicks < 1) {
                throw new IllegalArgumentException("listener tuning out of range (a tell lasts 3 s or more)");
            }
        }
    }

    /**
     * Where they stand: one place at most in each cell of the band, drawn from the world's seed and the cell.
     *
     * @param cellBlocks    the side of a cell
     * @param chance        the chance that a cell holds one, by zone from the top
     * @param most          standing or awake within {@code mostBlocks} of a new one, itself included, by zone
     * @param mostBlocks    the reach of {@code most}
     * @param tries         columns of a cell that are looked down for a floor beside crystal
     * @param crystalBlocks how near the crystal it stands, across
     * @param builtBlocks   how near a block that somebody placed none stands
     * @param landingBlocks how near the place where a crew came through the crust none stands
     * @param nearBlocks    how near a person a cell is filled
     * @param unseenBlocks  how far off one may appear in plain sight: a client is not told of one farther away
     * @param forgetBlocks  how far from everybody one is taken away again
     * @param sweepTicks    ticks between two looks at the cells
     * @param cellsASweep   new cells that one look searches at most
     * @param emptyTicks    ticks a cell stays empty after one broke or fell to dust
     */
    public record Stands(
            int cellBlocks,
            List<Double> chance,
            List<Integer> most,
            double mostBlocks,
            int tries,
            int crystalBlocks,
            int builtBlocks,
            double landingBlocks,
            double nearBlocks,
            double unseenBlocks,
            double forgetBlocks,
            int sweepTicks,
            int cellsASweep,
            int emptyTicks) {
        static final Stands DEFAULT =
                new Stands(32, List.of(0.5, 0.3, 0.3), List.of(12, 4, 4), 64, 24, 3, 6, 48, 96, 80, 128, 40, 8, 12000);

        public Stands {
            chance = List.copyOf(chance);
            most = List.copyOf(most);
            if (cellBlocks < 8
                    || chance.isEmpty()
                    || chance.size() != most.size()
                    || chance.stream().anyMatch(share -> !(share >= 0 && share <= 1))
                    || most.stream().anyMatch(count -> count < 1)
                    || mostBlocks <= 0
                    || tries < 1
                    || crystalBlocks < 1
                    || builtBlocks < 0
                    || landingBlocks < 0
                    || nearBlocks <= 0
                    || unseenBlocks > nearBlocks
                    || forgetBlocks <= nearBlocks
                    || sweepTicks < 1
                    || cellsASweep < 1
                    || emptyTicks < 1) {
                throw new IllegalArgumentException("stands tuning out of range: " + chance + " " + most);
            }
        }
    }
}
