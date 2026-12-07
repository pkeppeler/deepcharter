package io.github.pkeppeler.deepcharter.test.support;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;

/**
 * The server's tick times, for a client test that counts a line lag can cause (#1331, #1343): a wait for a calm server
 * before counting, and the slowest tick and longest wall-clock gap between ticks of each step while counting, so a red
 * run tells lag from the cause it tests.
 */
public final class TickWatch {
    /** One server tick's budget at 20 ticks a second. */
    private static final long TICK_BUDGET_NANOS = 50_000_000L;
    /** Short enough that a server that never calms fails in the wait, before the client-test watchdog's limit. */
    private static final int CALM_SECONDS = 30;

    private static final AtomicLong SLOWEST_TICK = new AtomicLong();
    private static final AtomicLong LONGEST_GAP = new AtomicLong();
    private static final AtomicLong LAST_TICK_END = new AtomicLong();
    private static volatile boolean watching;

    static {
        ServerTickEvents.END_SERVER_TICK.register(TickWatch::watchTick);
    }

    private TickWatch() {}

    /** Starts recording; {@link #step} reads what was recorded since. */
    public static void start() {
        LAST_TICK_END.set(0);
        SLOWEST_TICK.set(0);
        LONGEST_GAP.set(0);
        watching = true;
    }

    public static void stop() {
        watching = false;
    }

    /** The slowest tick and the longest gap between two ticks since the last step, for a step's record. */
    public static String step() {
        return "tick " + SLOWEST_TICK.getAndSet(0) / 1_000_000L + " ms, gap " + LONGEST_GAP.getAndSet(0) / 1_000_000L
                + " ms";
    }

    /**
     * Waits until every tick in the server's record of its last 100 (5 s) took under 50 ms, and names the slow ticks if
     * that takes over {@link #CALM_SECONDS}.
     */
    public static void awaitCalm(ClientGameTestContext context, TestServerContext server) {
        FarChunks.Deadline deadline = FarChunks.deadline(CALM_SECONDS);
        while (!server.computeOnServer(s -> slowTicksMillis(s).isEmpty())) {
            if (deadline.expired()) {
                throw new AssertionError("The server never settled in " + CALM_SECONDS
                        + " s: ticks over 50 ms in its last 100, in ms: "
                        + server.computeOnServer(TickWatch::slowTicksMillis));
            }
            context.waitTicks(1); // tick-wait: one tick between polls of a wall-clock wait
        }
    }

    private static List<Long> slowTicksMillis(MinecraftServer server) {
        List<Long> slow = new ArrayList<>();
        for (long nanos : server.getTickTimesNanos()) {
            if (nanos >= TICK_BUDGET_NANOS) {
                slow.add(nanos / 1_000_000L);
            }
        }
        return slow;
    }

    private static void watchTick(MinecraftServer server) {
        if (!watching) {
            return;
        }
        long now = System.nanoTime();
        long last = LAST_TICK_END.getAndSet(now);
        if (last != 0) {
            LONGEST_GAP.accumulateAndGet(now - last, Math::max);
        }
        // Vanilla writes this tick's time at the end of tickServer, before Fabric's end-of-tick event.
        SLOWEST_TICK.accumulateAndGet(server.getTickTimesNanos()[server.getTickCount() % 100], Math::max);
    }
}
