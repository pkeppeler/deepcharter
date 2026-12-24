package io.github.pkeppeler.deepcharter.test.support.balance;

/**
 * The chance of each state of a hull through one dive: a hundred steps from full to gone, each with the share of dives
 * that stand there. A hit moves shares down, by arithmetic and never by dice, so one dive has one answer on every
 * machine.
 */
public final class HullChance {
    private static final int STEPS = 100;

    private final double hullPerStep;
    /** The share of dives with this many steps of hull left; index 0 stays empty, for a hull at 0 is a wreck. */
    private final double[] left = new double[STEPS + 1];
    /** The same for those whose pilot has decided to go home, and is not on the way yet. */
    private final double[] turning = new double[STEPS + 1];

    private double wrecked;

    /** A dive that starts with a whole hull of {@code maxHull}. */
    public HullChance(double maxHull) {
        hullPerStep = maxHull / STEPS;
        left[STEPS] = 1;
    }

    /** {@code times} hits of {@code hull} points are due on average, each on its own chance. */
    public void hit(double times, double hull) {
        if (times <= 0 || hull <= 0) {
            return;
        }
        int rolls = (int) Math.ceil(times);
        for (int roll = 0; roll < rolls; roll++) {
            hitOnce(left, times / rolls, hull / hullPerStep);
            hitOnce(turning, times / rolls, hull / hullPerStep);
        }
    }

    /** A hit that falls between two steps is shared out between them, so that its mean is right. */
    private void hitOnce(double[] dives, double chance, double steps) {
        int whole = (int) steps;
        double part = steps - whole;
        for (int at = 1; at <= STEPS; at++) {
            double struck = dives[at] * chance;
            dives[at] -= struck;
            move(dives, at - whole, struck * (1 - part));
            move(dives, at - whole - 1, struck * part);
        }
    }

    private void move(double[] dives, int to, double share) {
        if (to <= 0) {
            wrecked += share;
        } else {
            dives[to] += share;
        }
    }

    /** The share of dives whose hull has run out since the last call. */
    public double takeWrecked() {
        double share = wrecked;
        wrecked = 0;
        return share;
    }

    /** Dives that leave for home, and the hull they had lost, added up over them. */
    public record Leaving(double share, double hullLost) {}

    /**
     * Sends home the dives whose pilot had decided to go at the last call, and has those decide that now have no more
     * than {@code hullShare} of the hull left. A hull is read after the blow, with the next slab already under the
     * drill, so whatever that slab holds strikes first.
     */
    public Leaving turnBack(double hullShare) {
        Leaving leaving = empty(turning);
        for (int at = 1; at <= hullShare * STEPS; at++) {
            turning[at] = left[at];
            left[at] = 0;
        }
        return leaving;
    }

    /** Sends home every dive that is left. */
    public Leaving leave() {
        Leaving decided = empty(turning);
        Leaving rest = empty(left);
        return new Leaving(decided.share() + rest.share(), decided.hullLost() + rest.hullLost());
    }

    private Leaving empty(double[] dives) {
        double share = 0;
        double lost = 0;
        for (int at = 1; at <= STEPS; at++) {
            share += dives[at];
            lost += dives[at] * (STEPS - at) * hullPerStep;
            dives[at] = 0;
        }
        return new Leaving(share, lost);
    }
}
