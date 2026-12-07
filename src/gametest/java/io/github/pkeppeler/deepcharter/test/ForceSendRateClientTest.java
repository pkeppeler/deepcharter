package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ForceSendProbe;
import io.github.pkeppeler.deepcharter.test.support.ForceSends;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TickWatch;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest for #1343: the two conditions that make vanilla's "standing on air - force-sending blocks below" on
 * every try, so at its 200-tick cooldown rate, as the bore playtest logged it (#1295). A creative player on a stone
 * floor at the foot of a bore runs one condition per window. Each window counts the client's landings and the probe's
 * disagreements: every on-foot move packet that met vanilla's condition, cooldown or not, each with the probe's verdict
 * on whether the server's own blocks hold up the landing ({@link ForceSendProbe#unsupported}).
 *
 * <p>Vanilla's check reads the server's previous move of the player, made before the packet's own. A server move
 * updates the player's collision flags only when it moves vertically, and the server simulates the player each tick:
 * with gravity, which reaches the floor, or in flight, which does not.
 *
 * <ul>
 *   <li><b>Creative flight's landing</b> disagrees every time, over a floor the server holds: benign. The resend
 *       carries what the client has, and the player stays where the client put them. The control: flight that never
 *       lands disagrees nowhere.
 *   <li><b>A patch the server refuses</b>, placed under the feet, disagrees over air: the client lands on the block it
 *       predicted before the refusal reaches it. Nothing in this mod refuses a placement (#1331), and the servers we
 *       package set {@code spawn-protection=0}, so it is a condition, not the playtest's cause. The control: patches
 *       the server keeps make no disagreement over air.
 * </ul>
 */
public class ForceSendRateClientTest implements FabricClientGameTest {
    private static final int X = 31000;
    private static final int HEIGHT = 24;
    /** Chunks; the integrated server's view distance follows it, so nothing far off generates while counting. */
    private static final int RENDER_DISTANCE = 2;
    /** How long the server may take to calm down ({@link TickWatch#awaitCalm}). */
    private static final int CALM_SECONDS = 30;

    private static final int HOVER_TICKS = 100;
    /** About 55 ticks a flight trip. */
    private static final int FLIGHT_TICKS = 200;

    private static final int LEAST_FLIGHT_LANDINGS = 3;
    /** About 47 ticks a kept patch: the jump, its landing, the break and the fall back. */
    private static final int KEPT_TICKS = 120;

    private static final int LEAST_KEPT = 2;
    /** About 27 ticks a refused patch. */
    private static final int REFUSED_TICKS = 120;

    private static final int LEAST_REFUSALS = 3;
    /** How far apart the server and the client may hold a player standing on the floor after a landing. */
    private static final double SAME_PLACE = 1.0E-3;

    private static final Logger LOGGER = LoggerFactory.getLogger(ForceSendRateClientTest.class);

    private static volatile boolean counting;
    private static volatile boolean wasOnGround = true;
    private static final AtomicInteger LANDINGS = new AtomicInteger();
    private static volatile boolean refusing;
    private static final AtomicInteger REFUSALS = new AtomicInteger();

    static {
        ClientTickEvents.END_CLIENT_TICK.register(ForceSendRateClientTest::watchLandings);
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (refusing && !level.isClientSide()) {
                REFUSALS.incrementAndGet();
                return InteractionResult.FAIL;
            }
            return InteractionResult.PASS;
        });
    }

    /**
     * One condition's window.
     *
     * @param landings the client's landings, counted on the client
     * @param disagreements on-ground packets over a server move with no collision below, cooldown or not
     * @param unsupported the disagreements over no server block
     * @param lines the force-send lines logged, at most one in 200 ticks: evidence, never asserted
     */
    private record Window(
            String name, int ticks, int landings, int disagreements, int unsupported, int lines, String tickTimes) {
        @Override
        public String toString() {
            return name + ": " + ticks + " ticks, " + landings + " landings, " + disagreements + " disagreements ("
                    + unsupported + " unsupported), " + lines + " lines; " + tickTimes;
        }
    }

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
                    refusing = false;
                    TickWatch.stop();
                    ForceSendProbe.watch(false);
                }
            });
        }
    }

    private static void cases(ClientGameTestContext context, TestServerContext server, int floor) {
        Window hover = window(context, server, "creative flight, never landing", HOVER_TICKS, () -> {
            if (!flying(context)) {
                startFlying(context);
            }
            context.getInput().holdKeyFor(options -> options.keyJump, 15);
            context.getInput().holdKeyFor(options -> options.keyShift, 10);
        });
        double[] farthest = {0};
        int flightBefore = ForceSends.flightTicks();
        Window flight = window(context, server, "creative flight, landing each trip", FLIGHT_TICKS, () -> {
            startFlying(context);
            context.getInput().holdKeyFor(options -> options.keyJump, 15);
            land(context);
            context.waitTicks(5); // tick-wait: the landing's packet reaching the server
            farthest[0] = Math.max(farthest[0], apart(context, server));
        });
        int flew = ForceSends.flightTicks() - flightBefore;
        int[] placed = {0};
        Window kept = window(context, server, "patch the server keeps, landing on it", KEPT_TICKS, () -> {
            patch(context);
            if (server.computeOnServer(
                    s -> s.overworld().getBlockState(new BlockPos(X, floor, X)).is(Blocks.STONE))) {
                placed[0]++;
                // Break the patch, so the next jump patches the floor again.
                context.getInput().pressKey(options -> options.keyAttack);
                context.waitTicks(20); // tick-wait: the fall back to the floor
            }
        });
        Window refused;
        refusing = true;
        REFUSALS.set(0);
        try {
            refused = window(
                    context, server, "patch the server refuses, landing on it", REFUSED_TICKS, () -> patch(context));
        } finally {
            refusing = false;
        }

        require(hover.landings() == 0 && hover.disagreements() == 0, "flight that never lands disagreed: " + hover);
        // The client counts a landing a tick before the server reads its packet, so the last may fall past the window.
        require(
                flight.landings() >= LEAST_FLIGHT_LANDINGS && flight.disagreements() >= flight.landings() - 1,
                "not every flight landing disagreed: " + flight);
        require(
                flight.unsupported() == 0,
                "a flight landing disagreed over a block the server lacks, which is not benign: " + flight);
        // The positive control of the readers that fail on a flight (OnFootForceSendClientTest, BoreTripsClientTest).
        require(flew > 0, "ForceSends saw no flight in the flight window: " + flight);
        require(
                farthest[0] < SAME_PLACE,
                "the server and client held the player " + farthest[0] + " apart after a flight landing: " + flight);
        require(
                placed[0] >= LEAST_KEPT && kept.landings() >= LEAST_KEPT && kept.unsupported() == 0,
                placed[0] + " patches kept; " + kept);
        require(
                REFUSALS.get() >= LEAST_REFUSALS && refused.unsupported() >= 1,
                "a refused patch never disagreed over air: " + REFUSALS.get() + " refusals; " + refused);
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
        ForceSendProbe.watch(true);
        TickWatch.start();
    }

    /** Runs {@code cycle} until {@code ticks} server ticks have passed, from the floor on foot with the server calm. */
    private static Window window(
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
        TickWatch.step();
        int start = server.computeOnServer(MinecraftServer::getTickCount);
        int lines = ForceSends.total();
        int disagreements = ForceSendProbe.disagreements();
        int unsupported = ForceSendProbe.unsupported();
        LANDINGS.set(0);
        counting = true;
        while (server.computeOnServer(MinecraftServer::getTickCount) - start < ticks) {
            cycle.run();
        }
        counting = false;
        Window window = new Window(
                name,
                server.computeOnServer(MinecraftServer::getTickCount) - start,
                LANDINGS.get(),
                ForceSendProbe.disagreements() - disagreements,
                ForceSendProbe.unsupported() - unsupported,
                ForceSends.total() - lines,
                TickWatch.step());
        LOGGER.info("[force-send-rate] {}", window);
        return window;
    }

    /** How far apart the server and the client hold the player. */
    private static double apart(ClientGameTestContext context, TestServerContext server) {
        Vec3 onServer = server.computeOnServer(s -> player(s).position());
        return context.computeOnClient(client -> client.player == null
                ? Double.POSITIVE_INFINITY
                : client.player.position().distanceTo(onServer));
    }

    /** Double-taps jump: creative flight on. */
    private static void startFlying(ClientGameTestContext context) {
        context.getInput().holdKeyFor(options -> options.keyJump, 1);
        context.waitTicks(1); // tick-wait: the gap of a double tap
        context.getInput().holdKeyFor(options -> options.keyJump, 1);
        context.waitTicks(2); // tick-wait: the toggle reaching the server
    }

    /** Sinks with sneak until the client lands, which ends creative flight. */
    private static void land(ClientGameTestContext context) {
        for (int i = 0;
                i < 20 && !context.computeOnClient(client -> client.player != null && client.player.onGround());
                i++) {
            context.getInput().holdKeyFor(options -> options.keyShift, 10);
        }
    }

    private static boolean flying(ClientGameTestContext context) {
        return context.computeOnClient(client -> client.player != null && client.player.getAbilities().flying);
    }

    /**
     * A pillar jump without flight, looking down: one jump press, a block placed on the floor under the feet at the top
     * of the jump, and the landing on it. One press never toggles creative flight.
     */
    private static void patch(ClientGameTestContext context) {
        context.runOnClient(client -> {
            if (client.player != null) {
                client.player.setXRot(90);
            }
        });
        context.getInput().holdKeyFor(options -> options.keyJump, 1);
        context.waitTicks(6); // tick-wait: the top of the jump
        context.getInput().pressKey(options -> options.keyUse);
        context.waitTicks(20); // tick-wait: the landing, on the patch or, refused, on the floor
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

    private static void carve(ServerLevel level, int floor) {
        RoomCarver.carve(level, X - 3, X + 3, floor - 1, floor - 1, X - 3, X + 3, Blocks.STONE);
        RoomCarver.carve(level, X - 1, X + 1, floor, floor + HEIGHT, X - 1, X + 1, Blocks.AIR);
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
