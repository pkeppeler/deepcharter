package io.github.pkeppeler.deepcharter.client.waypoint;

import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.hangar.WreckMarkerHud;
import io.github.pkeppeler.deepcharter.client.theme.WaypointLook;
import io.github.pkeppeler.deepcharter.client.ui.PlaceMarker;
import io.github.pkeppeler.deepcharter.client.ui.WaypointRow;
import io.github.pkeppeler.deepcharter.client.ui.WaypointsScreen;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradePrices;
import io.github.pkeppeler.deepcharter.waypoint.CrewWaypointsPayload;
import io.github.pkeppeler.deepcharter.waypoint.Waypoint;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Follow;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Keep;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Request;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Share;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Show;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.ShowCrews;
import io.github.pkeppeler.deepcharter.waypoint.WaypointState;
import io.github.pkeppeler.deepcharter.waypoint.Waypoints;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/** The player's waypoints as the client has them (#2289), and what it asks the server for. */
public final class ClientWaypoints {
    /** The widest a marker in the world names a crewmate's waypoint, in GUI pixels. */
    private static final int WORLD_NAME_WIDTH = 170;

    private ClientWaypoints() {}

    static void ask(Request request) {
        ClientPlayNetworking.send(new WaypointRequestPayload(request));
    }

    private static WaypointState state(Minecraft client) {
        return client.player == null ? WaypointState.NONE : Waypoints.of(client.player);
    }

    /** The waypoint list: the player's wreck, while there is one, then their own, oldest first, then their crew's. */
    public static List<WaypointRow> rows(Minecraft client) {
        WaypointState state = state(client);
        List<WaypointRow> rows = new ArrayList<>();
        WreckMarkerHud.row(client, state.followed().isEmpty(), ClientWaypoints::followTheWreck)
                .ifPresent(rows::add);
        for (Waypoint waypoint : state.waypoints()) {
            boolean followed =
                    state.followed().filter(id -> id == waypoint.id()).isPresent();
            rows.add(row(client, waypoint, followed));
        }
        for (CrewWaypointsPayload.Shared shared : ClientCrewWaypoints.crews()) {
            rows.add(crewRow(client, shared, state));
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

    private static WaypointRow row(Minecraft client, Waypoint waypoint, boolean followed) {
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
                followed,
                ClientCrewWaypoints.isShared(waypoint.id()),
                () -> toggle(client, waypoint.id()),
                () -> follow(client, waypoint.id()),
                Optional.empty(),
                Optional.of(back -> edit(client, waypoint.id(), back)));
    }

    /** One that a crewmate shares: the list, the map and the world say whose it is, unlike the player's own. */
    private static WaypointRow crewRow(Minecraft client, CrewWaypointsPayload.Shared shared, WaypointState state) {
        Waypoint waypoint = shared.waypoint();
        int colour = WaypointLook.current().color(waypoint.mark());
        PlaceMarker.Shape shape = MarkShapes.of(waypoint.mark());
        Waypoint.Spot spot = waypoint.spot();
        Component name = Component.translatable("screen.deepcharter.waypoints.crews", waypoint.name(), shared.owner());
        return new WaypointRow(
                name,
                colour,
                shape,
                PlaceMarker.toward(
                        client, inTheWorld(client, name, shared), colour, shape, spot.x(), spot.depth(), spot.z()),
                waypoint.shown(),
                false,
                false,
                () -> ask(new ShowCrews(waypoint.id(), !waypoint.shown())),
                () -> {},
                Optional.of(new WaypointRow.Keep(
                        waypoint.name(),
                        shared.owner(),
                        !state.full(),
                        state.waypoints().stream().anyMatch(waypoint::isLike),
                        () -> ask(new Keep(waypoint.id())))),
                Optional.empty());
    }

    /**
     * A crewmate's waypoint as its marker in the world names it: {@code whole}, or with the waypoint's own name cut
     * where that is wider than a marker's label finds room for, so that whose it is stays.
     */
    private static Component inTheWorld(Minecraft client, Component whole, CrewWaypointsPayload.Shared shared) {
        Font font = client.font;
        if (font.width(whole) <= WORLD_NAME_WIDTH) {
            return whole;
        }
        int room = WORLD_NAME_WIDTH
                - font.width(Component.translatable("screen.deepcharter.waypoints.crews", "..", shared.owner()));
        String cut = font.plainSubstrByWidth(shared.waypoint().name(), Math.max(0, room)) + "..";
        return Component.translatable("screen.deepcharter.waypoints.crews", cut, shared.owner());
    }

    static void share(int id) {
        ask(new Share(id, !ClientCrewWaypoints.isShared(id)));
    }

    /** Whether there is a crew to share one with. */
    static boolean hasCrew() {
        return ClientCharter.view().isPresent();
    }

    // Each of these reads the waypoint when it is asked for: a row may have been made before the last change arrived.

    /** The player's waypoint {@code id} as it is now. */
    static Optional<Waypoint> find(Minecraft client, int id) {
        return state(client).find(id);
    }

    static boolean isFollowed(Minecraft client, int id) {
        return state(client).followed().filter(now -> now == id).isPresent();
    }

    static void toggle(Minecraft client, int id) {
        find(client, id).ifPresent(now -> ask(new Show(id, !now.shown())));
    }

    /** Follows it, or when it is the followed one gives the line back to the wreck. */
    static void follow(Minecraft client, int id) {
        ask(new Follow(isFollowed(client, id) ? Optional.empty() : Optional.of(id)));
    }

    private static void edit(Minecraft client, int id, Screen back) {
        find(client, id).ifPresent(now -> client.gui.setScreen(new WaypointScreen(now, back)));
    }

    /** Why the player cannot place one now; empty when they can. */
    static Optional<Component> refusal(Minecraft client) {
        LocalPlayer player = client.player;
        WaypointState state = state(client);
        boolean aboard = player != null && Waypoints.isAboardWithMapMemory(player);
        if (!state.unlocked() && !aboard) {
            return Optional.of(Component.translatable(
                    "screen.deepcharter.waypoints.locked",
                    Money.format(UpgradePrices.listed(ComponentTrack.MAP_MEMORY, 1))));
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
            client.gui.setScreen(new WaypointScreen(state(client).nextId(), spot, back));
        }
    }

    /** Opens the list, over {@code back} when a map asks for it. */
    public static void openList(Minecraft client, Optional<Screen> back) {
        client.gui.setScreen(new WaypointsScreen(() -> rows(client), () -> adding(client), back));
    }
}
