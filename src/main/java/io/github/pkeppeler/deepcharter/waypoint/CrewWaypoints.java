package io.github.pkeppeler.deepcharter.waypoint;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterEvents;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.explored.MapFeatures;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Shares a player's waypoints with their charter (#2290, ADR 0237). Sharing one needs no part, seeing the others' does:
 * a player sees them aboard a pod with the crew map, and goes on seeing them on foot until they board a pod without it
 * or log out. What is sent is checked every {@link #CHECK_TICKS} and goes out when it differs from what the client has.
 * Never throws: unreadable records share nothing.
 */
final class CrewWaypoints {
    private static final int CHECK_TICKS = 10;

    /** What each online player's client holds; no entry is {@link CrewWaypointsPayload#NONE}. Server thread only. */
    private static final Map<UUID, CrewWaypointsPayload> SENT = new HashMap<>();

    /** The players online whose last pod had the crew map. */
    private static final Set<UUID> SEEING = new HashSet<>();

    private CrewWaypoints() {}

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(CrewWaypointsPayload.TYPE, CrewWaypointsPayload.CODEC);
        CharterEvents.LEFT.register((server, charter, player) ->
                SharedWaypoints.readable(server).ifPresent(shared -> shared.leave(charter.id(), player)));
        ServerPlayConnectionEvents.JOIN.register(
                (handler, sender, server) -> forget(handler.getPlayer().getUUID()));
        ServerPlayerEvents.LEAVE.register(player -> forget(player.getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            SENT.clear();
            SEEING.clear();
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % CHECK_TICKS == 0) {
                server.getPlayerList().getPlayers().forEach(CrewWaypoints::tell);
            }
        });
    }

    private static void forget(UUID player) {
        SENT.remove(player);
        SEEING.remove(player);
    }

    private static boolean sees(ServerPlayer player) {
        if (player.getVehicle() instanceof PodEntity pod) {
            if (MapFeatures.of(pod).crew()) {
                SEEING.add(player.getUUID());
            } else {
                SEEING.remove(player.getUUID());
            }
        }
        return SEEING.contains(player.getUUID());
    }

    /** Sends {@code player} what differs from what they hold. */
    static void tell(ServerPlayer player) {
        // A client that has not announced the channel yet is asked again at the next check.
        if (!ServerPlayNetworking.canSend(player, CrewWaypointsPayload.TYPE)) {
            return;
        }
        CrewWaypointsPayload now = payload(player);
        if (!now.equals(SENT.getOrDefault(player.getUUID(), CrewWaypointsPayload.NONE))) {
            SENT.put(player.getUUID(), now);
            ServerPlayNetworking.send(player, now);
        }
    }

    private static CrewWaypointsPayload payload(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        UUID id = player.getUUID();
        boolean sees = sees(player);
        return Charters.readableCharterOf(server, id)
                .flatMap(charter -> SharedWaypoints.readable(server).map(data -> data.of(charter.id())))
                .map(shared -> new CrewWaypointsPayload(
                        shared.stream()
                                .filter(one -> one.owner().equals(id))
                                .map(one -> one.waypoint().id())
                                // A record may hold more than there can be, and the payload's codec refuses that.
                                .limit(WaypointState.MOST)
                                .toList(),
                        sees ? others(server, id, shared) : List.of()))
                .orElse(CrewWaypointsPayload.NONE);
    }

    private static List<CrewWaypointsPayload.Shared> others(
            MinecraftServer server, UUID viewer, List<SharedWaypoints.Shared> shared) {
        return shared.stream()
                .filter(one -> !one.owner().equals(viewer))
                .map(one -> new CrewWaypointsPayload.Shared(
                        Charters.displayName(server, one.owner()),
                        one.waypoint()
                                .numbered(one.number())
                                .shown(!one.hiddenBy().contains(viewer))))
                .toList();
    }

    /** Shares {@code player}'s waypoint {@code id} with their charter, or takes it back. */
    static void share(ServerPlayer player, int id, boolean share) {
        withShared(player, (shared, charter) -> {
            if (share) {
                Waypoints.of(player)
                        .find(id)
                        .ifPresent(waypoint -> shared.share(charter.id(), player.getUUID(), waypoint));
            } else {
                shared.unshare(charter.id(), player.getUUID(), id);
            }
        });
    }

    /** {@code player} has renamed, marked anew or removed their waypoint {@code id}: the crew's copy follows. */
    static void follow(ServerPlayer player, int id) {
        withShared(
                player,
                (shared, charter) -> Waypoints.of(player)
                        .find(id)
                        .ifPresentOrElse(
                                waypoint -> shared.follow(charter.id(), player.getUUID(), waypoint),
                                () -> shared.unshare(charter.id(), player.getUUID(), id)));
    }

    /** Hides the crew's waypoint {@code number} from {@code player} alone, or shows it to them again. */
    static void show(ServerPlayer player, int number, boolean show) {
        withShared(player, (shared, charter) -> shared.hide(charter.id(), number, player.getUUID(), !show));
    }

    /** The crew's waypoint {@code number}, while {@code player} is shown it. */
    static Optional<Waypoint> find(ServerPlayer player, int number) {
        return payload(player).crew().stream()
                .map(CrewWaypointsPayload.Shared::waypoint)
                .filter(waypoint -> waypoint.id() == number)
                .findFirst();
    }

    @FunctionalInterface
    private interface Change {
        void apply(SharedWaypoints shared, Charter charter);
    }

    private static void withShared(ServerPlayer player, Change change) {
        MinecraftServer server = player.level().getServer();
        SharedWaypoints.readable(server)
                .ifPresent(shared -> Charters.readableCharterOf(server, player.getUUID())
                        .ifPresent(charter -> change.apply(shared, charter)));
        tell(player);
    }
}
