package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ForceSendProbe;
import io.github.pkeppeler.deepcharter.test.support.ForceSends;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TickWatch;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTests for #1343: the conditions that make vanilla's "standing on air - force-sending blocks below" at its
 * 200-tick cooldown rate, as the bore playtest logged it (#1295). A creative player on a stone floor at the foot of a
 * bore runs one condition per window. Each window counts the client's landings, the lines, and the probe's
 * disagreements: every on-foot move packet that met vanilla's condition, cooldown or not ({@link
 * ForceSendProbe#disagreements}).
 *
 * <p>Vanilla's check reads the server's previous move of the player, made before the packet's own. A server move
 * updates the player's collision flags only when it moves vertically, and the server simulates the player each tick
 * (gravity, or flight). The cases run as two classes, each in a world of its own, to keep each under the client-test
 * limit: {@link FlightLandingForceSendClientTest} and {@link RefusedPatchForceSendClientTest}.
 */
abstract class ForceSendRateCases implements FabricClientGameTest {
    private static final int X = 31000;
    private static final int HEIGHT = 24;
    /** Chunks; the integrated server's view distance follows it, so nothing far off generates while counting. */
    private static final int RENDER_DISTANCE = 2;
    /** Vanilla's ticks between two lines for one player. */
    static final int COOLDOWN_TICKS = 200;
    /**
     * More than {@link #COOLDOWN_TICKS}: this long after the last line, and after the player joined (vanilla sends
     * nothing in a connection's first 200 ticks), the window's first disagreement logs.
     */
    private static final int CLEAR_TICKS = 220;
    /**
     * How far past the cooldown a line of a run may come: the longest cycle of the drivers below (a flight trip, about
     * 55 ticks) with margin.
     */
    private static final int RUN_SLACK_TICKS = 80;
    /** How long the server may take to calm down ({@link TickWatch#awaitCalm}). */
    private static final int CALM_SECONDS = 30;

    private static final Logger LOGGER = LoggerFactory.getLogger(ForceSendRateCases.class);

    private static volatile boolean counting;
    private static volatile boolean wasOnGround = true;
    private static final AtomicInteger LANDINGS = new AtomicInteger();
    private static volatile int linesSeen;
    /** The server tick of the last force-send line. */
    private static volatile int lastLineTick;

    static {
        ClientTickEvents.END_CLIENT_TICK.register(ForceSendRateCases::watchLandings);
        ServerTickEvents.END_SERVER_TICK.register(ForceSendRateCases::watchLines);
    }

    /**
     * One condition's window.
     *
     * @param landings the client's landings, counted on the client
     * @param disagreements on-ground packets over a server move with no collision below, cooldown or not
     * @param lines the force-send lines logged
     * @param shots the lines as the probe saw them, in order
     * @param tickTimes the server's slowest tick and longest gap in the window ({@link TickWatch#step})
     */
    record Window(
            String name,
            int ticks,
            int landings,
            int disagreements,
            int lines,
            List<ForceSendProbe.Shot> shots,
            String tickTimes) {
        @Override
        public String toString() {
            List<String> seen = new ArrayList<>();
            for (ForceSendProbe.Shot shot : shots) {
                seen.add("t" + shot.tick() + (shot.serverSupported() ? " supported" : " UNSUPPORTED"));
            }
            return String.format(
                    "%s: %d ticks, %d landings, %d disagreements, %d lines (%.1f per 1200 ticks) %s; %s",
                    name, ticks, landings, disagreements, lines, lines * 1200.0 / ticks, seen, tickTimes);
        }
    }

    abstract void cases(ClientGameTestContext context, TestServerContext server, int floor);

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            ClientChecks.withRenderDistance(context, RENDER_DISTANCE, () -> {
                try {
                    TestServerContext server = singleplayer.getServer();
                    int floor = CampaignBands.LAYER_1.minY() + 60;
                    setUp(context, server, floor);
                    cases(context, server, floor);
                } finally {
                    counting = false;
                    TickWatch.stop();
                    ForceSendProbe.watch(false);
                }
            });
        }
    }

    /** A stone floor at the foot of a 3 by 3 bore, and the player on it in creative with a stack of stone. */
    private static void setUp(ClientGameTestContext context, TestServerContext server, int floor) {
        server.runOnServer(s -> {
            ServerPlayer player = player(s);
            player.setGameMode(GameType.SPECTATOR);
            player.teleportTo(s.overworld(), X + 0.5, floor + 2, X + 0.5, Set.of(), 0, 0, true);
        });
        ClientWait.until(
                context,
                "the bore's chunk on the server",
                () -> server.computeOnServer(s -> s.overworld().getChunkSource().getChunkNow(X >> 4, X >> 4) != null),
                () -> "not loaded");
        server.runOnServer(s -> carve(s.overworld(), floor));
        ClientWait.until(
                context,
                "the client holding the bore",
                client -> client.level != null
                        && client.level
                                .getBlockState(new BlockPos(X, floor + HEIGHT - 1, X))
                                .isAir()
                        && client.level
                                .getBlockState(new BlockPos(X, floor - 1, X))
                                .is(Blocks.STONE));
        ClientWait.chunksAround(context, X, X, RENDER_DISTANCE * SectionPos.SECTION_SIZE);
        server.runOnServer(s -> {
            ServerPlayer player = player(s);
            player.setGameMode(GameType.CREATIVE);
            player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        });
        // A line of an earlier class in this JVM came in another world, whose tick count is not this one's.
        linesSeen = ForceSends.total();
        lastLineTick = -CLEAR_TICKS;
        ForceSendProbe.watch(true);
        TickWatch.start();
    }

    /**
     * Runs {@code cycle} until {@code ticks} server ticks have passed, from the floor on foot with the cooldown clear
     * and the server calm, and records the window.
     */
    static Window window(
            ClientGameTestContext context, TestServerContext server, String name, int ticks, Runnable cycle) {
        // Spectator, which the setup passes through, leaves creative flight on.
        server.runOnServer(s -> {
            ServerPlayer player = player(s);
            player.getAbilities().flying = false;
            player.onUpdateAbilities();
        });
        ClientWait.until(
                context,
                "the player on foot on the floor",
                client -> client.player != null && client.player.onGround() && !client.player.getAbilities().flying);
        TickWatch.awaitCalm(context, server, CALM_SECONDS);
        ClientWait.until(
                context,
                "vanilla's force-send cooldown to clear",
                () -> server.computeOnServer(
                        s -> s.getTickCount() - lastLineTick >= CLEAR_TICKS && player(s).tickCount >= CLEAR_TICKS),
                () -> "last line at tick " + lastLineTick);
        int seen = ForceSends.total();
        while (ForceSendProbe.poll() != null) {
            // The lines before the window.
        }
        TickWatch.step();
        int start = server.computeOnServer(MinecraftServer::getTickCount);
        int disagreements = ForceSendProbe.disagreements();
        LANDINGS.set(0);
        counting = true;
        while (server.computeOnServer(MinecraftServer::getTickCount) - start < ticks) {
            cycle.run();
        }
        counting = false;
        int ran = server.computeOnServer(MinecraftServer::getTickCount) - start;
        List<ForceSendProbe.Shot> shots = new ArrayList<>();
        ForceSendProbe.Shot shot;
        while ((shot = ForceSendProbe.poll()) != null) {
            shots.add(shot);
        }
        Window window = new Window(
                name,
                ran,
                LANDINGS.get(),
                ForceSendProbe.disagreements() - disagreements,
                ForceSends.total() - seen,
                List.copyOf(shots),
                TickWatch.step());
        LOGGER.info("[force-send-rate] {}", window);
        for (ForceSendProbe.Shot line : shots) {
            LOGGER.info("[force-send-rate]   t{}: moves {}", line.tick(), line.moves());
        }
        return window;
    }

    /**
     * Requires {@code window}'s lines to be a run at vanilla's cooldown rate: at least {@code least}, each seen by the
     * probe, each one cooldown after the last, give or take one driver cycle.
     */
    static void requireCooldownRun(Window window, int least) {
        require(
                window.lines() >= least && window.lines() == window.shots().size(),
                "a run of at least " + least + " lines, each seen by the probe: " + window);
        for (int i = 1; i < window.shots().size(); i++) {
            int gap = window.shots().get(i).tick() - window.shots().get(i - 1).tick();
            require(
                    gap >= COOLDOWN_TICKS && gap <= COOLDOWN_TICKS + RUN_SLACK_TICKS,
                    "lines " + gap + " ticks apart, not at the cooldown rate: " + window);
        }
    }

    /** Double-taps jump: creative flight on. */
    static void startFlying(ClientGameTestContext context) {
        context.getInput().holdKeyFor(options -> options.keyJump, 1);
        context.waitTicks(1); // tick-wait: the gap of a double tap
        context.getInput().holdKeyFor(options -> options.keyJump, 1);
        context.waitTicks(2); // tick-wait: the toggle reaching the server
    }

    /** Sinks with sneak until the client lands, which ends creative flight. */
    static void land(ClientGameTestContext context) {
        for (int i = 0; i < 20 && !onGround(context); i++) {
            context.getInput().holdKeyFor(options -> options.keyShift, 10);
        }
    }

    static boolean onGround(ClientGameTestContext context) {
        return context.computeOnClient(client -> client.player != null && client.player.onGround());
    }

    static void lookDown(ClientGameTestContext context) {
        context.runOnClient(client -> {
            if (client.player != null) {
                client.player.setXRot(90);
            }
        });
    }

    private static void watchLandings(Minecraft client) {
        if (client.player == null) {
            return;
        }
        boolean onGround = client.player.onGround();
        if (counting && onGround && !wasOnGround) {
            LANDINGS.incrementAndGet();
        }
        wasOnGround = onGround;
    }

    private static void watchLines(MinecraftServer server) {
        int lines = ForceSends.total();
        if (lines != linesSeen) {
            linesSeen = lines;
            lastLineTick = server.getTickCount();
        }
    }

    private static void carve(ServerLevel level, int floor) {
        RoomCarver.carve(level, X - 3, X + 3, floor - 1, floor - 1, X - 3, X + 3, Blocks.STONE);
        RoomCarver.carve(level, X - 1, X + 1, floor, floor + HEIGHT, X - 1, X + 1, Blocks.AIR);
    }

    static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
