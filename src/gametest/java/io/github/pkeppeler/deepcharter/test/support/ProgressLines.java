package io.github.pkeppeler.deepcharter.test.support;

import java.util.concurrent.TimeUnit;

/**
 * Which of the runner's progress bars to log. Vanilla logs one every 20 ticks and the GameTest server does not pace its
 * ticks, so a run that waited wrote hundreds of equal lines a second (#2623).
 */
public final class ProgressLines {
    /** How often a bar that has not changed is logged, so that a run that waits still says so. */
    public static final long REPEAT_NANOS = TimeUnit.SECONDS.toNanos(30);

    private String last = "";
    private long lastNanos;

    /** Whether to log {@code bar} at {@code nanos}: it changed, or was last logged {@link #REPEAT_NANOS} ago. */
    public boolean due(String bar, long nanos) {
        if (bar.equals(last) && nanos - lastNanos < REPEAT_NANOS) {
            return false;
        }
        last = bar;
        lastNanos = nanos;
        return true;
    }
}
