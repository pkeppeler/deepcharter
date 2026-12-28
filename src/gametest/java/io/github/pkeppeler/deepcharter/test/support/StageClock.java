package io.github.pkeppeler.deepcharter.test.support;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Study of #233, throwaway: processor time of the calling thread per stage of chunk generation. A stage inside another
 * is counted in both.
 */
public final class StageClock {
    public static final Logger LOGGER = LoggerFactory.getLogger(StageClock.class);
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
    private static final boolean ON = System.getenv("DEEPCHARTER_STAGE_CLOCK") != null;
    /** Milliseconds of processor time added to each chunk's terrain, in place of layers not built. */
    private static final double EXTRA_MS =
            Double.parseDouble(System.getenv().getOrDefault("DEEPCHARTER_EXTRA_MS", "0"));

    /** Whether the unbuilt depth's rock is written a section at a time. */
    public static final boolean WHOLE_ROCK = System.getenv("DEEPCHARTER_WHOLE_ROCK") != null;

    /** The measured world's, for whole sections of rock. */
    public static volatile @Nullable PalettedContainerFactory factory;

    private record Sum(LongAdder nanos, LongAdder count) {}

    private static final Map<String, Sum> SUMS = new ConcurrentHashMap<>();
    private static volatile long serverThread;

    private StageClock() {}

    public static long now() {
        return ON ? THREADS.getCurrentThreadCpuTime() : 0;
    }

    public static void add(String stage, long from) {
        if (ON) {
            Sum sum = SUMS.computeIfAbsent(stage, key -> new Sum(new LongAdder(), new LongAdder()));
            sum.nanos.add(THREADS.getCurrentThreadCpuTime() - from);
            sum.count.increment();
        }
    }

    public static void time(String stage, Operation<Void> body, @Nullable Object... args) {
        long from = now();
        try {
            body.call(args);
        } finally {
            add(stage, from);
        }
    }

    /** Spends {@link #EXTRA_MS} of the calling thread. */
    public static void burn() {
        if (EXTRA_MS > 0) {
            long until = THREADS.getCurrentThreadCpuTime() + (long) (EXTRA_MS * 1e6);
            while (THREADS.getCurrentThreadCpuTime() < until) {
                Thread.onSpinWait();
            }
        }
    }

    /** Call on the server thread. */
    public static void reset() {
        SUMS.clear();
        serverThread = now();
    }

    /** Call on the server thread. One line a stage: world, round, columns asked for, stage, total ms, count. */
    public static void report(String world, int round, double columns, double processMs, double gcMs) {
        if (!ON) {
            return;
        }
        line(world, round, columns, "process", processMs, 1);
        line(world, round, columns, "gc_wall", gcMs, 1);
        line(world, round, columns, "server_thread", (now() - serverThread) / 1e6, 1);
        new TreeMap<>(SUMS)
                .forEach((stage, sum) -> line(world, round, columns, stage, sum.nanos.sum() / 1e6, sum.count.sum()));
    }

    private static void line(String world, int round, double columns, String stage, double ms, long count) {
        LOGGER.info("[stage]\t{}\t{}\t{}\t{}\t{}\t{}", world, round, columns, stage, String.format("%.3f", ms), count);
    }
}
