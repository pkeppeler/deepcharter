package io.github.pkeppeler.deepcharter.hangar;

import java.util.List;

/**
 * What losing a pod costs, by the depth its wreck lies at (#2267), read as {@code LossTuning.DEFAULT.thing()}. Giving a
 * wreck up is the baseline and every other loss is a share of it, the same for every chassis: a crew that loses a pod
 * gets a bare one of the same kind back, so what it lost is parts, cargo and time.
 *
 * @param givenUp    what giving a wreck up puts on the debt, at some depths, the shallowest first. Between two of them
 *                   it grows by the same share every metre, so it has no step at a layer's edge; above the first and
 *                   below the last it stays as it is there. It follows what a minute of digging earns
 * @param towedShare the share of that which a wreck brought home costs in all, the rescue tug and the restore
 */
public record LossTuning(List<Point> givenUp, double towedShare) {
    /**
     * What giving a wreck up costs at one depth.
     *
     * @param depth   metres under sea level
     * @param dollars what goes on the debt
     */
    public record Point(int depth, long dollars) {}

    /** To the nearest of these the console asks. */
    private static final long GIVEN_UP_STEP = 100;

    private static final long RESTORE_STEP = 10;

    /** Two points a layer, in its top and its bottom zone; the first is layer 1's top, the user's $2,000. */
    public static final LossTuning DEFAULT = new LossTuning(
            List.of(
                    new Point(127, 2_000),
                    new Point(287, 3_100),
                    new Point(362, 3_500),
                    new Point(532, 4_500),
                    new Point(618, 9_800),
                    new Point(788, 14_500),
                    new Point(863, 40_000),
                    new Point(1_055, 58_000)),
            0.1);

    public LossTuning {
        givenUp = List.copyOf(givenUp);
        if (givenUp.isEmpty()) {
            throw new IllegalArgumentException("giving a wreck up needs a price at one depth at least");
        }
        for (int i = 1; i < givenUp.size(); i++) {
            if (givenUp.get(i).depth() <= givenUp.get(i - 1).depth()
                    || givenUp.get(i).dollars() < givenUp.get(i - 1).dollars()) {
                throw new IllegalArgumentException("a deeper wreck costs no less to give up: " + givenUp);
            }
        }
        if (!(towedShare > 0 && towedShare < 1)) {
            throw new IllegalArgumentException("towing a wreck home costs a share of giving it up, got " + towedShare);
        }
    }

    /** What giving up a wreck that lies {@code depth} metres down puts on the charter's debt, in dollars. */
    // test-seam: the proposal of #2267; the hangar console charges it once the user has agreed to the amounts
    public long givenUpAt(int depth) {
        return Math.round(exactAt(depth) / GIVEN_UP_STEP) * GIVEN_UP_STEP;
    }

    /** What the hangar asks to restore a pod the crew had already, wrecked {@code depth} metres down, in dollars. */
    // test-seam: the proposal of #2267; the hangar console charges it once the user has agreed to the amounts
    public long restoredAt(int depth) {
        double restore = exactAt(depth) * towedShare - HangarTuning.DEFAULT.tugPrice();
        return Math.max(RESTORE_STEP, Math.round(restore / RESTORE_STEP) * RESTORE_STEP);
    }

    private double exactAt(int depth) {
        Point above = givenUp.getFirst();
        if (depth <= above.depth()) {
            return above.dollars();
        }
        for (Point below : givenUp) {
            if (depth <= below.depth()) {
                double way = (depth - above.depth()) / (double) Math.max(1, below.depth() - above.depth());
                return above.dollars() * Math.pow(below.dollars() / (double) above.dollars(), way);
            }
            above = below;
        }
        return above.dollars();
    }
}
