package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.client.waypoint.ClientWaypoints;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.waypoint.Waypoint;
import io.github.pkeppeler.deepcharter.waypoint.WaypointMark;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Follow;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Request;
import io.github.pkeppeler.deepcharter.waypoint.WaypointState;
import io.github.pkeppeler.deepcharter.waypoint.Waypoints;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/** Gives the player waypoints (#2289) for the client tests and the recordings. Call on the test thread. */
public final class WaypointScene {
    private WaypointScene() {}

    /** A waypoint to place. */
    public record Place(String name, WaypointMark mark, BlockPos pos) {}

    /** Gives the player {@code places}, in place of what they had, with ids from 1, and waits for the client. */
    public static void give(ClientGameTestContext context, TestSingleplayerContext singleplayer, List<Place> places) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = WreckMarkerScene.player(server);
            List<Waypoint> waypoints = IntStream.range(0, places.size())
                    .mapToObj(i -> {
                        Place place = places.get(i);
                        BlockPos pos = place.pos();
                        int depth = Depth.of(player.level(), pos.getY());
                        return new Waypoint(
                                i + 1,
                                place.name(),
                                place.mark(),
                                new Waypoint.Spot(pos.getX(), depth, pos.getZ()),
                                true);
                    })
                    .toList();
            Optional<UUID> wreck = Waypoints.of(player).wreck();
            player.setAttached(
                    WaypointState.TYPE,
                    Versioned.of(new WaypointState(
                            true, places.size() + 1, waypoints, Optional.empty(), Optional.empty(), wreck)));
        });
        ClientWait.until(
                context,
                places.size() + " waypoints",
                client -> ClientWaypoints.rows(client).stream()
                                .filter(row -> row.edit().isPresent())
                                .count()
                        == places.size());
    }

    /** Lets {@code player}, who has none, place waypoints. Server thread. */
    public static void open(ServerPlayer player) {
        player.setAttached(
                WaypointState.TYPE,
                Versioned.of(
                        new WaypointState(true, 1, List.of(), Optional.empty(), Optional.empty(), Optional.empty())));
    }

    /** Fits {@code track} to the pod the player sits in. */
    public static void fit(TestSingleplayerContext singleplayer, ComponentTrack track) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = WreckMarkerScene.player(server);
            ScannerPods.fit(server, player, TestEntities.vehicle(player, PodEntity.class), track, 1);
        });
    }

    /** Asks the server as the client would, and waits for what the client is then told. */
    public static void ask(ClientGameTestContext context, TestSingleplayerContext singleplayer, Request request) {
        WaypointState now = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = WreckMarkerScene.player(server);
            Waypoints.handle(player, request);
            return Waypoints.of(player);
        });
        ClientWait.until(
                context,
                "the client told of " + request,
                client -> Waypoints.of(ClientSession.player(client)).equals(now));
    }

    public static void follow(ClientGameTestContext context, TestSingleplayerContext singleplayer, int id) {
        ask(context, singleplayer, new Follow(Optional.of(id)));
    }

    /** The player's waypoints as the server has them. */
    public static WaypointState state(TestSingleplayerContext singleplayer) {
        return singleplayer.getServer().computeOnServer(server -> Waypoints.of(WreckMarkerScene.player(server)));
    }
}
