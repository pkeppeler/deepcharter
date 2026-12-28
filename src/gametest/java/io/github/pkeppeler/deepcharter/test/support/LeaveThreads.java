package io.github.pkeppeler.deepcharter.test.support;

import java.util.ArrayList;
import java.util.List;

/**
 * The thread each probed leave handler of the mod ran on, for {@code ServerLeaveClientTest}. The probes are test mixins
 * on what two features call when a player leaves; they record only while the test arms them.
 */
public final class LeaveThreads {
    /** One run of a handler. */
    public record Run(String handler, Thread thread) {}

    private static final List<Run> RUNS = new ArrayList<>();
    private static boolean armed;

    private LeaveThreads() {}

    public static synchronized void arm(boolean on) {
        armed = on;
        RUNS.clear();
    }

    public static synchronized void ran(String handler) {
        if (armed) {
            RUNS.add(new Run(handler, Thread.currentThread()));
        }
    }

    public static synchronized List<Run> runs() {
        return List.copyOf(RUNS);
    }
}
