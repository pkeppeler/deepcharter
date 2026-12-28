package io.github.pkeppeler.deepcharter.test.support;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;

/**
 * What the calling thread computed while a body ran, for a test that judges a cost (#2656). The wall clock also
 * counts the time a busy runner puts the thread aside and another thread's garbage collection.
 *
 * <p>Not in the figure: work a body hands to another thread, and time the calling thread waits (a lock, a
 * {@code Future.get}, a synchronous chunk load, disk). A cost made of those is judged on the wall clock, with the
 * reason at the site.
 */
public final class ProcessorTime {
    private ProcessorTime() {}

    /** Runs {@code body} and answers the nanoseconds of processor time the current thread spent in it. */
    public static long nanos(Runnable body) {
        ThreadMXBean threads = ManagementFactory.getThreadMXBean();
        long start = read(threads);
        body.run();
        return read(threads) - start;
    }

    /** The current thread's processor time; never the wall clock in its place. */
    private static long read(ThreadMXBean threads) {
        // -1 while the measurement is off; a JVM without it throws here by itself.
        long nanos = threads.getCurrentThreadCpuTime();
        if (nanos < 0) {
            throw new IllegalStateException("this JVM does not measure the processor time of the current thread ("
                    + Thread.currentThread() + "), so a test cannot judge a cost");
        }
        return nanos;
    }
}
