package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.leave.ClientDisconnect;
import io.github.pkeppeler.deepcharter.test.mixin.PodSealsAccess;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DedicatedServerRelease;
import io.github.pkeppeler.deepcharter.test.support.LogCapture;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest for the door every client clean-up at a disconnect goes through (#2434, ADR 0254). A dedicated
 * server kicks the player. Fabric's own event then comes from the network thread or from the render thread, whichever
 * gets there first, so the kick is made again until it has come from the network thread once, a few times at most.
 * Either way the clean-ups run once, on the render thread, one that throws is logged by its feature's name and the one
 * registered after it runs. A reconnect
 * made after that runs nothing more, not even as its play connection is built, and keeps what it is sent. A leave
 * from the render thread has run them before the call returns. A singleplayer leave runs them too, and a world opened
 * after it keeps its own state. The test also pins why the door does not queue on {@code client.execute}: a task
 * queued before a leave is dropped by it. The second world's stop empties the cab-leak cue's server-side stamps.
 */
public class ClientDisconnectClientTest implements FabricClientGameTest {
    private static final String THROWER = "the throwing probe of ClientDisconnectClientTest";
    /** Registered once for the JVM, as a feature's clean-up is; armed only while this test runs. */
    private static final AtomicBoolean ARMED = new AtomicBoolean();

    private static final AtomicInteger FIRST = new AtomicInteger();
    private static final AtomicInteger AFTER_THE_THROWER = new AtomicInteger();
    private static final AtomicInteger OFF_THE_RENDER_THREAD = new AtomicInteger();
    private static final AtomicInteger EVENT_OFF_THE_RENDER_THREAD = new AtomicInteger();
    private static final AtomicInteger EVENT_ON_THE_RENDER_THREAD = new AtomicInteger();
    /** The kicks to try for one whose event the network thread fires. */
    private static final int MOST_KICKS = 5;

    private static final Logger LOGGER = LoggerFactory.getLogger(ClientDisconnectClientTest.class);
    /** The clean-up runs that had happened when the latest play connection was built. */
    private static final AtomicInteger RUNS_AT_INIT = new AtomicInteger(-1);

    private static boolean registered;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        context.runOnClient(client -> register());
        ARMED.set(true);
        try {
            kickAndReconnect(context);
            twoWorlds(context);
        } finally {
            ARMED.set(false);
        }
    }

    private static void register() {
        if (registered) {
            return;
        }
        registered = true;
        ClientDisconnect.onLeave("the first probe", () -> {
            FIRST.incrementAndGet();
            if (!Minecraft.getInstance().isSameThread()) {
                OFF_THE_RENDER_THREAD.incrementAndGet();
            }
        });
        ClientDisconnect.onLeave(THROWER, () -> {
            if (ARMED.get()) {
                throw new IllegalStateException("thrown on purpose");
            }
        });
        ClientDisconnect.onLeave("the last probe", AFTER_THE_THROWER::incrementAndGet);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            (client.isSameThread() ? EVENT_ON_THE_RENDER_THREAD : EVENT_OFF_THE_RENDER_THREAD).incrementAndGet();
        });
        ClientPlayConnectionEvents.INIT.register((handler, client) -> RUNS_AT_INIT.set(AFTER_THE_THROWER.get()));
    }

    private static void kickAndReconnect(ClientGameTestContext context) {
        try (TestDedicatedServerContext server = DedicatedServerRelease.createServer(context, new Properties())) {
            server.connect();
            server.runOnServer(minecraft -> found(minecraft, "Disconnect Crew"));
            ClientWait.until(
                    context,
                    "the charter on the client",
                    client -> ClientCharter.view().isPresent());

            int network = EVENT_OFF_THE_RENDER_THREAD.get();
            int render = EVENT_ON_THE_RENDER_THREAD.get();
            for (int kick = 1; kick <= MOST_KICKS && EVENT_OFF_THE_RENDER_THREAD.get() == network; kick++) {
                kickAndComeBack(context, server);
                int fromNetwork = EVENT_OFF_THE_RENDER_THREAD.get() - network;
                int fromRender = EVENT_ON_THE_RENDER_THREAD.get() - render;
                LOGGER.info("[kick-race] kick {}: network thread {}, render thread {}", kick, fromNetwork, fromRender);
                require(
                        fromNetwork + fromRender == kick,
                        "a kick should fire Fabric's event once: " + kick + " kicks fired it " + fromNetwork
                                + " times on the network thread and " + fromRender + " on the render thread");
            }
            require(
                    EVENT_OFF_THE_RENDER_THREAD.get() > network,
                    "positive control: none of " + MOST_KICKS + " kicks fired Fabric's event on the network thread, "
                            + (EVENT_ON_THE_RENDER_THREAD.get() - render) + " fired it on the render thread");
            int runs = AFTER_THE_THROWER.get();

            // As the pause menu leaves, read in the same task: the clean-ups ran in place.
            AtomicBoolean queuedRan = new AtomicBoolean();
            context.runOnClient(client -> {
                queueFromAnotherThread(client, () -> queuedRan.set(true));
                client.disconnectFromWorld(Component.literal("left by the test"));
                requireRan(runs + 1, "a leave from a server, before the call returned");
                require(ClientCharter.view().isEmpty(), "the title screen should see no charter");
            });
            context.waitTicks(5);
            require(!queuedRan.get(), "premise: Minecraft.disconnect drops a task queued for the render thread");
        }
    }

    /** One kick and the reconnect after it, with every check of both, whichever thread fired Fabric's event. */
    private static void kickAndComeBack(ClientGameTestContext context, TestDedicatedServerContext server) {
        int runs = AFTER_THE_THROWER.get();
        LogCapture log = LogCapture.start("The clean-up of ");
        server.runOnServer(
                minecraft -> player(minecraft).connection.disconnect(Component.literal("kicked by the test")));
        ClientWait.until(
                context,
                "the disconnected screen",
                client -> client.level == null && client.gui.screen() instanceof DisconnectedScreen);
        requireRan(runs + 1, "a kick");
        require(
                log.errors().size() == 1 && log.errors().getFirst().contains(THROWER),
                "only the throwing clean-up should fail, and be logged once, got " + log.errors());
        require(
                context.computeOnClient(client -> ClientCharter.view().isEmpty()),
                "the kicked server's charter should be gone");

        context.setScreen(TitleScreen::new);
        server.connect();
        require(
                RUNS_AT_INIT.get() == runs + 1,
                "a reconnect should run nothing more: only the kick's run should be there when its play connection is built, got "
                        + (RUNS_AT_INIT.get() - runs));
        ClientWait.until(
                context,
                "the charter sent again",
                client -> ClientCharter.view().isPresent());
        context.waitTicks(20);
        require(
                context.computeOnClient(client -> ClientCharter.view().isPresent()),
                "the new connection's state should be kept");
        requireRan(runs + 1, "a reconnect");
    }

    private static void twoWorlds(ClientGameTestContext context) {
        int runs = AFTER_THE_THROWER.get();
        // A singleplayer test world is left by closing it: the harness refuses a leave made any other way.
        try (TestSingleplayerContext first = context.worldBuilder().create()) {
            first.getServer().runOnServer(minecraft -> found(minecraft, "First World Crew"));
            ClientWait.until(
                    context,
                    "the first world's charter",
                    client -> ClientCharter.view().isPresent());
        }
        requireRan(runs + 1, "a leave to the title screen");
        require(
                context.computeOnClient(client -> ClientCharter.view().isEmpty()),
                "the title screen should see no charter");

        UUID gone = UUID.randomUUID();
        try (TestSingleplayerContext second = context.worldBuilder().create()) {
            require(
                    RUNS_AT_INIT.get() == runs + 1,
                    "opening the second world should run nothing more: only the first world's run should be there when its connection is built");
            second.getServer().runOnServer(minecraft -> {
                found(minecraft, "Second World Crew");
                PodSealsAccess.deepcharter$airRedAt().put(gone, 1L);
            });
            ClientWait.until(
                    context,
                    "the second world's charter",
                    client -> ClientCharter.view().isPresent());
            requireRan(runs + 1, "opening another world");
        }
        requireRan(runs + 2, "closing the second world");
        require(
                !PodSealsAccess.deepcharter$airRedAt().containsKey(gone),
                "a stopped server should forget the cab-leak cue's stamps");
        require(OFF_THE_RENDER_THREAD.get() == 0, "a clean-up ran off the render thread");
    }

    private static void queueFromAnotherThread(Minecraft client, Runnable task) {
        Thread other = new Thread(() -> client.execute(task), "a stand-in for the network thread");
        other.start();
        try {
            other.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while queueing", e);
        }
    }

    private static void requireRan(int expected, String after) {
        require(
                FIRST.get() == expected && AFTER_THE_THROWER.get() == expected,
                "after " + after + " the clean-ups before and after the thrower should have run " + expected
                        + " times, ran " + FIRST.get() + " and " + AFTER_THE_THROWER.get());
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static void found(MinecraftServer server, String name) {
        require(
                Charters.found(server, player(server).getUUID(), name).isEmpty(),
                "founding " + name + " should succeed");
    }
}
