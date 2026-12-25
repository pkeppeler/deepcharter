package io.github.pkeppeler.deepcharter.waypoint;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.explored.MapFeatures;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Add;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Change;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Follow;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Keep;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Remove;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Request;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Share;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Show;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.ShowCrews;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * Each player's own waypoints (#2289, ADR 0224): kept on the player through a death, a change of pod and a logout, and
 * sent to that player alone. The names are the player's private words: no log line of the mod holds one.
 *
 * <p>They come with Map memory. Being aboard a pod that has it once opens them for good: a player who lost that pod has
 * the most use for a mark where it lies. Unreadable saved data is kept as it is; its owner has no waypoints meanwhile.
 */
public final class Waypoints {
    private static final int CHECK_TICKS = 10;

    /** As far as the world goes, in blocks east or south. */
    private static final int WORLD_EDGE = Level.MAX_LEVEL_SIZE;

    private Waypoints() {}

    static void register() {
        WaypointState.register();
        PayloadTypeRegistry.serverboundPlay().register(WaypointRequestPayload.TYPE, WaypointRequestPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(
                WaypointRequestPayload.TYPE, (payload, context) -> handle(context.player(), payload.request()));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % CHECK_TICKS == 0) {
                server.getPlayerList().getPlayers().forEach(Waypoints::unlockAboard);
            }
        });
    }

    /** {@code player}'s waypoints, on either side; none when they cannot be read. Never throws. */
    public static WaypointState of(Player player) {
        return Versioned.readable(player, WaypointState.TYPE).orElse(WaypointState.NONE);
    }

    /** Whether {@code player} sits in a pod with Map memory, which opens waypoints to them; on either side. */
    public static boolean isAboardWithMapMemory(Player player) {
        return player.getVehicle() instanceof PodEntity pod
                && MapFeatures.of(pod).memory();
    }

    /** Opens them to a player aboard a pod with Map memory, and says so the first time. */
    private static void unlockAboard(ServerPlayer player) {
        if (isAboardWithMapMemory(player)
                && Versioned.readable(player, WaypointState.TYPE)
                        .filter(state -> !state.unlocked())
                        .isPresent()) {
            change(player, WaypointState::withUnlocked);
            player.sendSystemMessage(Component.translatable(
                    "message.deepcharter.waypoints.unlocked", Component.keybind("key.deepcharter.scanner_view")));
        }
    }

    /**
     * Does what {@code player}'s client asks. The client asks for nothing it knows will be refused, and says why; what
     * still comes, such as one more than fits, changes nothing.
     */
    // test-seam: the server test asks for a mock player
    public static void handle(ServerPlayer player, Request request) {
        switch (request) {
            case Add add -> {
                // The client offers it from the moment the player is aboard, which may be before the next check.
                unlockAboard(player);
                String name = Waypoint.clean(add.name());
                WaypointState state = of(player);
                if (state.unlocked() && !state.full() && !name.isEmpty() && inTheWorld(player.level(), add.spot())) {
                    change(player, now -> now.with(name, add.mark(), add.spot()));
                }
            }
            case Change asked -> {
                String name = Waypoint.clean(asked.name());
                if (!name.isEmpty()) {
                    change(player, now -> now.changed(asked.id(), waypoint -> waypoint.changedTo(name, asked.mark())));
                    CrewWaypoints.follow(player, asked.id());
                }
            }
            case Remove remove -> {
                change(player, now -> now.without(remove.id()));
                CrewWaypoints.follow(player, remove.id());
            }
            case Show show -> change(player, now -> now.showing(show.id(), show.shown()));
            case Follow follow ->
                change(player, now -> follow.id().map(id -> now.following(id)).orElseGet(now::followingTheWreck));
            case Share share -> CrewWaypoints.share(player, share.id(), share.shared());
            case ShowCrews show -> CrewWaypoints.show(player, show.number(), show.shown());
            case Keep keep -> keep(player, keep.number());
        }
    }

    /** A copy of the crew's waypoint {@code number} becomes {@code player}'s own, in place of the crewmate's. */
    private static void keep(ServerPlayer player, int number) {
        WaypointState state = of(player);
        if (state.unlocked() && !state.full()) {
            // One copy: pressed twice, or again after the crewmate's was shown once more, it makes no second.
            CrewWaypoints.find(player, number)
                    .filter(crews -> state.waypoints().stream().noneMatch(crews::isLike))
                    .ifPresent(crews -> {
                        change(player, now -> now.with(crews.name(), crews.mark(), crews.spot()));
                        CrewWaypoints.show(player, number, false);
                    });
        }
    }

    /**
     * Whether waypoints work in {@code level}: on the surface and in the layers, where a depth means the same
     * everywhere.
     */
    public static boolean worksIn(Level level, int y) {
        return LayerChain.isCampaign(level) || LayerChain.bandAt(level, y).isPresent();
    }

    private static boolean inTheWorld(Level level, Waypoint.Spot spot) {
        return worksIn(level, level.getMinY())
                && Math.max(spot.x(), spot.z()) <= WORLD_EDGE
                && Math.min(spot.x(), spot.z()) >= -WORLD_EDGE
                && spot.depth() >= Depth.of(level, level.getMaxY())
                && spot.depth() <= Depth.of(level, level.getMinY());
    }

    private static void change(ServerPlayer player, UnaryOperator<WaypointState> change) {
        Versioned.readable(player, WaypointState.TYPE).ifPresent(before -> {
            WaypointState after = change.apply(before);
            if (!after.equals(before)) {
                player.setAttached(WaypointState.TYPE, Versioned.of(after));
            }
        });
    }

    /**
     * Takes note of {@code player}'s own wreck ({@code hangar/WreckMarkers}): which one it is, if any, and whether it
     * {@code leads} the player anywhere.
     */
    public static void seeWreck(ServerPlayer player, Optional<UUID> wreck, boolean leads) {
        change(player, state -> state.seeingWreck(wreck, leads));
    }
}
