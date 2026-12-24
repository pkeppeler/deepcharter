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
            hitOnce(times / rolls, hull / hullPerStep);
        }
    }

    /** A hit that falls between two steps is shared out between them, so that its mean is right. */
    private void hitOnce(double chance, double steps) {
        int whole = (int) steps;
        double part = steps - whole;
        for (int at = 1; at <= STEPS; at++) {
            double struck = left[at] * chance;
            left[at] -= struck;
            move(at - whole, struck * (1 - part));
            move(at - whole - 1, struck * part);
        }
    }

    private void move(int to, double share) {
        if (to <= 0) {
            wrecked += share;
        } else {
            left[to] += share;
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

    /** Sends home the dives with no more than {@code hullShare} of the hull left. 1 sends all of them. */
    public Leaving leave(double hullShare) {
        double share = 0;
        double lost = 0;
        for (int at = 1; at <= hullShare * STEPS; at++) {
            share += left[at];
            lost += left[at] * (STEPS - at) * hullPerStep;
            left[at] = 0;
        }
        return new Leaving(share, lost);
    }
}
