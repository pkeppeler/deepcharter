package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ForceSendProbe;
import io.github.pkeppeler.deepcharter.test.support.ForceSends;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Exploration for #1343: force-send lines per window under each lead's condition. */
public class ForceSendRateClientTest implements FabricClientGameTest {
    private static final int X = 31000;
    private static final int HEIGHT = 24;
    private static final int RENDER_DISTANCE = 2;
    private static final int SILENT_TICKS = 260;
    private static final int LINE_COOLDOWN_TICKS = 220;
    private static final int WINDOW_TICKS = 600;

    private static final Logger LOGGER = LoggerFactory.getLogger("ForceSendRateClientTest");

    private static volatile int lagMillis;
    private static volatile boolean refusing;
    private static volatile boolean counting;
    private static final AtomicInteger LANDINGS = new AtomicInteger();
    private static final AtomicInteger REFUSED = new AtomicInteger();
    private static volatile boolean wasOnGround = true;

    static {
        ServerTickEvents.START_SERVER_TICK.register(ForceSendRateClientTest::lag);
        ClientTickEvents.END_CLIENT_TICK.register(ForceSendRateClientTest::watchLandings);
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (refusing && !level.isClientSide()) {
                REFUSED.incrementAndGet();
                return InteractionResult.FAIL;
            }
            return InteractionResult.PASS;
        });
    }

    private record Row(String condition, int ticks, int landings, int disagreements, int lines) {
        @Override
        public String toString() {
            return String.format(
                    "| %s | %d | %d | %d | %d | %.1f |",
                    condition, ticks, landings, disagreements, lines, lines * 1200.0 / ticks);
        }
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.startUntimed(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            ClientChecks.withRenderDistance(context, RENDER_DISTANCE, () -> {
                try {
                    explore(context, singleplayer.getServer());
                } finally {
                    lagMillis = 0;
                    refusing = false;
                    counting = false;
                    ForceSendProbe.watch(false);
                }
            });
        }
    }

    private static void explore(ClientGameTestContext context, TestServerContext server) {
        int floor = CampaignBands.LAYER_1.minY() + 60;
        context.waitTicks(SILENT_TICKS); // tick-wait: the connection's first 200 ticks log nothing
        server.runOnServer(s -> {
            ServerPlayer player = player(s);
            player.setGameMode(GameType.SPECTATOR);
            player.teleportTo(s.overworld(), X + 0.5, floor + 2, X + 0.5, Set.of(), 0, 0, true);
        });
        ClientWait.until(
                context,
                "the chunks round the bore on the server",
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
            player.getInventory().setSelectedSlot(0);
        });
        ForceSendProbe.watch(true);
        List<Row> rows = new ArrayList<>();
        String only = System.getenv().getOrDefault("DEEPCHARTER_FORCE_SEND_RATE", "all");
        if (only.equals("all") || only.contains("stand")) {
            rows.add(window(context, server, "creative, standing", () -> context.waitTicks(20)));
        }
        if (only.equals("all") || only.contains("hover")) {
            rows.add(window(context, server, "creative flight up and down the bore, no landing", () -> {
                hover(context);
            }));
            landAfter(context, floor);
        }
        if (only.equals("all") || only.contains("hop")) {
            rows.add(window(context, server, "creative flight, landing each trip", () -> hop(context, floor)));
        }
        if (only.equals("all") || only.contains("jump")) {
            rows.add(window(context, server, "creative, jumping on the spot without flight", () -> {
                context.getInput().holdKeyFor(options -> options.keyJump, 1);
                context.waitTicks(15);
            }));
        }
        if (only.equals("all") || only.contains("drop")) {
            rows.add(window(context, server, "creative, dropping 8 blocks without flight", () -> {
                server.runOnServer(
                        s -> player(s).teleportTo(s.overworld(), X + 0.5, floor + 8, X + 0.5, Set.of(), 0, 0, true));
                waitLanded(context, floor);
                context.waitTicks(10);
            }));
        }
        if (only.equals("all") || only.contains("survival")) {
            server.runOnServer(s -> player(s).setGameMode(GameType.SURVIVAL));
            rows.add(window(context, server, "survival, jumping down from 3 blocks", () -> {
                server.runOnServer(
                        s -> player(s).teleportTo(s.overworld(), X + 0.5, floor + 3, X + 0.5, Set.of(), 0, 0, true));
                waitLanded(context, floor);
                context.waitTicks(20);
            }));
            server.runOnServer(s -> player(s).setGameMode(GameType.CREATIVE));
        }
        if (only.equals("all") || only.contains("laghover")) {
            lagMillis = 60;
            rows.add(window(context, server, "lag 60 ms/tick, creative flight, no landing", () -> {
                hover(context);
            }));
            landAfter(context, floor);
            lagMillis = 0;
        }
        if (only.equals("all") || only.contains("lagwalk")) {
            lagMillis = 60;
            rows.add(window(context, server, "lag 60 ms/tick, creative on foot, walking", () -> {
                context.getInput().holdKeyFor(options -> options.keyUp, 10);
                context.getInput().holdKeyFor(options -> options.keyDown, 10);
            }));
            lagMillis = 0;
        }
        if (only.equals("all") || only.contains("laghop")) {
            lagMillis = 60;
            rows.add(window(context, server, "lag 60 ms/tick, creative flight, landing", () -> hop(context, floor)));
            lagMillis = 0;
        }
        if (only.equals("all") || only.contains("refuse")) {
            refusing = true;
            rows.add(window(context, server, "patch the server refuses, landing on it", () -> patch(context, floor)));
            refusing = false;
        }
        if (only.equals("all") || only.contains("patch")) {
            rows.add(window(context, server, "patch the server keeps, landing on it", () -> patch(context, floor)));
        }
        LOGGER.info(
                "[force-send-rate] | condition | ticks | landings | disagreements | lines | lines per 1200 ticks |");
        for (Row row : rows) {
            LOGGER.info("[force-send-rate] {}", row);
        }
        LOGGER.info("[force-send-rate] refused placements: {}", REFUSED.get());
    }

    private static Row window(ClientGameTestContext context, TestServerContext server, String name, Runnable cycle) {
        server.runOnServer(s -> {
            ServerPlayer player = player(s);
            player.getAbilities().flying = false;
            player.onUpdateAbilities();
        });
        ClientWait.until(
                context,
                "the player on foot on the floor",
                client -> client.player != null && client.player.onGround() && !client.player.getAbilities().flying);
        clearCooldown(context);
        int startTick = server.computeOnServer(MinecraftServer::getTickCount);
        int lines = ForceSends.total();
        int disagreements = ForceSendProbe.disagreements();
        LANDINGS.set(0);
        counting = true;
        while (server.computeOnServer(MinecraftServer::getTickCount) - startTick < WINDOW_TICKS) {
            cycle.run();
        }
        counting = false;
        int ticks = server.computeOnServer(MinecraftServer::getTickCount) - startTick;
        Row row = new Row(
                name,
                ticks,
                LANDINGS.get(),
                ForceSendProbe.disagreements() - disagreements,
                ForceSends.total() - lines);
        LOGGER.info("[force-send-rate] {}", row);
        ForceSendProbe.Shot shot;
        while ((shot = ForceSendProbe.poll()) != null) {
            LOGGER.info(
                    "[force-send-rate]   line at t{}: supported {}, moves {}",
                    shot.tick(),
                    shot.serverSupported(),
                    shot.moves());
        }
        return row;
    }

    /** Waits until no line has come for a cooldown, so the window's first disagreement logs. */
    private static void clearCooldown(ClientGameTestContext context) {
        int seen = ForceSends.total();
        do {
            seen = ForceSends.total();
            context.waitTicks(LINE_COOLDOWN_TICKS); // tick-wait: vanilla's 200-tick cooldown between lines
        } while (ForceSends.total() != seen);
        while (ForceSendProbe.poll() != null) {}
    }

    private static void startFlying(ClientGameTestContext context) {
        context.getInput().holdKeyFor(options -> options.keyJump, 1);
        context.waitTicks(1);
        context.getInput().holdKeyFor(options -> options.keyJump, 1);
        context.waitTicks(2);
    }

    private static boolean flying(ClientGameTestContext context) {
        return context.computeOnClient(client -> client.player != null && client.player.getAbilities().flying);
    }

    /** Takes off, rises and sinks without touching the floor. */
    private static void hover(ClientGameTestContext context) {
        if (!flying(context)) {
            startFlying(context);
            context.getInput().holdKeyFor(options -> options.keyJump, 20);
        }
        context.getInput().holdKeyFor(options -> options.keyJump, 20);
        context.getInput().holdKeyFor(options -> options.keyShift, 15);
    }

    private static void landAfter(ClientGameTestContext context, int floor) {
        for (int i = 0; i < 20 && !onFloor(context, floor); i++) {
            context.getInput().holdKeyFor(options -> options.keyShift, 10);
        }
    }

    /** Takes off, rises a few blocks and sinks to a landing. */
    private static void hop(ClientGameTestContext context, int floor) {
        startFlying(context);
        context.getInput().holdKeyFor(options -> options.keyJump, 15);
        landAfter(context, floor);
        context.waitTicks(5);
    }

    /**
     * A pillar jump without flight: jumps, places a block under the feet at the top of the jump, and lands on it. A
     * single jump press, so it never toggles creative flight.
     */
    private static void patch(ClientGameTestContext context, int floor) {
        context.runOnClient(client -> {
            if (client.player != null) {
                client.player.setXRot(90);
            }
        });
        context.getInput().holdKeyFor(options -> options.keyJump, 1);
        context.waitTicks(6);
        String use = context.computeOnClient(ForceSendRateClientTest::describeUse);
        context.getInput().pressKey(options -> options.keyUse);
        context.waitTicks(20);
        String after = context.computeOnClient(ForceSendRateClientTest::describeUse);
        LOGGER.info("[force-send-rate]   use: {}; then {}", use, after);
        if (!refusing && !onFloor(context, floor)) {
            // Break the patch, so the next trip places it again.
            context.getInput().pressKey(options -> options.keyAttack);
            context.waitTicks(20);
        }
    }

    private static String describeUse(Minecraft client) {
        if (client.player == null) {
            return "none";
        }
        String hit = client.hitResult instanceof net.minecraft.world.phys.BlockHitResult b
                ? b.getType() + " " + b.getBlockPos() + " " + b.getDirection()
                : String.valueOf(client.hitResult);
        return client.player.getMainHandItem() + " hit " + hit + " at " + client.player.position() + " xrot "
                + client.player.getXRot();
    }

    private static boolean onFloor(ClientGameTestContext context, int floor) {
        return context.computeOnClient(
                client -> client.player != null && client.player.onGround() && client.player.getY() < floor + 1.5);
    }

    private static void waitLanded(ClientGameTestContext context, int floor) {
        ClientWait.until(
                context,
                "landed",
                client -> client.player != null && client.player.onGround() && client.player.getY() < floor + 1);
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

    private static void lag(MinecraftServer server) {
        int millis = lagMillis;
        if (millis > 0) {
            try {
                Thread.sleep(millis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static void carve(ServerLevel level, int floor) {
        RoomCarver.carve(level, X - 3, X + 3, floor - 1, floor - 1, X - 3, X + 3, Blocks.STONE);
        RoomCarver.carve(level, X - 1, X + 1, floor, floor + HEIGHT, X - 1, X + 1, Blocks.AIR);
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
