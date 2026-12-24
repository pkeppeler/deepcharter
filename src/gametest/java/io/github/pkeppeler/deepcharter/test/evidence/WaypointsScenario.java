package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.hangar.WreckMarkerHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.waypoint.WaypointHud;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.WaypointScene;
import io.github.pkeppeler.deepcharter.test.support.WaypointScene.Place;
import io.github.pkeppeler.deepcharter.test.support.WreckMarkerScene;
import io.github.pkeppeler.deepcharter.waypoint.WaypointMark;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "waypoints" (#2289): the player's own waypoints in the world, in the town and in a lit room of
 * layer 1. Near, far and below, one above, one behind rock, from a pod's seat, and twenty at once.
 */
public class WaypointsScenario extends EvidenceScenario {
    private static final float SOUTH = 0f;
    private static final int TURN_FRAMES = 30;

    @Override
    protected String name() {
        return "waypoints";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            WreckMarkerScene.platform(context, singleplayer);
            BlockPos town = singleplayer
                    .getServer()
                    .computeOnServer(server -> Colony.anchor(server, ColonyAnchor.CONTRACT_TERMINAL)
                            .orElseThrow()
                            .south(10));
            stand(context, singleplayer, town, SOUTH, 0f);
            quiet(context);
            WaypointScene.give(
                    context,
                    singleplayer,
                    List.of(
                            new Place("Meeting point", WaypointMark.CIRCLE, town.offset(3, 0, 12)),
                            new Place("Gold vein", WaypointMark.DIAMOND, town.offset(-14, -45, 40)),
                            new Place("Great cave", WaypointMark.RING, town.offset(30, -160, 60)),
                            new Place("Far shaft", WaypointMark.SQUARE, town.offset(260, -20, 420))));
            WreckMarkerScene.objectiveAt(context, singleplayer, "Meet the crew at the pad", town.south(80));
            still(context, "waypoints-ahead", SOUTH, 12f);
            still(context, "waypoint-looked-at-below", 19f, 48f);
            WaypointScene.follow(context, singleplayer, 3);
            still(context, "waypoint-followed-out-of-view", SOUTH, 0f);
            still(context, "waypoint-followed-in-view", -26f, 66f);
            for (int step = 0; step <= TURN_FRAMES; step++) {
                look(context, 60f - 90f * step / TURN_FRAMES, 30f);
                tickFrames(context, 1);
            }

            still(context, "waypoint-line-under-the-objective", 150f, 0f);
            WreckMarkerScene.wreck(singleplayer, town, 40, 20);
            awaitLine(context, "Your wrecked Mole");
            still(context, "waypoint-line-taken-by-a-new-wreck", 150f, 0f);
            singleplayer.getServer().runOnServer(server -> {
                PodEntity mole = WreckMarkerScene.mole(server);
                Wrecks.restore(mole, mole.maxHull());
            });
            awaitLine(context, "Great cave");
            still(context, "waypoint-line-given-back", 150f, 0f);
            WreckMarkerScene.seat(context, singleplayer);
            quiet(context);
            still(context, "waypoints-seated", SOUTH, 12f);
            still(context, "waypoints-seated-down", 19f, 48f);
            singleplayer
                    .getServer()
                    .runOnServer(server -> WreckMarkerScene.player(server).stopRiding());

            BlockPos layer = new BlockPos(town.getX(), LAYER_ROOM_Y, town.getZ());
            room(singleplayer, layer);
            stand(context, singleplayer, layer, SOUTH, 0f);
            WaypointScene.give(
                    context,
                    singleplayer,
                    List.of(
                            new Place("Silver behind rock", WaypointMark.HOURGLASS, layer.offset(2, 0, 30)),
                            new Place("Old shaft's foot", WaypointMark.PLUS, layer.offset(-9, 25, 26))));
            quiet(context);
            still(context, "waypoint-behind-rock", SOUTH, 0f);
            still(context, "waypoint-above", 19f, -38f);

            // Two near the crosshair at once, one over the player and one under, then one 1,500 m down.
            WaypointScene.give(
                    context,
                    singleplayer,
                    List.of(
                            new Place("Over", WaypointMark.PLUS, layer.offset(6, 5, 40)),
                            new Place("Under", WaypointMark.SQUARE, layer.offset(-6, -5, 40))));
            WaypointScene.follow(context, singleplayer, 1);
            still(context, "waypoint-above-and-one-below", SOUTH, -2f);
            WaypointScene.give(
                    context,
                    singleplayer,
                    List.of(new Place("Bottom of the world", WaypointMark.RING, layer.offset(3, -1500, 60))));
            still(context, "waypoint-1500-down-from-its-column", SOUTH, 8f);
            still(context, "waypoint-1500-down", SOUTH, 87f);

            WreckMarkerScene.wreck(singleplayer, layer, 40, 20);
            ClientWait.until(
                    context,
                    "the wreck's marker",
                    client -> WreckMarkerHud.target(client).isPresent());
            WaypointScene.give(context, singleplayer, twenty(layer));
            quiet(context);
            still(context, "waypoints-twenty", SOUTH, 15f);
        }
    }

    private static void awaitLine(ClientGameTestContext context, String name) {
        ClientWait.until(
                context,
                "the line for " + name,
                client -> WaypointHud.lineWords(client)
                        .filter(words -> words.getString().contains(name))
                        .isPresent());
    }

    /** Twenty, near and far, over and under the player, three of them on one spot, all ahead. */
    private static List<Place> twenty(BlockPos from) {
        WaypointMark[] marks = WaypointMark.values();
        List<Place> places = new ArrayList<>();
        for (int i = 0; i < 17; i++) {
            int ahead = 14 + 11 * i;
            places.add(new Place(
                    "Dig " + (i + 1),
                    marks[i % marks.length],
                    from.offset((i * 7 % 17 - 8) * ahead / 14, -(i * 5 % 9) * ahead / 14, ahead)));
        }
        for (int i = 0; i < 3; i++) {
            places.add(new Place("Camp " + (i + 1), marks[i], from.offset(4, 0, 20)));
        }
        return places;
    }

    private void still(ClientGameTestContext context, String name, float yaw, float pitch) {
        look(context, yaw, pitch);
        clearText(context);
        tickFrames(context, 4);
        screenshot(context, name);
    }

    private static void stand(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos at, float yaw, float pitch) {
        WreckMarkerScene.face(context, singleplayer, at, yaw, pitch);
        context.waitTicks(20); // tick-wait: the light and the blocks round the new place reach the frame
    }

    /** Carves a lit room round {@code feet}, with a floor. */
    private static void room(TestSingleplayerContext singleplayer, BlockPos feet) {
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel level = server.overworld();
            RoomCarver.carve(
                    level,
                    feet.getX() - 5,
                    feet.getX() + 5,
                    feet.getY(),
                    feet.getY() + 5,
                    feet.getZ() - 5,
                    feet.getZ() + 9,
                    Blocks.AIR);
            for (BlockPos at : BlockPos.betweenClosed(feet.offset(-5, -1, -5), feet.offset(5, -1, 9))) {
                level.setBlockAndUpdate(at, Blocks.STONE.defaultBlockState());
            }
            for (int z = -4; z <= 8; z += 4) {
                level.setBlockAndUpdate(feet.offset(-5, 2, z), Blocks.GLOWSTONE.defaultBlockState());
                level.setBlockAndUpdate(feet.offset(5, 2, z), Blocks.GLOWSTONE.defaultBlockState());
            }
        });
    }

    private static void look(ClientGameTestContext context, float yaw, float pitch) {
        context.runOnClient(client -> {
            ClientSession.player(client).setYRot(yaw);
            ClientSession.player(client).setXRot(pitch);
        });
    }

    /** Waits out the transmissions that founding and boarding fire, then clears the text on screen. */
    private static void quiet(ClientGameTestContext context) {
        for (int round = 0; round < 10; round++) {
            context.runOnClient(client -> TransmissionOverlay.reset());
            context.waitTicks(20); // tick-wait: the transmissions arrive over several seconds
        }
        clearText(context);
    }

    private static void clearText(ClientGameTestContext context) {
        context.runOnClient(client -> {
            client.gui.toastManager().clear();
            client.gui.hud.getChat().clearMessages(false);
            client.gui.hud.setOverlayMessage(Component.empty(), false);
        });
    }
}
