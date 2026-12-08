package io.github.pkeppeler.deepcharter.test.support;

import net.minecraft.core.Holder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.clock.ClockInstance;
import net.minecraft.world.clock.ServerClockManager;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.level.storage.ServerLevelData;

/**
 * The one way a server test writes a world clock or the game time; {@code gradle/gametest.gradle.kts} fails the build
 * for a direct write elsewhere.
 */
public final class TestClocks {
    private TestClocks() {}

    /**
     * Runs {@code body} with {@code clock} paused at {@code ticks}, then puts its ticks and pause back. Call it on the
     * server thread: the pin and the restore happen on the caller's tick, so no other test sees the pinned clock.
     */
    public static void paused(MinecraftServer server, Holder<WorldClock> clock, long ticks, Runnable body) {
        ServerClockManager clocks = server.clockManager();
        ClockInstance before = clocks.getInstance(clock);
        long originalTicks = before.totalTicks();
        boolean originalPaused = before.isPaused();
        try {
            clocks.setPaused(clock, true);
            clocks.setTotalTicks(clock, ticks);
            body.run();
        } finally {
            clocks.setTotalTicks(clock, originalTicks);
            clocks.setPaused(clock, originalPaused);
        }
    }

    /**
     * Runs {@code body} with {@code level}'s game time set to {@code ticks}, then puts it back. Call it on the server
     * thread: every arming window, due time and cooldown reads the game time, so the set and the restore happen on the
     * caller's tick and no other test sees it move.
     */
    public static void atGameTime(ServerLevel level, long ticks, Runnable body) {
        ServerLevelData data = (ServerLevelData) level.getLevelData();
        long original = data.getGameTime();
        try {
            data.setGameTime(ticks);
            body.run();
        } finally {
            data.setGameTime(original);
        }
    }
}
