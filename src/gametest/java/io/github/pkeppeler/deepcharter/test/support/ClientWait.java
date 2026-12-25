package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.layer.LightSync;
import io.github.pkeppeler.deepcharter.test.mixin.ChunkMapAccess;
import io.github.pkeppeler.deepcharter.test.mixin.TicketStorageAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.Ticket;
import net.minecraft.util.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.TicketStorage;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Waits in a client GameTest for a value the server syncs, or for any other state the test awaits. The wait is on the wall clock, not on ticks: the client and
 * server tick unthrottled, so a tick budget runs out faster the more the Mac is loaded. Pod parts, hull and cargo reach
 * the client in separate packets, so seeing one of them does not mean the others have arrived.
 */
public final class ClientWait {
    private ClientWait() {}

    /**
     * How long a wait with no time of its own lasts: {@link FarChunks#WAIT_SECONDS}, or less where the environment says so. The
     * weekly evidence run shortens it (tools/evidence_weekly.py), so a broken scenario names its error inside one CI job.
     */
    private static final int SECONDS = Integer.parseInt(
            System.getenv().getOrDefault("DEEPCHARTER_CLIENT_WAIT_SECONDS", String.valueOf(FarChunks.WAIT_SECONDS)));

    /**
     * Waits until {@code synced} holds on the client, for up to {@link FarChunks#WAIT_SECONDS}.
     *
     * @param what names the awaited state in the failure message
     * @param actual describes what the client has, read on the client; it goes in the failure message
     * @throws AssertionError if the deadline passes first
     */
    public static void until(
            ClientGameTestContext context,
            String what,
            Predicate<Minecraft> synced,
            Function<Minecraft, String> actual) {
        until(context, what, () -> context.computeOnClient(synced::test), () -> context.computeOnClient(actual::apply));
    }

    /**
     * Like {@link #until(ClientGameTestContext, String, Predicate, Function)}, with the client's level, player, vehicle and screen
     * as the failure's description. For a wait whose condition says it all.
     */
    public static void until(ClientGameTestContext context, String what, Predicate<Minecraft> synced) {
        until(context, what, synced, ClientWait::describe);
    }

    /** Waits until the client shows a {@code screen}, for up to {@link FarChunks#WAIT_SECONDS}. The wall-clock {@code waitForScreen}. */
    public static void screen(ClientGameTestContext context, Class<? extends Screen> screen) {
        until(context, "the " + screen.getSimpleName() + " screen", client -> screen.isInstance(client.gui.screen()));
    }

    /**
     * Waits until {@code condition} holds, for up to {@link FarChunks#WAIT_SECONDS}. The condition runs on the test thread, so it may
     * read server state through {@code computeOnServer}, which a {@link Predicate} on the client thread may not.
     */
    public static void until(
            ClientGameTestContext context, String what, BooleanSupplier condition, Supplier<String> actual) {
        until(context, what, SECONDS, condition, actual);
    }

    /**
     * As {@link #until(ClientGameTestContext, String, BooleanSupplier, Supplier)}, for up to {@code seconds}: for a wait late in a class
     * that must fail, named, before the class's own limit ({@link ClientTestWatchdog}) halts the run.
     */
    public static void until(
            ClientGameTestContext context,
            String what,
            int seconds,
            BooleanSupplier condition,
            Supplier<String> actual) {
        FarChunks.Deadline deadline = FarChunks.deadline(seconds);
        while (!condition.getAsBoolean()) {
            if (deadline.expired()) {
                throw new AssertionError("Timed out after " + seconds + " s waiting for " + what + "; it had "
                        + actual.get() + "; LightSync holds: " + LightSync.heldChunks());
            }
            try {
                Thread.sleep(FarChunks.POLL_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while waiting for " + what, e);
            }
            context.waitTicks(1);
        }
    }

    /**
     * Waits until the world is drawn round the player: no screen open, the player's own section compiled and visible,
     * then every queued section rendered. Call it before a picture, or before reading what the level draws:
     * {@code hasRenderedAllSections} alone is true before anything is queued (#2341).
     */
    public static void worldDrawn(ClientGameTestContext context) {
        until(
                context,
                "the world round the player drawn",
                client -> client.gui.screen() == null && isWorldDrawn(client),
                client -> "own section compiled and visible: " + ownSectionDrawn(client) + ", all sections rendered: "
                        + client.levelRenderer.hasRenderedAllSections() + ", " + describe(client));
    }

    /**
     * What {@link #worldDrawn} waits for, less the screen: for a poll that waits for other things too. The client needs
     * a player. It proves the first draw, not a redraw after a light resend.
     */
    public static boolean isWorldDrawn(Minecraft client) {
        return ownSectionDrawn(client) && client.levelRenderer.hasRenderedAllSections();
    }

    private static boolean ownSectionDrawn(Minecraft client) {
        return client.levelRenderer.isSectionCompiledAndVisible(
                ClientSession.player(client).blockPosition(),
                Util.toMillis(client.options.chunkSectionFadeInTime().get()));
    }

    /**
     * Waits until the client holds every chunk the square of {@code radius} blocks round {@code (x, z)} touches. Call it before seating players at a
     * spot just built: the server tracks an entity for a player only after sending that entity's chunk, so a chunk still queued makes the other
     * rider vanish from the client for a tick.
     */
    public static void chunksAround(ClientGameTestContext context, int x, int z, int radius) {
        int minX = SectionPos.blockToSectionCoord(x - radius);
        int maxX = SectionPos.blockToSectionCoord(x + radius);
        int minZ = SectionPos.blockToSectionCoord(z - radius);
        int maxZ = SectionPos.blockToSectionCoord(z + radius);
        until(
                context,
                "the chunks " + minX + "," + minZ + " to " + maxX + "," + maxZ + " on the client",
                client -> missingChunks(client, minX, maxX, minZ, maxZ).isEmpty(),
                client -> "chunks missing: " + missingChunks(client, minX, maxX, minZ, maxZ) + ", " + describe(client));
    }

    /**
     * Waits until the server has settled the light of the chunks round the square of {@code radius} at ({@code x},
     * {@code z}) in {@code layer}. Call it after a carve, before a pod with a pilot moves in: a pod dropped while a
     * chunk send is queued stays off its pilot's client until the send lands (#1249, #1303, ADR 0092).
     */
    public static void lightSettled(
            ClientGameTestContext context, TestServerContext server, int layer, int x, int z, int radius) {
        int minX = SectionPos.blockToSectionCoord(x - radius) - 1;
        int maxX = SectionPos.blockToSectionCoord(x + radius) + 1;
        int minZ = SectionPos.blockToSectionCoord(z - radius) - 1;
        int maxZ = SectionPos.blockToSectionCoord(z + radius) + 1;
        until(
                context,
                "the light of the chunks " + minX + "," + minZ + " to " + maxX + "," + maxZ
                        + " to settle on the server",
                () -> server.computeOnServer(
                        srv -> unsettledChunks(TestLayers.level(srv, layer), minX, maxX, minZ, maxZ)
                                .isEmpty()),
                () -> "unsettled chunks "
                        + server.computeOnServer(
                                srv -> unsettledChunks(TestLayers.level(srv, layer), minX, maxX, minZ, maxZ)));
    }

    /**
     * Call between a far teleport and seating a pod (#1345): the chunk must hold the player's own ticket, and the
     * client must have it, first. The player is this client's own, found by its UUID: on a server with a mock the
     * first in the player list can be the mock, whose chunk is not the one the client needs (#1402).
     */
    public static void arrived(ClientGameTestContext context, TestServerContext server) {
        UUID self =
                context.computeOnClient(client -> ClientSession.player(client).getUUID());
        until(
                context,
                "the player's chunk to tick entities on the server",
                () -> server.computeOnServer(srv -> arrivalIn(player(srv, self)) == null),
                () -> server.computeOnServer(srv -> String.valueOf(arrivalIn(player(srv, self)))));
        BlockPos at = server.computeOnServer(srv -> player(srv, self).blockPosition());
        chunksAround(context, at.getX(), at.getZ(), 0);
    }

    /**
     * Waits until the chunk holding {@code pos} in {@code level} ticks entities. Call it before adding an entity that a
     * later block looks up by id, when the entity is not in the player's own chunk, which {@link #arrived} covers. An
     * entity added before the entity manager has applied FULL to its chunk is in a hidden section, and the lookup finds
     * nothing (#2134); that status trails the ticket level by an async promotion. Entity ticking implies it applied.
     */
    public static void entityTicking(
            ClientGameTestContext context,
            TestServerContext server,
            Function<MinecraftServer, ServerLevel> level,
            BlockPos pos) {
        until(
                context,
                "the chunk at " + pos.toShortString() + " to tick entities on the server",
                () -> server.computeOnServer(srv -> level.apply(srv).isPositionEntityTicking(pos)),
                () -> server.computeOnServer(srv -> chunkState(level.apply(srv), ChunkPos.containing(pos))));
    }

    /**
     * {@link #entityTicking} for the overworld chunk of each spot. Call it after {@link #arrived} for pods that go
     * where the mock stands, a chunk the real player's arrival does not cover.
     */
    public static void overworldEntityTicking(ClientGameTestContext context, TestServerContext server, Vec3... spots) {
        for (Vec3 spot : spots) {
            entityTicking(context, server, MinecraftServer::overworld, BlockPos.containing(spot));
        }
    }

    /**
     * The chunk's state on the server, for a failure message: its ticket level and the full status that level asks for,
     * whether the entity manager has made it entity-ticking and loaded its entities, and its own tickets. The full
     * status is the target, not what the entity manager has applied: that waits for the chunk's async promotion.
     */
    private static String chunkState(ServerLevel level, ChunkPos chunk) {
        ChunkHolder holder = ((ChunkMapAccess) level.getChunkSource().chunkMap).deepcharter$visibleHolder(chunk.pack());
        List<Ticket> tickets = ((TicketStorageAccess) level.getDataStorage().computeIfAbsent(TicketStorage.TYPE))
                .deepcharter$tickets()
                .get(chunk.pack());
        return "chunk " + chunk + ": "
                + (holder == null
                        ? "no holder"
                        : "ticket level " + holder.getTicketLevel() + " (wants " + holder.getFullStatus() + ")")
                + ", entity-ticking " + level.isPositionEntityTicking(chunk.getWorldPosition())
                + ", entities loaded " + level.areEntitiesLoaded(chunk.pack())
                + ", tickets " + (tickets == null ? "none" : tickets);
    }

    private static ServerPlayer player(MinecraftServer server, UUID id) {
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (player == null) {
            throw new AssertionError("no player " + id + " on the server");
        }
        return player;
    }

    /** What the server still owes the player's arrival, or null once the chunk ticks entities and is not queued. */
    private static @Nullable String arrivalIn(ServerPlayer player) {
        ChunkPos chunk = player.chunkPosition();
        if (!player.level().isPositionEntityTicking(player.blockPosition())) {
            return "chunk " + chunk + " does not tick entities yet";
        }
        if (player.connection.chunkSender.isPending(chunk.pack())) {
            return "chunk " + chunk + " is still queued to send";
        }
        return null;
    }

    private static List<ChunkPos> unsettledChunks(ServerLevel level, int minX, int maxX, int minZ, int maxZ) {
        List<ChunkPos> unsettled = new ArrayList<>();
        for (int chunkX = minX; chunkX <= maxX; chunkX++) {
            for (int chunkZ = minZ; chunkZ <= maxZ; chunkZ++) {
                ChunkPos pos = new ChunkPos(chunkX, chunkZ);
                boolean queued = false;
                for (ServerPlayer player : level.players()) {
                    queued |= player.connection.chunkSender.isPending(pos.pack());
                }
                if (queued || LightSync.watching(level, pos)) {
                    unsettled.add(pos);
                }
            }
        }
        return unsettled;
    }

    private static List<ChunkPos> missingChunks(Minecraft client, int minX, int maxX, int minZ, int maxZ) {
        List<ChunkPos> missing = new ArrayList<>();
        for (int chunkX = minX; chunkX <= maxX; chunkX++) {
            for (int chunkZ = minZ; chunkZ <= maxZ; chunkZ++) {
                if (client.level == null || !client.level.getChunkSource().hasChunk(chunkX, chunkZ)) {
                    missing.add(new ChunkPos(chunkX, chunkZ));
                }
            }
        }
        return missing;
    }

    /** What the client is showing, for a failure message: the level, whether it has a player, what the player rides, and the open screen. */
    public static String describe(Minecraft client) {
        String level = client.level == null
                ? "no level"
                : client.level.dimension().identifier().toString();
        String player = client.player == null
                ? "no player"
                : "a player at " + client.player.blockPosition().toShortString() + " in "
                        + (client.gameMode == null ? "no game mode" : client.gameMode.getPlayerMode());
        String vehicle = client.player == null || client.player.getVehicle() == null
                ? "no vehicle"
                : client.player.getVehicle().getType().toString();
        String screen = client.gui.screen() == null
                ? "no screen"
                : client.gui.screen().getClass().getSimpleName();
        return level + ", " + player + ", " + vehicle + ", " + screen;
    }
}
