package io.github.pkeppeler.deepcharter.creature.scab;

/**
 * Tunables of the Scabs' crust (#931), read as {@code ScabTuning.DEFAULT.crust()} and so on.
 *
 * @param crust what the crust does by itself
 * @param push  what it takes a pod to go through it
 * @param place where it may be laid
 * @param draw  what brings the Scabs, and what they do there
 */
public record ScabTuning(Crust crust, Push push, Place place, Draw draw) {
    /**
     * What the crust does by itself.
     *
     * @param coolTicks    ticks until fresh crust is cold
     * @param crumbleTicks ticks from then until it falls to nothing
     * @param hardness     its hardness (rock is 1.5): the drill's timing and a hand's read it
     * @param light        the block light fresh crust gives
     * @param stepDamage   health that standing on fresh crust costs a person each time it hurts, twice a second
     */
    public record Crust(int coolTicks, int crumbleTicks, float hardness, int light, float stepDamage) {}

    /**
     * What a pod pays to go through a row.
     *
     * @param freshTicks   ticks an empty pod pushes at a row with fresh crust in it
     * @param cooledTicks  the same for a row that is cold all through
     * @param ladenTimes   how many times as long a pod takes that can only just climb; one in between takes its share
     * @param restTicks    ticks a pod may leave off before it starts over
     * @param freshHull    share of a full hull that a fresh row costs before a radiator
     * @param coolantQuenches what a coolant system spends to save the hull from one fresh row
     * @param leastHull    share of a full hull that crust never takes: it closes a way home, it never wrecks
     */
    public record Push(
            int freshTicks,
            int cooledTicks,
            float ladenTimes,
            int restTicks,
            float freshHull,
            int coolantQuenches,
            float leastHull) {}

    /**
     * Where a row may close.
     *
     * @param boreTicks   ticks a row counts as freshly bored
     * @param mostRows    bored rows remembered for one pod
     * @param overPod     blocks from a pod to the nearest row that may close behind it
     * @param betweenPods blocks from each of two pods in one bore to a row between them
     * @param sameBore    blocks to the side of a row within which a pod may have to come home through it
     * @param holdReach   a row with lining this near any of its cells, in each direction (a cube), stays open
     * @param mostClosed  rows that may lie closed over one pod at a time, whoever laid them
     * @param boreBlocks  blocks along a bore in which they are counted: more than a drill bores while crust lasts
     */
    public record Place(
            int boreTicks,
            int mostRows,
            int overPod,
            int betweenPods,
            int sameBore,
            int holdReach,
            int mostClosed,
            int boreBlocks) {}

    /**
     * What brings a pair, and how it works.
     *
     * @param warmTicks    ticks of drilling that heat the rock enough to draw a pair
     * @param coolShare    share of a tick's heat that a tick without the drill takes away
     * @param radiatorPart how much of the heat a radiator's ratio counts for: the rest every drill gives
     * @param checkTicks   ticks between two searches for a way from the lava
     * @param quietTicks   ticks without the drill after which they turn back
     * @param restTicks    ticks of drilling that a pod gets free once a pair has gone
     * @param pair         how many come
     * @param alarmPair    how many come while the alarm of the zone rings, if the level has room for them
     * @param alarmTimes   how many times as fast the rock heats then
     * @param most         the most in one level
     * @param minSteps     the fewest steps' worth of time from their showing to the mouth: a crew's warning
     * @param outFrom      blocks from a pod or a person on foot within which none comes out
     * @param flareReach   blocks from the pod or the mouth within which a burning flare turns them back
     * @param maxSteps     the longest way they come by
     * @param mostCells    cells that one search may look at
     * @param speed        blocks a tick they walk
     * @param layTicks     ticks in which one of them lays a cell
     * @param stayTicks    ticks at the mouth without a cell laid after which they go home
     * @param rows         rows that they close at most
     * @param health       what it takes to kill one
     * @param burn         health that touching one costs a person
     */
    public record Draw(
            int warmTicks,
            float coolShare,
            float radiatorPart,
            int checkTicks,
            int quietTicks,
            int restTicks,
            int pair,
            int alarmPair,
            int alarmTimes,
            int most,
            int minSteps,
            int outFrom,
            int flareReach,
            int maxSteps,
            int mostCells,
            double speed,
            int layTicks,
            int stayTicks,
            int rows,
            float health,
            float burn) {}

    /** What a crew has at least to see a pair and let go of the drill, before the quiet that sends it home begins. */
    public static final int NOTICE_TICKS = 80;

    /** When a crew that still drills is told once more. */
    static final int REMIND_TICKS = 100;

    /**
     * (A) Fresh for 20 s and gone 3 minutes later. A row holds an empty pod 1.5 s fresh and 2 s cold, twice that with
     * all the load it can climb with. A fresh row costs 3% of the hull.
     */
    public static final ScabTuning DEFAULT = new ScabTuning(
            new Crust(400, 3600, 1.5f, 7, 1f),
            new Push(30, 40, 2f, 20, 0.03f, 2, 0.05f),
            new Place(6000, 600, 4, 12, 64, 2, 5, 128),
            new Draw(140, 0.5f, 0.75f, 100, 100, 400, 2, 3, 2, 6, 22, 4, 8, 96, 3000, 0.1, 10, 900, 5, 8f, 1f));

    public ScabTuning {
        if (crust.coolTicks() < 1 || crust.crumbleTicks() < 1 || !(crust.hardness() > 0f)) {
            throw new IllegalArgumentException("crust has to cool, to crumble and to be of some hardness");
        }
        if (push.freshTicks() < 1 || push.cooledTicks() < 1 || !(push.ladenTimes() >= 1f) || push.restTicks() < 1) {
            throw new IllegalArgumentException("a pod pushes for a tick or more, and no shorter with a load");
        }
        if (!(push.leastHull() > 0f && push.leastHull() <= 1f && push.freshHull() >= 0f && push.freshHull() <= 1f)) {
            throw new IllegalArgumentException("crust takes a share of a hull, and must leave a pod some");
        }
        if (draw.checkTicks() < 1
                || draw.layTicks() < 1
                || draw.stayTicks() < 1
                || draw.pair() < 1
                || draw.alarmPair() < draw.pair()
                || draw.alarmTimes() < 1
                || !(draw.speed() > 0)) {
            throw new IllegalArgumentException("a pair is one or more, and it looks, walks and lays");
        }
        // Each sets out a step nearer the mouth than the one before it.
        if ((draw.minSteps() - draw.alarmPair() + 1) / draw.speed() < draw.quietTicks() + NOTICE_TICKS) {
            throw new IllegalArgumentException(
                    "a crew has 4 seconds to see a pair and let go, and is rid of it in time");
        }
        if (place.boreTicks() < 1
                || place.betweenPods() < place.overPod()
                || place.sameBore() < place.betweenPods()
                || place.mostClosed() < draw.rows()) {
            throw new IllegalArgumentException("a row between two pods keeps farther off than one behind a pod");
        }
        if (place.mostRows() < 1 || place.overPod() < 1 || place.holdReach() < 0) {
            throw new IllegalArgumentException("crust keeps off pods and lining, and remembers a row at least");
        }
    }
}
