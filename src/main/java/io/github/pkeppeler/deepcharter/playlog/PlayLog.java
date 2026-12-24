package io.github.pkeppeler.deepcharter.playlog;

import com.google.gson.JsonObject;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterEvents;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.handbook.HandbookTriggers;
import io.github.pkeppeler.deepcharter.hangar.HangarEvents;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.market.MarketEvents;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.pad.PadEvents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.repair.RepairEvents;
import io.github.pkeppeler.deepcharter.terminal.TerminalEvents;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeEvents;
import io.github.pkeppeler.deepcharter.wreck.WreckEvents;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.storage.LevelResource;
import org.jspecify.annotations.Nullable;

/**
 * Writes the play log (#2317, ADR 0231). This class hears the events of the features that own each deed and hands each
 * to {@link Dives}, {@link Losses}, {@link Purchases} or {@link Sessions}, and once each {@link
 * PlayLogTuning#pollTicks} it has the dives, the losses and the sessions looked at again. Nothing runs for a block
 * or for an entity on a tick.
 *
 * <p>Every callback is on a gameplay path, so none of them throws.
 */
public final class PlayLog {
    /** The version each line carries. */
    public static final int LINE_VERSION = 1;

    static final String FILE_NAME = "deepcharter-playlog.jsonl";

    /** After every other end-of-tick listener, so that what one of them charges is written before anything else is. */
    private static final Identifier LAST = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "play_log");

    private static final Set<String> FAILED = new HashSet<>();

    private static @Nullable PlayLogFile file;

    private PlayLog() {}

    static void init() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            Purchases.forget();
            FAILED.clear();
            file = new PlayLogFile(path(server), PlayLogTuning.DEFAULT.maxBytes());
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(PlayLog::stopping);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            Purchases.forget();
            file = null;
        });
        ServerPlayConnectionEvents.JOIN.register(
                (handler, sender, server) -> guard("join", () -> Sessions.join(server, handler.getPlayer())));
        // Fabric does not promise the server thread here.
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                server.execute(() -> guard("leave", () -> Sessions.leave(server, handler.getPlayer()))));
        ServerTickEvents.END_SERVER_TICK.addPhaseOrdering(Event.DEFAULT_PHASE, LAST);
        ServerTickEvents.END_SERVER_TICK.register(
                LAST,
                server -> guard("tick", () -> {
                    Purchases.unclaimed(server);
                    if (server.getTickCount() % PlayLogTuning.DEFAULT.pollTicks() == 0) {
                        poll(server);
                    }
                }));
        dives();
        losses();
        purchases();
    }

    /** The server is stopping: writes the line of each session still running. The server does this itself. */
    // test-seam: a test cannot stop the server it runs on
    public static void stopping(MinecraftServer server) {
        guard("stop", () -> {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                Sessions.leave(server, player);
            }
        });
    }

    private static void dives() {
        PodEvents.HULL_LOST.register((pod, cause, amount) -> guard("hull", () -> Dives.hullLost(pod, cause, amount)));
        MarketEvents.SELLING.register((server, pods) -> guard("sale", () -> Dives.selling(server, pods)));
        MarketEvents.TAKEN.register(
                (server, pods, way, paid) -> guard("taken", () -> Dives.taken(server, pods, way, paid)));
        RepairEvents.TELEPORTED.register((server, pod) -> guard("teleport", () -> Dives.teleported(server, pod)));
    }

    private static void losses() {
        PodEvents.HULL_DEPLETED.register(pod -> guard("tug", () -> {
            // A tug leaves no wreck: it is lost here.
            if (pod.chassis().isTug()) {
                Losses.lost(pod);
            }
        }));
        WreckEvents.WRECKED.register(pod -> guard("wreck", () -> Losses.lost(pod)));
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> guard("unload", () -> {
            if (entity instanceof PodEntity pod && pod.getRemovalReason() == Entity.RemovalReason.DISCARDED) {
                Losses.scrapped(level.getServer(), pod.getUUID());
            }
        }));
        HangarEvents.RESTORED.register((server, player, pod) -> guard(
                "restore",
                () -> Losses.recovered(
                        server,
                        pod.getUUID(),
                        PlayLogData.Outcome.RESTORED,
                        HangarTuning.DEFAULT.restoreCost(pod.chassis()).money())));
    }

    private static void purchases() {
        CharterEvents.ACCOUNT_CHANGED.register(
                (server, charter, delta) -> guard("account", () -> Purchases.accountChanged(delta, charter.account())));
        UpgradeEvents.BOUGHT.register(
                (server, player, pod, track, tier) -> guard("part", () -> Purchases.part(track, tier)));
        PadEvents.BILLED.register((server, presser, charter, fare) ->
                guard("fare", () -> Purchases.padFare(server, presser, charter, fare)));
        TerminalEvents.ACTED.register((server, type, player, action) -> {
            guard("action", () -> Purchases.acted(server, type, player, action));
        });
    }

    /** The log of the running world. */
    public static Path path(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve(FILE_NAME);
    }

    /** One look at the losses, the dives still out and who is piloting. The server does this itself. */
    // test-seam: a test plays a dive on one tick, with its own saved data, and looks when it has moved the pod
    public static void poll(MinecraftServer server) {
        Optional<PlayLogData.State> read = state(server);
        if (read.isEmpty()) {
            return;
        }
        PlayLogData.State state = read.get();
        // One failure is logged and the others are still looked at.
        for (PlayLogData.Loss loss : List.copyOf(state.losses.values())) {
            guard("tow", () -> Losses.towedHome(server, state, loss));
        }
        for (PlayLogData.Dive dive : List.copyOf(state.dives.values())) {
            guard("dive", () -> Dives.look(server, state, dive));
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            guard("start", () -> Dives.start(server, state, player));
            guard("session", () -> Sessions.look(server, state, player));
        }
    }

    static Optional<PlayLogData.State> state(MinecraftServer server) {
        return PlayLogData.get(server).readable();
    }

    /** The player's number, from 1 in the order they joined. */
    static int number(MinecraftServer server, PlayLogData.State state, UUID player) {
        if (!state.players.contains(player)) {
            state.players.add(player);
            PlayLogData.get(server).changed();
        }
        return state.players.indexOf(player) + 1;
    }

    /** The start of every line. */
    static JsonObject line(String type) {
        JsonObject line = new JsonObject();
        line.addProperty("v", LINE_VERSION);
        line.addProperty("type", type);
        return line;
    }

    /** The start of a line about one player: {@code played} is their play time when what it tells of happened. */
    static JsonObject line(String type, int player, long played) {
        JsonObject line = line(type);
        line.addProperty("player", player);
        line.addProperty("minutes", minutesOf(played));
        return line;
    }

    static void write(JsonObject line) {
        if (file != null) {
            file.append(line.toString());
        }
    }

    /** The pod of {@code id} where it is loaded. */
    static Optional<PodEntity> find(MinecraftServer server, UUID id) {
        for (ServerLevel level : server.getAllLevels()) {
            // entity-query: a miss is harmless: the dive or the loss stays in the saved data for the next look
            if (level.getEntity(id) instanceof PodEntity pod) {
                return Optional.of(pod);
            }
        }
        return Optional.empty();
    }

    /** In the colony, or in an outpost's hall. */
    static boolean home(MinecraftServer server, PodEntity pod) {
        if (Colony.placed(server)
                .filter(colony -> HandbookTriggers.inColony(pod, colony))
                .isPresent()) {
            return true;
        }
        OutpostData outposts = OutpostData.get(server);
        return outposts.isReadable()
                && outposts.all().stream()
                        .anyMatch(outpost -> outpost.dimension() == pod.level().dimension()
                                && outpost.contains(pod.blockPosition()));
    }

    /** The zone {@code entity} is in, empty outside every zone. */
    static String zone(Entity entity) {
        return Zones.of(entity.level(), entity.getBlockY())
                .map(found -> found.id().getPath())
                .orElse("");
    }

    static long playTime(ServerPlayer player) {
        return player.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME));
    }

    static double minutesOf(long ticks) {
        return Math.round(ticks / 120.0) / 10.0;
    }

    static double tenths(float value) {
        return Math.round(value * 10.0) / 10.0;
    }

    /** Runs {@code body}; a failure is logged once for each {@code what} and goes no further. */
    private static void guard(String what, Runnable body) {
        try {
            body.run();
        } catch (RuntimeException e) {
            if (FAILED.add(what)) {
                DeepCharter.LOGGER.error("Play log: {} failed; the game is unaffected", what, e);
            }
        }
    }
}
