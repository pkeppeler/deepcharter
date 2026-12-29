package io.github.pkeppeler.deepcharter.test.support;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fails the server GameTest that leaves behind something every later test shares (#2669), and takes it away, so the
 * tests after it run as they do alone: a mock player still online once the test that joined it has ended ({@link
 * MockPlayers}), and a server distance changed past {@link ServerDistances}. A shard hides such a leak, because the
 * test it breaks is mostly in another one.
 *
 * <p>What no test can be named for stops the run, as {@link WorldDataGuard} does ({@link #check}).
 */
public final class LeftoverGuard implements ModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger(LeftoverGuard.class);

    /** The test that ticks now. Server thread only. */
    private static @Nullable GameTestInfo ticking;

    /** The server tick whose end {@link #check} last passed. */
    private static int checkedAtEndOfTick = -1;

    @Override
    public void onInitialize() {
        // After the finished tests' mocks have left, which MockPlayers does in a phase before this one.
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server instanceof GameTestServer) {
                checkedAtEndOfTick = check(server);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> ServerDistances.forget());
    }

    /**
     * Throws for what no test can be named for: an online player {@link MockPlayers} does not know, a mock joined with
     * no owner outside every test's tick, and a distance changed there. Nothing would take them away.
     *
     * @return the server's tick count
     */
    public static int check(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            MockPlayer mock = MockPlayers.find(player.getUUID());
            String name = player.getGameProfile().name();
            if (mock == null) {
                throw new IllegalStateException("MockPlayers does not know the online player " + name
                        + ", so nothing takes them away when their test ends. Join them with"
                        + " MockPlayers.join(helper, ...), not placeNewPlayer or makeMockServerPlayerInLevel.");
            }
            if (mock.belongsToNobody()) {
                throw new IllegalStateException("The mock player " + name + " was joined with no owner while no test"
                        + " ticked, so nothing takes them away. Join them with MockPlayers.join(helper, ...).");
            }
        }
        ServerDistances.check(server);
        return server.getTickCount();
    }

    /** The server tick whose end was last checked, so that a test sees that the ends of ticks are checked at all. */
    public static int checkedAtEndOfTick() {
        return checkedAtEndOfTick;
    }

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
