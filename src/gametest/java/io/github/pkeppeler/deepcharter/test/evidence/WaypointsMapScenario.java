package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.WaypointsScreen;
import io.github.pkeppeler.deepcharter.client.waypoint.WaypointScreen;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.WaypointScene;
import io.github.pkeppeler.deepcharter.test.support.WaypointScene.Place;
import io.github.pkeppeler.deepcharter.test.support.WreckMarkerScene;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.waypoint.WaypointMark;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/**
 * Evidence scenario "waypoints-map" (#2289): the player's waypoints on the explored map of a small mine, in each of its
 * views, a new one marked there with a right click, and the list, at the default window and at the smallest GUI.
 */
public class WaypointsMapScenario extends EvidenceScenario {
    /** A window whose GUI is 320 x 240 at scale 2. */
    private static final int[] SMALL_WINDOW = {640, 480};

    private static final int ZOOM = 6;

    @Override
    protected String name() {
        return "waypoints-map";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            BlockPos ground = WreckMarkerScene.platform(context, singleplayer);
            quiet(context);
            WreckMarkerScene.openList(context);
            screen(context, "waypoints-list-before-map-memory");
            WreckMarkerScene.closeList(context);

            WreckMarkerScene.seat(context, singleplayer);
            fit(singleplayer, ComponentTrack.SCANNER);
            ClientWait.until(context, "a scan", ScannerViewScreen::opens);
            context.getInput().pressKey(ScannerViewKeys.OPEN);
            ClientWait.screen(context, ScannerViewScreen.class);
            screen(context, "waypoints-button-on-the-scan");
            context.getInput().pressKey(ScannerViewKeys.OPEN);

            dig(singleplayer, ground);
            context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
            fit(singleplayer, ComponentTrack.MAP_MEMORY);
            context.waitTicks(20); // tick-wait: the server's check finds the player aboard
            screen(context, "waypoints-unlocked-line");
            quiet(context);
            map(context, "waypoints-map-memory-alone", screen -> screen.zoomTo(ZOOM));
            // One is marked with the mouse, as a player does it.
            rightClick(context, ground.offset(0, -30, 0));
            ClientWait.screen(context, WaypointScreen.class);
            screen(context, "waypoint-new-from-the-map");
            context.getInput().pressKey(InputConstants.KEY_ESCAPE);
            ClientWait.screen(context, ExploredViewScreen.class);
            closeMap(context);

            fit(singleplayer, ComponentTrack.MAP_ABOVE);
            fit(singleplayer, ComponentTrack.MAP_OUTLINES);
            WreckMarkerScene.wreck(singleplayer, ground, 20, 100);
            WaypointScene.give(
                    context,
                    singleplayer,
                    List.of(
                            new Place("Gold vein", WaypointMark.DIAMOND, ground.offset(36, -60, 0)),
                            new Place("Great cave", WaypointMark.RING, ground.offset(0, -110, 44)),
                            new Place("Way home", WaypointMark.CIRCLE, ground.offset(-20, -30, -14)),
                            new Place("Silver, untouched", WaypointMark.HOURGLASS, ground.offset(-34, -88, 1))));
            WaypointScene.follow(context, singleplayer, 2);
            context.waitTicks(10); // tick-wait: the pod's parts reach the client
            BlockPos middle = ground.offset(0, -60, 0);
            map(context, "waypoints-map-west-east", screen -> {
                screen.enlarge(1);
                screen.zoomTo(ZOOM);
                screen.moveTo(middle);
            });
            shot(context, "waypoints-map-north-south", screen -> screen.enlarge(2));
            shot(context, "waypoints-map-from-above", screen -> screen.enlarge(3));
            shot(context, "waypoints-map-one-level", screen -> screen.showAllDepths(false));
            shot(context, "waypoints-map-west-east-again", screen -> screen.enlarge(1));
            context.clickScreenButton("screen.deepcharter.waypoints.open");
            ClientWait.screen(context, WaypointsScreen.class);
            screen(context, "waypoints-list");
            context.clickScreenButton("screen.deepcharter.waypoints.hide");
            context.waitTicks(5); // tick-wait: the server answers
            screen(context, "waypoints-list-wreck-hidden");
            context.clickScreenButton("screen.deepcharter.waypoints.show");

            context.getInput().resizeWindow(SMALL_WINDOW[0], SMALL_WINDOW[1]);
            context.waitTicks(5); // tick-wait: the window's new size reaches the screen
            screen(context, "waypoints-list-small-window");
            WaypointScene.give(context, singleplayer, many(ground));
            context.waitTicks(3); // tick-wait: the rows are laid out again
            screen(context, "waypoints-list-full-small-window");
            context.getInput().pressKey(InputConstants.KEY_ESCAPE);
            ClientWait.screen(context, ExploredViewScreen.class);
            shot(context, "waypoints-map-small-window", screen -> screen.moveTo(middle));
            rightClick(context, ground.offset(36, -60, 0));
            ClientWait.screen(context, WaypointScreen.class);
            screen(context, "waypoint-changed-small-window");
        }
    }

    private static List<Place> many(BlockPos ground) {
        List<Place> places = new ArrayList<>();
        places.add(new Place("Gold vein", WaypointMark.DIAMOND, ground.offset(36, -60, 0)));
        WaypointMark[] marks = WaypointMark.values();
        for (int i = 1; i < 32; i++) {
            places.add(new Place(
                    "A long name for a dig " + i,
                    marks[i % marks.length],
                    ground.offset((i * 13 % 9 - 4) * 12, -8 * i, (i * 7 % 5 - 2) * 9)));
        }
        return places;
    }

    /** Two shafts and three tunnels, as the player's map would have them. */
    private static void dig(TestSingleplayerContext singleplayer, BlockPos ground) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = WreckMarkerScene.player(server);
            for (BlockPos[] box : new BlockPos[][] {
                {ground.offset(-1, -130, -1), ground.offset(1, 0, 1)},
                {ground.offset(0, -61, -1), ground.offset(36, -59, 1)},
                {ground.offset(-1, -111, 0), ground.offset(1, -109, 44)},
                {ground.offset(-8, -116, 38), ground.offset(9, -106, 52)},
                {ground.offset(-21, -30, -15), ground.offset(-19, 0, -13)},
                {ground.offset(-20, -31, -15), ground.offset(1, -29, -13)}
            }) {
                ExploredProbe.dug(player, BlockPos.betweenClosed(box[0], box[1]));
            }
        });
    }

    private static void fit(TestSingleplayerContext singleplayer, ComponentTrack track) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = WreckMarkerScene.player(server);
            ScannerPods.fit(server, player, TestEntities.vehicle(player, PodEntity.class), track, 1);
        });
    }

    private static void rightClick(ClientGameTestContext context, BlockPos at) {
        ScreenRectangle box = context.computeOnClient(
                client -> ClientSession.screen(client, ExploredViewScreen.class).onScreen(at));
        ClientCursor.moveTo(context, box.left() + box.width() / 2.0, box.top() + box.height() / 2.0);
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
    }

    private void map(ClientGameTestContext context, String name, Consumer<ExploredViewScreen> change) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ExploredViewScreen.class);
        ClientWait.until(
                context,
                "the map whole",
                client ->
                        !ClientSession.screen(client, ExploredViewScreen.class).loading());
        shot(context, name, change);
    }

    private void shot(ClientGameTestContext context, String name, Consumer<ExploredViewScreen> change) {
        context.runOnClient(client -> change.accept(ClientSession.screen(client, ExploredViewScreen.class)));
        screen(context, name);
    }

    /** A still of the open screen at the window's own size, and a few frames of it for the recording. */
    private void screen(ClientGameTestContext context, String name) {
        context.waitTicks(5); // tick-wait: the screen draws
        int[] window = context.computeOnClient(client ->
                new int[] {client.getWindow().getWidth(), client.getWindow().getHeight()});
        // The recording's frames are of the default window alone.
        if (window[0] != SMALL_WINDOW[0]) {
            tickFrames(context, 8);
        }
        context.takeScreenshot(TestScreenshotOptions.of(name)
                .disableCounterPrefix()
                .withSize(window[0], window[1])
                .withDestinationDir(screenshotsDir()));
    }

    private static void closeMap(ClientGameTestContext context) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the map closed", client -> client.gui.screen() == null);
    }

    /** Waits out the transmissions that founding and boarding fire. */
    private static void quiet(ClientGameTestContext context) {
        for (int round = 0; round < 8; round++) {
            context.runOnClient(client -> TransmissionOverlay.reset());
            context.waitTicks(20); // tick-wait: the transmissions arrive over several seconds
        }
        context.runOnClient(client -> client.gui.toastManager().clear());
    }
}
