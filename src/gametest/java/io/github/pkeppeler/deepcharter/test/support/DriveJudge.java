package io.github.pkeppeler.deepcharter.test.support;

/**
 * The floor comparison and the coast's reach of {@link PodDrives}, kept out of {@code src/client} so that {@code
 * DriveJudgeTest} runs the same code as the client drive tests. The reach is a literal here, not read from {@code
 * PodGlideTuning}: it bounds how far past a stop the server hid every drive test lets a pod be drawn, and {@code
 * DriveJudgeTest} fails a retune that moves it, so a larger overshoot is a decision made here, not a side effect.
 */
public final class DriveJudge {
    private DriveJudge() {}

    /**
     * The network sends a position as a multiple of this (VecDeltaCodec.TRUNCATION_STEPS is 4096). Two rounded positions, and a lerp between
     * them, differ from the truth by at most one quantum.
     */
    public static final double POSITION_QUANTUM = 1.0 / 4096;

    public static boolean reaches(double measured, double floor) {
        return measured >= floor - POSITION_QUANTUM;
    }

    /**
     * Ticks of its speed a whole coast draws past where the server put the pod: four full-speed ticks and the tail's
     * 0.6 (#1408; 3.6 before). 0.92 blocks at the stock cruise of 0.2, 2.208 at a tier 3 sprint of 0.48.
     */
    public static double coastReach() {
        return 4.6;
    }
}
