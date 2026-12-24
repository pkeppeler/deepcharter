package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ForceSendProbe;
import io.github.pkeppeler.deepcharter.test.support.ForceSends;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TickWatch;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest for #1317: a real client on foot in a bore carved in the campaign world, on each of our blocks, makes
 * vanilla's server log no "standing on air - force-sending blocks below". That line means the client reports on-ground
 * where the server's last move found nothing below, so a block the client holds and the server does not would make it.
 * A mock player cannot show that: only a real client holds its own copy of the chunks and does its own collision.
 * Standing on the blocks is {@link OnFootForceSendClientTest}'s; walking on them, the tether's winch and the taut line
 * are {@link OnFootTetherForceSendClientTest}'s. Each sets up its own world and runs its own control.
 *
 * <p>Jumping is left out: vanilla's check is a false alarm on a jump's take-off and landing, with none of our blocks
 * near. So is a lagging server, which makes the line on plain stone too (#1343): the render distance is small, so the
 * server generates nothing far off, and the player is counted only once the client holds every chunk in view and the
 * server is calm. Each step records the server's slowest tick, so a red run tells lag from a block disagreement.
 *
 * <p>A line is excused only when {@code ForceSendProbe} finds the server's own blocks holding up the landing (vanilla's
 * stale-move race). Every excused line is logged, and more than {@link #MAX_EXCUSED} in a class fail it.
 *
 * <p>The control: the server removes the stone patch without telling the client, and the player drops onto it again.
 * The line must come, so a zero above is not the appender or the line's wording failing.
 */
abstract class OnFootForceSendCases implements FabricClientGameTest {
    static final int X = 29000;
    static final int DROP = 12;

    /** More than vanilla's 200 ticks between two lines for one player. */
    static final int LINE_COOLDOWN_TICKS = 220;
    /** The walls of the room above the bore. */
    static final int ROOM_RADIUS = 8;

    /** Chunks; the integrated server's view distance follows it, so nothing far off generates while counting. */
    private static final int RENDER_DISTANCE = 2;

    /** Named for the running class; the probe's static listener logs through it too. */
    private static volatile Logger log = LoggerFactory.getLogger(OnFootForceSendCases.class);

    /** Each force-send line, as the server and then the client saw it, while {@code ForceSendProbe} watches. */
    private static final ConcurrentLinkedQueue<Seen> FORCE_SENDS = new ConcurrentLinkedQueue<>();

    private static volatile int switchTick;
    /** Whether this test reads {@code ForceSendProbe}: other classes in the JVM poll it themselves. */
    private static volatile boolean probing;

    static {
        ClientTickEvents.END_CLIENT_TICK.register(OnFootForceSendCases::probeClient);
    }

    /**
     * The most force-send lines one class may excuse as vanilla's stale-move race. Observed maximum: 2 (#1331: 0 to 2
     * in 12 runs of the whole check, and 1 in each of the 4 failing runs before it). Vanilla allows one line in 200
     * ticks. The whole check was capped at 4 a run; split in two classes it is 2 each (#2283), so a run still excuses
     * at most 4.
     */
    private static final int MAX_EXCUSED = 2;

    /** Vanilla sends nothing in the first 200 ticks of a connection. */
    private static final int SILENT_TICKS = 260;

    /** The blocks of the bore's floor, each in a column of its own: {@code dx, dz} from the bore's centre. */
    record Patch(int dx, int dz, Block block) {}

    static final List<Patch> PATCHES = List.of(
            new Patch(-1, -1, SlagBrick.BLOCK),
            new Patch(0, -1, LayerBlocks.BREACH_CRUST),
            new Patch(1, -1, LayerBlocks.GRAINED_CRUST),
            new Patch(-1, 1, LayerBlocks.COLUMNAR_BASALT),
            new Patch(1, 1, LayerBlocks.PACKED_SHALE_RUBBLE),
            new Patch(0, 0, Blocks.STONE));

    /** What the class measures, from the player on foot on the bore's floor; it ends each of its own steps. */
    abstract void measure(ClientGameTestContext context, TestServerContext server, int floor, Steps steps);

    /** What each concrete class's {@code runTest} runs after {@code ClientTestLog.start(this)}. */
    final void runCheck(ClientGameTestContext context) {
        log = LoggerFactory.getLogger(getClass().getSimpleName());
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            ClientChecks.withRenderDistance(context, RENDER_DISTANCE, () -> {
                try {
                    count(context, singleplayer.getServer());
                } finally {
                    TickWatch.stop();
                    probing = false;
                    ForceSendProbe.watch(false);
                    FORCE_SENDS.clear();
                }
            });
        }
    }

    private void count(ClientGameTestContext context, TestServerContext server) {
        int start = ForceSends.total();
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
                () -> server.computeOnServer(s -> loaded(s.overworld())),
                () -> "not loaded");
        server.runOnServer(s -> carve(s.overworld(), floor));
        BlockPos top = new BlockPos(X, floor + DROP, X);
        ClientWait.until(
                context,
                "the client holding the bore",
                client -> client.level != null
                        && client.level.getBlockState(top).isAir()
                        && client.level.getBlockState(top.atY(floor - 1)).is(Blocks.STONE));
        ClientWait.chunksAround(context, X, X, RENDER_DISTANCE * SectionPos.SECTION_SIZE);
        ClientWait.lightSettled(context, server, 1, X, X, ROOM_RADIUS);
        ClientWait.arrived(context, server);
        TickWatch.awaitCalm(context, server);
        // Vanilla logs at most one line in 200 ticks per player, so a setup line's cooldown would hide a measured line.
        int setup = 0;
        while (ForceSends.total() - start > setup) {
            setup = ForceSends.total() - start;
            context.waitTicks(LINE_COOLDOWN_TICKS); // tick-wait: a setup line's cooldown would hide a measured line
            TickWatch.awaitCalm(context, server);
        }
        switchTick = server.computeOnServer(s -> {
            player(s).setGameMode(GameType.SURVIVAL);
            return s.getTickCount();
        });
        int before = ForceSends.total();
        int flightBefore = ForceSends.flightTicks();
        TickWatch.start();
        ForceSendProbe.watch(true);
        probing = true;
        log.info("Counting force-send lines from here; {} in the setup", setup);
        Steps steps = new Steps(before);
        ClientWait.until(
                context,
                "the player on foot on the bore's floor",
                client -> client.player != null && client.player.onGround());
        steps.end("on foot");

        measure(context, server, floor, steps);
        int total = ForceSends.total() - before;
        log.info("Force-send lines and slowest server tick per step: {}", steps);
        List<Seen> seen = List.copyOf(FORCE_SENDS);
        List<String> excused = steps.excused();
        log.info("Excused force-send lines, server-supported: {}", excused.size());
        for (String line : excused) {
            log.info("Excused: {}", line);
        }
        int flew = ForceSends.flightTicks() - flightBefore;
        require(
                flew == 0,
                "the player flew for " + flew
                        + " ticks, and a flight's landing logs the line (#1343); keep the player on foot"
                        + " (a double-tapped jump starts creative flight), see tests.md");
        long unsupported = seen.stream().filter(line -> !line.serverSupported()).count();
        require(
                total == seen.size() && unsupported == 0 && excused.size() <= MAX_EXCUSED,
                total + " force-send lines, " + seen.size() + " seen by the probe, " + unsupported
                        + " over no server block, " + excused.size() + " excused (at most " + MAX_EXCUSED + "; " + steps
                        + "; " + seen
                        + ") for a real client on foot in a carved bore, and " + setup + " in the setup");

        Patch stone = PATCHES.getLast();
        // Off the stone first: a player standing on it when it goes could log the line from standing, not from landing.
        Patch other = PATCHES.getFirst();
        dropOnto(context, server, floor, other);
        // tick-wait: this drop, or a step before it, may have logged a line, whose cooldown would hide the control's
        context.waitTicks(LINE_COOLDOWN_TICKS);
        ClientWait.until(
                context,
                "the player standing off the stone patch",
                client -> client.player != null
                        && client.player.onGround()
                        && client.player.getY() < floor + 2
                        && Math.abs(client.player.getX() - (X + other.dx() + 0.5)) < 0.5
                        && Math.abs(client.player.getZ() - (X + other.dz() + 0.5)) < 0.5);
        server.runOnServer(s -> s.overworld()
                .setBlock(
                        new BlockPos(X + stone.dx(), floor - 1, X + stone.dz()),
                        Blocks.AIR.defaultBlockState(),
                        Block.UPDATE_INVISIBLE));
        int beforeControl = ForceSends.total();
        FORCE_SENDS.clear();
        dropOnto(context, server, floor, stone);
        int setupLines = setup;
        ClientWait.until(
                context,
                "a force-send line for a client landing on a block the server removed unseen",
                () -> ForceSends.total() > beforeControl,
                () -> "no line; " + setupLines + " in the setup");
        ClientWait.until(
                context,
                "the probe finding no server block under the landing on the removed block",
                () -> FORCE_SENDS.stream().anyMatch(line -> !line.serverSupported()),
                () -> "seen: " + FORCE_SENDS);
    }

    /**
     * A stone bed with a 3 by 3 bore over it, whose floor holds each of {@link #PATCHES}, and a room round its mouth.
     */
    private static void carve(ServerLevel level, int floor) {
        RoomCarver.carve(level, X - 3, X + 3, floor - 1, floor - 1, X - 3, X + 3, Blocks.STONE);
        RoomCarver.carve(level, X - 1, X + 1, floor, floor + DROP + 2, X - 1, X + 1, Blocks.AIR);
        for (Patch patch : PATCHES) {
            level.setBlock(
                    new BlockPos(X + patch.dx(), floor - 1, X + patch.dz()),
                    patch.block().defaultBlockState(),
                    Block.UPDATE_ALL);
        }
    }

    static void dropOnto(ClientGameTestContext context, TestServerContext server, int floor, Patch patch) {
        server.runOnServer(s -> {
            ServerPlayer player = player(s);
            player.setHealth(player.getMaxHealth());
            // arrived-ok: a block or two across the bore's floor, which the player already stands on
            player.teleportTo(
                    s.overworld(), X + patch.dx() + 0.5, floor + DROP, X + patch.dz() + 0.5, Set.of(), 0, 0, true);
        });
        ClientWait.until(
                context,
                "the player landing on " + patch.block(),
                client -> client.player != null && client.player.onGround() && client.player.getY() < floor + 2,
                client -> "client player at " + (client.player == null ? "none" : client.player.position()));
    }

    /**
     * A force-send line as the probe saw it.
     *
     * @param serverSupported the server's own blocks hold up the box the packet lands the player in: vanilla's
     *     stale-move race, excused. Otherwise the client stands on a block the server lacks.
     */
    private record Seen(String text, boolean serverSupported) {
        @Override
        public String toString() {
            return (serverSupported ? "server-supported: " : "UNSUPPORTED: ") + text;
        }
    }

    /** Adds the client's blocks, read this tick, to each force-send the server recorded. */
    private static void probeClient(Minecraft client) {
        if (!probing) {
            return;
        }
        ForceSendProbe.Shot shot;
        while ((shot = ForceSendProbe.poll()) != null) {
            List<String> clientBlocks = new ArrayList<>();
            if (client.level != null) {
                for (BlockPos pos : shot.positions()) {
                    clientBlocks.add(ForceSendProbe.describe(client.level, pos));
                }
            }
            // The client's blocks are read after vanilla sent its correction, so they are evidence, never the verdict.
            String text = "force-send at tick " + shot.tick() + " (" + (shot.tick() - switchTick)
                    + " after the switch to survival): moves " + shot.moves() + ", landing box " + shot.box()
                    + "; server " + shot.serverBlocks() + "; client after " + clientBlocks + ", client player at "
                    + (client.player == null
                            ? "none"
                            : client.player.position() + " onGround " + client.player.onGround());
            Seen seen = new Seen(text, shot.serverSupported());
            log.info("{}", seen);
            FORCE_SENDS.add(seen);
        }
    }

    /**
     * The lines of each step, with the server's slowest tick and longest gap between ticks in it, so a failure says
     * where the line came and whether the server lagged then.
     */
    static final class Steps {
        private final StringBuilder record = new StringBuilder();
        private final List<String> excused = new ArrayList<>();
        private int mark;
        private int seenMark;

        Steps(int from) {
            mark = from;
        }

        void end(String name) {
            int now = ForceSends.total();
            record.append(record.isEmpty() ? "" : ", ")
                    .append(name)
                    .append(' ')
                    .append(now - mark)
                    .append(" (")
                    .append(TickWatch.step())
                    .append(')');
            mark = now;
            List<Seen> seen = List.copyOf(FORCE_SENDS);
            for (Seen line : seen.subList(seenMark, seen.size())) {
                if (line.serverSupported()) {
                    excused.add("step " + name + ": " + line);
                }
            }
            seenMark = seen.size();
        }

        /** Each server-supported line, with the step it was seen by the end of. */
        List<String> excused() {
            return List.copyOf(excused);
        }

        @Override
        public String toString() {
            return record.toString();
        }
    }

    static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    /** Whether the server holds every chunk the bore and the room round its mouth touch. */
    private static boolean loaded(ServerLevel level) {
        for (int cx = (X - ROOM_RADIUS) >> 4; cx <= (X + ROOM_RADIUS) >> 4; cx++) {
            for (int cz = (X - ROOM_RADIUS) >> 4; cz <= (X + ROOM_RADIUS) >> 4; cz++) {
                if (level.getChunkSource().getChunkNow(cx, cz) == null) {
                    return false;
                }
            }
        }
        return true;
    }
}
