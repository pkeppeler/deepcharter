package io.github.pkeppeler.deepcharter.test.support;

import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fails the server GameTest that leaves behind something every later test shares (#2669), and takes it away, so the
 * tests after it run as they do alone: a mock player still online once the test that joined it has ended ({@link
 * MockPlayers}), and a server distance set past {@link ServerDistances}. A shard hides such a leak, because the test it
 * breaks is mostly in another one.
 */
public final class LeftoverGuard {
    private static final Logger LOGGER = LoggerFactory.getLogger(LeftoverGuard.class);

    /** The test that ticks now. Server thread only. */
    private static @Nullable GameTestInfo ticking;

    private LeftoverGuard() {}

    /** {@code GameTestInfoMixin} calls it as the test's tick begins. */
    public static void enter(GameTestInfo test) {
        ServerDistances.note(test);
        ticking = test;
    }

    /** Called as the tick of {@code test} returns. */
    public static void exit(GameTestInfo test) {
        ticking = null;
        ServerDistances.judge(test);
    }

    /** The test that ticks now; null between tests' ticks. */
    static @Nullable GameTestInfo ticking() {
        return ticking;
    }

    /** Fails {@code test}, which has ended, for the mock player it joined with no owner and left online. */
    static void leftOnline(GameTestInfo test, String player) {
        String message = test.id() + " has finished and left its mock player " + player
                + " online, where every later test meets them. Join them with MockPlayers.join(helper, ...), which takes"
                + " them away when the test ends, or call leave() on every way out.";
        // The runner has logged the test as passed, and a test that failed keeps its own failure: say it here too.
        LOGGER.error("{}", message);
        if (!test.hasFailed()) {
            test.fail(Component.literal(message));
        }
    }
}
