package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.playlog.PlayLog;
import io.github.pkeppeler.deepcharter.test.mixin.HandBreakAccess;
import io.github.pkeppeler.deepcharter.test.mixin.KeepAliveAccess;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DedicatedServerRelease;
import io.github.pkeppeler.deepcharter.test.support.LeaveThreads;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest for the thread a leaving player is cleared up on (#2741). A real client of a dedicated
 * server leaves by each way out: it quits, is kicked, times out and stays aboard as the server stops.
 * A mock player cannot show this, since it disconnects and is removed in one call on the server thread.
 *
 * <p>It asserts, for each way out, that the mod's two probed leave handlers, {@code ExploredMaps.leave} and
 * {@code HymnMoments.forget}, run on no thread but the server's, once each but at a server stop, and that the play log
 * gains one {@code session} line; and that a stop leaves nothing in {@code HandBreak}'s told lines and slowdowns or in
 * {@code BandCrossing}'s layers for the next world of the same game. Which of Fabric's two leave events fire, on what
 * thread and with the player still listed, is logged, not asserted: a way out is over when they have fired.
 */
public class ServerLeaveClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(ServerLeaveClientTest.class);
    private static final List<String> HANDLERS = List.of("ExploredMaps.leave", "HymnMoments.forget");
    private static final String LEAVE = "ServerPlayerEvents.LEAVE";
    private static final String DISCONNECT = "ServerPlayConnectionEvents.DISCONNECT";

    /** One run of one of Fabric's two events, as this test's own listener saw it. */
    private record Event(String name, Thread thread, boolean listed) {}

    private static final List<Event> EVENTS = new ArrayList<>();
    private static boolean registered;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        context.runOnClient(client -> register());
        try {
            List<String> wrong = new ArrayList<>();
            Path log = leaveEachWay(context, wrong);
            require(wrong.isEmpty(), String.join("; ", wrong));
            LOGGER.info("The play log at {} holds {} session lines", log, sessions(log));
            context.setScreen(TitleScreen::new);
        } finally {
            LeaveThreads.arm(false);
        }
    }

    private static void register() {
        if (registered) {
            return;
        }
        registered = true;
        ServerPlayConnectionEvents.DISCONNECT.register(
                (handler, server) -> record(DISCONNECT, server, handler.getPlayer()));
        ServerPlayerEvents.LEAVE.register(player -> record(LEAVE, player.level().getServer(), player));
    }

    private static void record(String name, MinecraftServer server, ServerPlayer player) {
        boolean listed = server.getPlayerList().getPlayers().contains(player);
        synchronized (EVENTS) {
            EVENTS.add(new Event(name, Thread.currentThread(), listed));
        }
    }

    private static Path leaveEachWay(ClientGameTestContext context, List<String> wrong) {
        AtomicReference<Thread> serverThread = new AtomicReference<>();
        AtomicReference<Path> log = new AtomicReference<>();
        UUID gone = UUID.randomUUID();
        int[] lines = new int[1];
        try (TestDedicatedServerContext server = DedicatedServerRelease.createServer(context, new Properties())) {
            server.runOnServer(minecraft -> {
                serverThread.set(Thread.currentThread());
                log.set(PlayLog.path(minecraft));
            });

            join(context, server);
            context.runOnClient(client -> client.disconnectFromWorld(Component.literal("quit by the test")));
            left(context, "a quit", serverThread.get(), log.get(), lines, wrong);

            join(context, server);
            server.runOnServer(
                    minecraft -> player(minecraft).connection.disconnect(Component.literal("kicked by the test")));
            left(context, "a kick", serverThread.get(), log.get(), lines, wrong);

            join(context, server);
            server.runOnServer(minecraft -> {
                KeepAliveAccess connection = (KeepAliveAccess) player(minecraft).connection;
                connection.deepcharter$setKeepAlivePending(true);
                connection.deepcharter$setKeepAliveTime(0);
            });
            left(context, "a timeout", serverThread.get(), log.get(), lines, wrong);

            join(context, server);
            server.runOnServer(minecraft -> {
                HandBreakAccess.deepcharter$told().add(gone + "/a line");
                HandBreakAccess.deepcharter$lastSlowed().put(gone, "2");
                layersSeen().put(gone, seenInTheEnd());
            });
        }
        // The server has stopped with its client still aboard. The client's own end of it follows. A stop may fire
        // ServerPlayerEvents.LEAVE for no one, so only the connection's event is certain.
        ClientWait.until(
                context,
                "the client out of the stopped server, and its connection closed there",
                client -> client.level == null && saw(DISCONNECT));
        check("a server stop", serverThread.get(), log.get(), lines, wrong);
        if (HandBreakAccess.deepcharter$told().contains(gone + "/a line")) {
            wrong.add("a server stop left HandBreak's told lines for the next world");
        }
        if (HandBreakAccess.deepcharter$lastSlowed().containsKey(gone)) {
            wrong.add("a server stop left HandBreak's slowdowns for the next world");
        }
        if (layersSeen().containsKey(gone)) {
            wrong.add("a server stop left BandCrossing's layers for the next world");
        }
        return log.get();
    }

    /** {@code BandCrossing.SEEN}, by reflection: the class is private to its package, so no accessor reaches it. */
    @SuppressWarnings("unchecked") // the field's own type, whose values are a record nothing outside can name
    private static Map<UUID, Object> layersSeen() {
        try {
            Field seen = bandCrossing("").getDeclaredField("SEEN");
            seen.setAccessible(true);
            return (Map<UUID, Object>) seen.get(null);
        } catch (ReflectiveOperationException e) {
            throw new LinkageError("BandCrossing.SEEN is gone", e);
        }
    }

    /** A layer seen in a level that no tick of the campaign world looks at, so it stays until something clears it. */
    private static Object seenInTheEnd() {
        try {
            Constructor<?> seen = bandCrossing("$Seen").getDeclaredConstructors()[0];
            seen.setAccessible(true);
            return seen.newInstance(Level.END, 1);
        } catch (ReflectiveOperationException e) {
            throw new LinkageError("BandCrossing.Seen is no longer a record of a level and a layer", e);
        }
    }

    private static Class<?> bandCrossing(String member) throws ClassNotFoundException {
        return Class.forName("io.github.pkeppeler.deepcharter.layer.BandCrossing" + member);
    }

    private static void join(ClientGameTestContext context, TestDedicatedServerContext server) {
        context.setScreen(TitleScreen::new);
        synchronized (EVENTS) {
            EVENTS.clear();
        }
        LeaveThreads.arm(false);
        server.connect();
        LeaveThreads.arm(true);
    }

    private static void left(
            ClientGameTestContext context, String way, Thread server, Path log, int[] lines, List<String> wrong) {
        ClientWait.until(
                context,
                "the player gone by " + way + ", with both leave events fired",
                client -> client.level == null && saw(LEAVE) && saw(DISCONNECT));
        check(way, server, log, lines, wrong);
    }

    private static boolean saw(String name) {
        synchronized (EVENTS) {
            return EVENTS.stream().anyMatch(event -> event.name().equals(name));
        }
    }

    private static void check(String way, Thread server, Path log, int[] lines, List<String> wrong) {
        synchronized (EVENTS) {
            if (EVENTS.isEmpty()) {
                LOGGER.info("{}: neither event fired", way);
            }
            for (Event event : EVENTS) {
                LOGGER.info(
                        "{}: {} on {}, the player {} the list",
                        way,
                        event.name(),
                        event.thread().getName(),
                        event.listed() ? "still in" : "not in");
            }
            EVENTS.clear();
        }
        List<LeaveThreads.Run> runs = LeaveThreads.runs();
        LeaveThreads.arm(false);
        runs.stream()
                .filter(run -> run.thread() != server)
                .forEach(run -> wrong.add(
                        way + " ran " + run.handler() + " on " + run.thread().getName()));
        if (!way.equals("a server stop")) {
            List<String> ran =
                    runs.stream().map(LeaveThreads.Run::handler).sorted().toList();
            if (!ran.equals(HANDLERS)) {
                wrong.add(way + " should run " + HANDLERS + " once each, ran " + ran);
            }
        }
        int now = sessions(log);
        if (now != lines[0] + 1) {
            wrong.add(way + " should write one session line, wrote " + (now - lines[0]));
        }
        lines[0] = now;
    }

    private static int sessions(Path log) {
        if (!Files.isRegularFile(log)) {
            return 0;
        }
        try {
            return (int) Files.readAllLines(log).stream()
                    .filter(line -> line.contains("\"type\":\"session\""))
                    .count();
        } catch (IOException e) {
            throw new UncheckedIOException("The play log cannot be read", e);
        }
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
