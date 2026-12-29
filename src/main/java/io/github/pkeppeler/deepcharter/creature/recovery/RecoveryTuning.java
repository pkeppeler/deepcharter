package io.github.pkeppeler.deepcharter.creature.recovery;

/**
 * Tunables of the Recovery units, read as {@code RecoveryTuning.DEFAULT.thing()} (#930).
 *
 * @param way   how one comes and goes
 * @param clamp what it does on a hull, and what ends it
 * @param foot  what it does to a person on foot
 * @param feeDollars what the Company bills for a visit that got away with something
 */
public record RecoveryTuning(Way way, Clamp clamp, Foot foot, long feeDollars) {
    public RecoveryTuning {
        if (feeDollars < 1) {
            throw new IllegalArgumentException("a Recovery unit's fee is out of range: " + feeDollars);
        }
    }

    /**
     * How one comes and goes.
     *
     * @param noticeTicks  the least ticks from the chime until it can clamp
     * @param speed        blocks a tick it goes
     * @param minSteps     the fewest cells of way it comes by: a pod with less way than that is shut in
     * @param maxSteps     the most cells it comes by
     * @param mostCells    the most cells one search looks at all round, and then again outward where there are more
     * @param clearBlocks  the least blocks from anybody to where it starts
     * @param hiddenBlocks blocks beyond which it may start in somebody's plain sight, in the dark
     * @param mostTicks    ticks after the chime at which it gives up, however near it is
     * @param patience     ticks it goes without gaining on a pod before it gives up
     * @param leaveTicks   ticks it can still be broken as it leaves
     * @param crewBelow    rows under a pod in which another crew's pod keeps it away: a held pod would shut them in
     */
    public record Way(
            int noticeTicks,
            double speed,
            int minSteps,
            int maxSteps,
            int mostCells,
            double clearBlocks,
            double hiddenBlocks,
            int mostTicks,
            int patience,
            int leaveTicks,
            int crewBelow) {
        public Way {
            if (noticeTicks < 60
                    || speed <= 0
                    || minSteps < 1
                    || maxSteps < minSteps
                    || mostCells < maxSteps
                    || clearBlocks <= 0
                    || hiddenBlocks < clearBlocks
                    || patience < 1
                    || mostTicks < noticeTicks + patience
                    || leaveTicks < 1
                    || crewBelow < 1) {
                throw new IllegalArgumentException("a Recovery unit's way is out of range: " + this);
            }
        }
    }

    /**
     * What it does on a hull, and what ends it.
     *
     * @param firstOreTicks ticks with a crew aboard until the first ore is in its hose
     * @param oreTicks      ticks from one ore to the next
     * @param mostOres      the most it takes in a visit
     * @param holdTicks     ticks after which it lets go, whatever it has and whoever is aboard
     * @param cutTicks      ticks of the drill key that break it, added up
     * @param blows         blows of a person on foot that free the pod, or break one that is not on a hull
     * @param wonBackBlocks blocks from the pod it robbed within which what it carried goes straight back into the hold
     */
    public record Clamp(
            int firstOreTicks,
            int oreTicks,
            int mostOres,
            int holdTicks,
            int cutTicks,
            int blows,
            double wonBackBlocks) {
        public Clamp {
            if (firstOreTicks < 1
                    || oreTicks < 1
                    || mostOres < 1
                    || holdTicks < firstOreTicks + (mostOres - 1) * oreTicks
                    || cutTicks < 1
                    || cutTicks >= firstOreTicks
                    || blows < 1
                    || wonBackBlocks <= 0) {
                throw new IllegalArgumentException("a Recovery unit's clamp is out of range: " + this);
            }
        }

        Siphon siphon() {
            return new Siphon(firstOreTicks, oreTicks, mostOres, holdTicks);
        }
    }

    /**
     * What it does to a person on foot. The blows that free them are the clamp's.
     *
     * @param siphon    what it takes: less than of a pod, and sooner over
     * @param leastLeft the share of the suit, and of the breath, below which it leaves a person alone
     */
    public record Foot(Siphon siphon, float leastLeft) {
        public Foot {
            if (!(leastLeft > 0 && leastLeft < 1)) {
                throw new IllegalArgumentException("a Recovery unit's shackle is out of range: " + leastLeft);
            }
        }
    }

    /**
     * How its hose fills.
     *
     * @param firstOreTicks ticks until the first ore is in it
     * @param oreTicks      ticks from one ore to the next
     * @param mostOres      the most it takes in a visit
     * @param holdTicks     ticks after which it lets go, whatever it has
     */
    public record Siphon(int firstOreTicks, int oreTicks, int mostOres, int holdTicks) {
        public Siphon {
            if (firstOreTicks < 1
                    || oreTicks < 1
                    || mostOres < 1
                    || holdTicks < firstOreTicks + (mostOres - 1) * oreTicks) {
                throw new IllegalArgumentException("a Recovery unit's siphon is out of range");
            }
        }

        /** How many ores are in the hose after {@code ticks} of siphoning, where there are enough. */
        int hoseAfter(int ticks) {
            return ticks < firstOreTicks ? 0 : Math.min(mostOres, 1 + (ticks - firstOreTicks) / oreTicks);
        }

        /** Ticks of siphoning until the hose has one more than after {@code ticks}. */
        int untilNext(int ticks) {
            return ticks < firstOreTicks ? firstOreTicks - ticks : oreTicks - (ticks - firstOreTicks) % oreTicks;
        }
    }

    public static final RecoveryTuning DEFAULT = new RecoveryTuning(
            new Way(240, 0.15, 36, 96, 4_000, 10, 24, 1800, 400, 200, 12),
            new Clamp(200, 80, 6, 600, 120, 3, 16),
            new Foot(new Siphon(80, 60, 2, 160), 0.5f),
            1000);
}
