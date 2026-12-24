package io.github.pkeppeler.deepcharter.client.waypoint;

import io.github.pkeppeler.deepcharter.client.hangar.WreckMarkerHud;
import io.github.pkeppeler.deepcharter.client.theme.WaypointLook;
import io.github.pkeppeler.deepcharter.client.ui.PlaceMarker;
import io.github.pkeppeler.deepcharter.client.ui.WaypointRow;
import io.github.pkeppeler.deepcharter.client.ui.WaypointsScreen;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.explored.MapFeatures;
import io.github.pkeppeler.deepcharter.waypoint.Waypoint;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Follow;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Request;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Show;
import io.github.pkeppeler.deepcharter.waypoint.WaypointState;
import io.github.pkeppeler.deepcharter.waypoint.Waypoints;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/** The player's waypoints as the client has them (#2289), and what it asks the server for. */
public final class ClientWaypoints {
    private ClientWaypoints() {}

    static void ask(Request request) {
        ClientPlayNetworking.send(new WaypointRequestPayload(request));
    }

    private static WaypointState state(Minecraft client) {
        return client.player == null ? WaypointState.NONE : Waypoints.of(client.player);
    }

    /** The waypoint list: the player's wreck first, while there is one, then their own, oldest first. */
    public static List<WaypointRow> rows(Minecraft client) {
        WaypointState state = state(client);
        List<WaypointRow> rows = new ArrayList<>();
        WreckMarkerHud.row(client, state.followed().isEmpty(), ClientWaypoints::followTheWreck)
                .ifPresent(rows::add);
        for (Waypoint waypoint : state.waypoints()) {
            rows.add(row(client, waypoint, state.followed().filter(id -> id == waypoint.id())));
        }
        return rows;
    }

    /** Gives the line to the wreck, which shows it. */
    private static void followTheWreck() {
        ask(new Follow(Optional.empty()));
        if (!WreckMarkerHud.isSwitchedOn()) {
            WreckMarkerHud.toggle();
        }
    }

    private static WaypointRow row(Minecraft client, Waypoint waypoint, Optional<Integer> followed) {
        Component name = Component.literal(waypoint.name());
        int colour = WaypointLook.current().color(waypoint.mark());
        PlaceMarker.Shape shape = MarkShapes.of(waypoint.mark());
        Waypoint.Spot spot = waypoint.spot();
        return new WaypointRow(
                name,
                colour,
                shape,
                PlaceMarker.toward(client, name, colour, shape, spot.x(), spot.depth(), spot.z()),
                waypoint.shown(),
                followed.isPresent(),
                () -> ask(new Show(waypoint.id(), !waypoint.shown())),
                // Pressed again, it gives the line back to the wreck.
                () -> ask(new Follow(followed.isPresent() ? Optional.empty() : Optional.of(waypoint.id()))),
                Optional.of(back -> client.gui.setScreen(WaypointScreen.editing(waypoint, back))));
    }

    /** Why the player cannot place one now; empty when they can. */
    static Optional<Component> refusal(Minecraft client) {
        LocalPlayer player = client.player;
        WaypointState state = state(client);
        boolean aboard = player != null
                && player.getVehicle() instanceof PodEntity pod
                && MapFeatures.of(pod).memory();
        if (!state.unlocked() && !aboard) {
            return Optional.of(Component.translatable("screen.deepcharter.waypoints.locked"));
        }
        if (player == null || !Waypoints.worksIn(player.level(), player.getBlockY())) {
            return Optional.of(Component.translatable("screen.deepcharter.waypoints.not_here"));
        }
        return state.full()
                ? Optional.of(Component.translatable("screen.deepcharter.waypoints.full", WaypointState.MOST))
                : Optional.empty();
    }

    /** What the list's button for a new one does: it marks where the player stands. */
    public static WaypointsScreen.Adding adding(Minecraft client) {
        return new WaypointsScreen.Adding(refusal(client), back -> {
            if (client.player != null) {
                addAt(client, client.player.blockPosition(), back);
            }
        });
    }

    /** Opens the screen for a new one at {@code pos}, in the player's own level, over {@code back}. */
    public static void addAt(Minecraft client, BlockPos pos, Screen back) {
        if (client.level != null) {
            Waypoint.Spot spot = new Waypoint.Spot(pos.getX(), Depth.of(client.level, pos.getY()), pos.getZ());
            client.gui.setScreen(WaypointScreen.adding(state(client).nextId(), spot, back));
        }
    }

    /** Opens the list, over {@code back} when a map asks for it. */
    public static void openList(Minecraft client, Optional<Screen> back) {
        client.gui.setScreen(new WaypointsScreen(() -> rows(client), () -> adding(client), back));
    }
}
