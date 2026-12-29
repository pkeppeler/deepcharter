package io.github.pkeppeler.deepcharter.creature.recovery;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.Map;
import net.minecraft.resources.Identifier;

/**
 * Tunables of the Recovery units, read as {@code RecoveryTuning.DEFAULT.thing()} (#930).
 *
 * @param way   how one comes and goes
 * @param clamp what it does on a hull, and what ends it
 * @param foot  what it does to a person on foot
 * @param draw  what brings one, and how often
 * @param feeDollars what the Company bills for a visit that got away with something
 */
public record RecoveryTuning(Way way, Clamp clamp, Foot foot, Draw draw, long feeDollars) {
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
     * @param stowTicks ticks it stays before them once it has let go, of those in which it can be broken: within
     *                  reach of a hand for as many blows as that takes
     * @param leastLeft the share of the suit, and of the breath, below which it leaves a person alone
     */
    public record Foot(Siphon siphon, int stowTicks, float leastLeft) {
        public Foot {
            if (stowTicks < 1 || !(leastLeft > 0 && leastLeft < 1)) {
                throw new IllegalArgumentException("a Recovery unit's shackle is out of range: " + this);
            }
        }
    }

    /**
     * What brings one, and how often. A zone that is not named has none: only those below the authorised area are.
     *
     * @param minutes     by the zone's name, the mean minutes until a visit for who draws one all the time, once the
     *                    pause after the last is over: from visit to visit it is some 2.4 minutes more, the pause and
     *                    the visit itself. Set by the share of a dive in which one could come, which
     *                    {@code RecoveryDiveTest} measures: half in the Cinder Crust, where a pod's own shaft is too
     *                    short for one to have come by, 81% in the Arteries and 95% in Checkpoint
     * @param checkTicks  ticks between two looks at who draws one
     * @param gapTicks    ticks after a visit in which its charter, and everybody it was with, has no other; and as
     *                    many after the notice that begins act 3
     * @param footGapTicks ticks after a visit on foot in which that person has no other on foot
     * @param mostInLevel the most units in a level at once
     * @param helpBlocks  blocks within which a crewmate can come to a person's help
     * @param podBlocks   blocks within which a lone person's pod counts as in reach
     * @param spotMinutes the mean minutes until a Tally comes to watch a pod by the Conduit, where one could come
     * @param watchTicks  ticks a Tally watches a pod before it calls
     * @param callTicks   ticks after a call in which a unit sets out as soon as it can
     */
    public record Draw(
            Map<String, Double> minutes,
            int checkTicks,
            int gapTicks,
            int footGapTicks,
            int mostInLevel,
            double helpBlocks,
            double podBlocks,
            double spotMinutes,
            int watchTicks,
            int callTicks) {
        private static final int MINUTE_TICKS = 1200;

        public Draw {
            minutes = Map.copyOf(minutes);
            if (minutes.values().stream().anyMatch(each -> !(each * MINUTE_TICKS >= checkTicks))
                    || checkTicks < 1
                    || gapTicks < 1
                    || footGapTicks < gapTicks
                    || mostInLevel < 1
                    || helpBlocks <= 0
                    || podBlocks <= 0
                    || !(spotMinutes * MINUTE_TICKS >= checkTicks)
                    || watchTicks < 1
                    || callTicks < checkTicks) {
                throw new IllegalArgumentException("a Recovery unit's draw is out of range: " + this);
            }
        }

        /** The chance of one look that a Tally comes to watch a pod by the Conduit. */
        double spotChance() {
            return checkTicks / (spotMinutes * MINUTE_TICKS);
        }

        /** The chance of one look in {@code zone} that a unit comes; 0 in a zone that has none. */
        double chance(Identifier zone) {
            Double each = zone.getNamespace().equals(DeepCharter.MOD_ID) ? minutes.get(zone.getPath()) : null;
            return each == null ? 0 : checkTicks / (each * MINUTE_TICKS);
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
            new Foot(new Siphon(80, 60, 2, 160), 60, 0.5f),
            new Draw(
                    Map.of("cinder_crust", 3.5, "arteries", 3.5, "checkpoint", 2.5),
                    100,
                    2400,
                    12_000,
                    3,
                    32,
                    64,
                    2.0,
                    300,
                    400),
            1000);
}
