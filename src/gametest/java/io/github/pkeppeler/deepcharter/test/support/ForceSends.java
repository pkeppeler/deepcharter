package io.github.pkeppeler.deepcharter.test.support;

import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

/**
 * Counts vanilla's "standing on air - force-sending blocks below" lines (#1295), which {@code
 * ServerGamePacketListenerImpl} logs under its own logger, not this mod's. Attached once to the root logger and never
 * detached: same-named appenders collide.
 */
public final class ForceSends {
    private static final String MARKER = "standing on air - force-sending blocks below";
    private static final AtomicInteger COUNT = new AtomicInteger();
    private static final AtomicInteger FLIGHT_TICKS = new AtomicInteger();

    static {
        AbstractAppender appender =
                new AbstractAppender("deepcharter-force-sends", null, null, true, Property.EMPTY_ARRAY) {
                    @Override
                    public void append(LogEvent event) {
                        if (event.getMessage().getFormattedMessage().contains(MARKER)) {
                            COUNT.incrementAndGet();
                        }
                    }
                };
        appender.start();
        ((org.apache.logging.log4j.core.Logger) LogManager.getRootLogger()).addAppender(appender);
        ServerTickEvents.END_SERVER_TICK.register(ForceSends::watchFlight);
    }

    private ForceSends() {}

    /** The lines logged since the JVM started. */
    public static int total() {
        return COUNT.get();
    }

    /**
     * Monotonic: the server ticks, summed over players, in which a player not in spectator was in creative flight.
     * Every landing that ends a flight logs the line over a floor the server holds (#1343), so a test that asserts no
     * line fails when this moved.
     */
    public static int flightTicks() {
        return FLIGHT_TICKS.get();
    }

    private static void watchFlight(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.getAbilities().flying && !player.isSpectator()) {
                FLIGHT_TICKS.incrementAndGet();
            }
        }
    }
}
