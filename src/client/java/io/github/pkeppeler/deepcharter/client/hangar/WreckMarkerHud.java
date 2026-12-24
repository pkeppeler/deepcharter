package io.github.pkeppeler.deepcharter.client.hangar;

import io.github.pkeppeler.deepcharter.client.theme.WreckMarkerLook;
import io.github.pkeppeler.deepcharter.client.ui.PlaceMarker;
import io.github.pkeppeler.deepcharter.client.ui.WaypointRow;
import io.github.pkeppeler.deepcharter.hangar.WreckMarkerPayload;
import io.github.pkeppeler.deepcharter.hangar.WreckMarkerTogglePayload;
import java.util.Optional;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * What the client knows of the player's own wrecked Mole (#2262): the waypoint the game makes, which {@link
 * io.github.pkeppeler.deepcharter.client.waypoint.WaypointHud} draws among the player's own. It holds what the server
 * last said ({@link WreckMarkerPayload}) until it says otherwise, so it survives a death and a change of level.
 */
public final class WreckMarkerHud {
    private static final Component NAME = Component.translatable("deepcharter.hangar.wreck_marker");

    /** A cross: the two diagonals, three pixels thick. */
    private static final PlaceMarker.Shape CROSS = (dx, dy, half) ->
            Math.abs(dx) <= half && Math.abs(dy) <= half && Math.abs(Math.abs(dx) - Math.abs(dy)) <= 1;

    private static Optional<WreckMarkerPayload.Spot> spot = Optional.empty();
    private static boolean switchedOn = true;

    private WreckMarkerHud() {}

    static void init() {
        ClientPlayNetworking.registerGlobalReceiver(WreckMarkerPayload.TYPE, (payload, context) -> {
            spot = payload.spot();
            switchedOn = payload.shown();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            spot = Optional.empty();
            switchedOn = true;
        });
    }

    /** The wreck as the local player stands to it now; empty with none. */
    public static Optional<PlaceMarker.Target> target(Minecraft client) {
        return spot.flatMap(wreck -> PlaceMarker.toward(
                client, NAME, WreckMarkerLook.current().color(), CROSS, wreck.x(), wreck.depth(), wreck.z()));
    }

    /** Whether the player has its marker shown. */
    public static boolean isSwitchedOn() {
        return switchedOn;
    }

    /** Asks the server to hide its marker, or to show it again. */
    public static void toggle() {
        ClientPlayNetworking.send(new WreckMarkerTogglePayload());
    }

    /** Its row in the waypoint list, the first; empty with no wreck. {@code follow} gives it the line. */
    public static Optional<WaypointRow> row(Minecraft client, boolean followed, Runnable follow) {
        return spot.map(wreck -> new WaypointRow(
                NAME,
                WreckMarkerLook.current().color(),
                CROSS,
                target(client),
                switchedOn,
                followed && switchedOn,
                false,
                WreckMarkerHud::toggle,
                follow,
                Optional.empty(),
                // The game made it, so it is the player's neither to rename nor to remove.
                Optional.empty()));
    }
}
