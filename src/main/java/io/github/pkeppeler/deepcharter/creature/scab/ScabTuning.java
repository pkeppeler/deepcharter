package io.github.pkeppeler.deepcharter.creature.scab;

/**
 * Tunables of the Scabs' crust (#931), read as {@code ScabTuning.DEFAULT.crust()} and so on.
 *
 * @param crust what the crust does by itself
 * @param push  what it takes a pod to go through it
 * @param place where it may be laid
 */
public record ScabTuning(Crust crust, Push push, Place place) {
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
     * @param leastHull    share of a full hull that crust never takes: it closes a way home, it never wrecks
     */
    public record Push(
            int freshTicks, int cooledTicks, float ladenTimes, int restTicks, float freshHull, float leastHull) {}

    /**
     * Where a row may close.
     *
     * @param boreTicks   ticks a row counts as freshly bored
     * @param mostRows    bored rows remembered for one pod
     * @param overPod     blocks from a pod to the nearest row that may close behind it
     * @param betweenPods blocks from each of two pods in one bore to a row between them
     * @param sameBore    blocks along a bore within which two pods are in the same one
     * @param holdReach   a row with lining this near any of its cells, in each direction (a cube), stays open
     */
    public record Place(int boreTicks, int mostRows, int overPod, int betweenPods, int sameBore, int holdReach) {}

    /**
     * (A) Fresh for 20 s and gone 3 minutes later. A row holds an empty pod 1.5 s fresh and 2 s cold, twice that with
     * all the load it can climb with. A fresh row costs 3% of the hull.
     */
    public static final ScabTuning DEFAULT = new ScabTuning(
            new Crust(400, 3600, 1.5f, 7, 1f),
            new Push(30, 40, 2f, 5, 0.03f, 0.05f),
            new Place(6000, 600, 4, 12, 64, 2));

    public ScabTuning {
        if (crust.coolTicks() < 1 || crust.crumbleTicks() < 1 || !(crust.hardness() > 0f)) {
            throw new IllegalArgumentException("crust has to cool, to crumble and to be of some hardness");
        }
        if (push.freshTicks() < 1 || push.cooledTicks() < 1 || !(push.ladenTimes() >= 1f) || push.restTicks() < 1) {
            throw new IllegalArgumentException("a pod pushes for a tick or more, and no shorter with a load");
        }
        if (!(push.leastHull() > 0f)) {
            throw new IllegalArgumentException("crust must leave a pod some hull");
        }
        if (place.mostRows() < 1 || place.overPod() < 1 || place.holdReach() < 0) {
            throw new IllegalArgumentException("crust keeps off pods and lining, and remembers a row at least");
        }
    }
}
