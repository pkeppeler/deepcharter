package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.WaypointsScreen;
import io.github.pkeppeler.deepcharter.client.waypoint.ClientWaypoints;
import io.github.pkeppeler.deepcharter.client.waypoint.WaypointScreen;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.WaypointScene;
import io.github.pkeppeler.deepcharter.test.support.WaypointScene.Place;
import io.github.pkeppeler.deepcharter.test.support.WreckMarkerScene;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.waypoint.Waypoint;
import io.github.pkeppeler.deepcharter.waypoint.WaypointMark;
import io.github.pkeppeler.deepcharter.waypoint.WaypointState;
import io.github.pkeppeler.deepcharter.waypoint.Waypoints;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Client GameTest for placing and changing waypoints (#2289), through the keys and clicks a player uses: the list's
 * button on both maps and the way back from it, a right click on the map for a new one and on a mark to rename or
 * remove it, how each view shows one off its cut, the button that marks where the player stands, and that they are
 * there after a death and after the world is reopened.
 */
public class WaypointMapClientTest implements FabricClientGameTest {
    private static final int NARROW_WIDTH = 320;

    /** Blocks beside the pod's cut, more than half a cut. */
    private static final int OFF_THE_CUT = 9;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        TestWorldSave save;
        WaypointState kept;
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(context, "the world", client -> client.player != null && client.level != null);
            BlockPos ground = WreckMarkerScene.platform(context, singleplayer);
            withoutMapMemoryTheListSaysWhy(context, singleplayer);
            theScanHasTheButton(context, singleplayer);
            aRightClickPlacesOne(context, singleplayer, ground);
            everyViewShowsIt(context, singleplayer, ground);
            aRightClickOnItRenamesOrRemovesIt(context, singleplayer, ground);
            onFootTheListMarksWhereThePlayerStands(context, singleplayer);
            theListFollowsAndHides(context, singleplayer);
            theRowsFitTheSmallestGui(context);
            kept = WaypointScene.state(singleplayer);
            WreckMarkerScene.dieAndRespawn(context, singleplayer);
            ClientWait.until(
                    context,
                    "the waypoints on the player who came back",
                    client -> Waypoints.of(ClientSession.player(client)).equals(kept));
            save = singleplayer.getWorldSave();
        }
        try (TestSingleplayerContext reopened = save.open()) {
            ClientWait.until(
                    context,
                    "the waypoints after a restart",
                    client -> client.player != null
                            && ClientWaypoints.rows(client).size()
                                    == kept.waypoints().size());
            WaypointState now = WaypointScene.state(reopened);
            require(now.equals(kept), "after a restart they are as they were, " + kept + ", got " + now);
        }
    }

    private static void withoutMapMemoryTheListSaysWhy(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        WreckMarkerScene.openList(context);
        context.runOnClient(client -> require(
                !ClientChecks.button(ClientSession.screen(client, Screen.class), "NEW HERE").active,
                "before Map memory the button for a new one does nothing"));
        WreckMarkerScene.closeList(context);
        require(WaypointScene.state(singleplayer).equals(WaypointState.NONE), "and nothing is kept");
    }

    private static void theScanHasTheButton(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        WreckMarkerScene.seat(context, singleplayer);
        fit(singleplayer, ComponentTrack.SCANNER);
        ClientWait.until(context, "a scan", ScannerViewScreen::opens);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ScannerViewScreen.class);
        clickButton(context, "WAYPOINTS");
        ClientWait.screen(context, WaypointsScreen.class);
        context.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ClientWait.screen(context, ScannerViewScreen.class);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the scan closed", client -> client.gui.screen() == null);
    }

    private static void aRightClickPlacesOne(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos ground) {
        fit(singleplayer, ComponentTrack.MAP_MEMORY);
        ClientWait.until(
                context,
                "Map memory",
                client -> ClientWaypoints.adding(client).refusal().isEmpty());
        openMap(context);
        ExploredViewScreen map =
                context.computeOnClient(client -> ClientSession.screen(client, ExploredViewScreen.class));
        // With Map memory alone the view is cut where the pod is. Nothing here has been explored.
        BlockPos place = context.computeOnClient(
                client -> map.large() == 1 ? ground.offset(14, -12, 0) : ground.offset(0, -12, 14));
        rightClick(context, map, place);
        ClientWait.screen(context, WaypointScreen.class);
        // The name is selected, so what is typed takes its place; the list's key is a letter here.
        RealInput.type(context, "mim");
        context.takeScreenshot("waypoint-new");
        RealInput.key(context, InputConstants.KEY_RETURN, 0);
        ClientWait.until(
                context, "the waypoint", client -> ClientWaypoints.rows(client).size() == 1);
        context.runOnClient(client -> require(client.gui.screen() == map, "the same map is back"));
        Waypoint placed = WaypointScene.state(singleplayer).waypoints().getFirst();
        int depth = context.computeOnClient(
                client -> Depth.of(ClientSession.player(client).level(), place.getY()));
        require(
                placed.equals(new Waypoint(
                        1, "mim", WaypointMark.DIAMOND, new Waypoint.Spot(place.getX(), depth, place.getZ()), true)),
                "it is on the block under the pointer, " + place + ", got " + placed);
        context.waitTicks(2);
        require(
                hover(context, map, place).startsWith("mim · "),
                "the line under the map names it, got " + hover(context, map, place));
        closeMap(context);
    }

    private static void everyViewShowsIt(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos ground) {
        fit(singleplayer, ComponentTrack.MAP_ABOVE);
        BlockPos place = ground.offset(10, -20, OFF_THE_CUT);
        WaypointScene.give(context, singleplayer, List.of(new Place("Gold", WaypointMark.RING, place)));
        context.waitTicks(5);
        openMap(context);
        ExploredViewScreen map =
                context.computeOnClient(client -> ClientSession.screen(client, ExploredViewScreen.class));
        context.runOnClient(client -> map.moveTo(ground));
        // West to east it lies off the cut to the south, north to south to the east; from above it is in every depth.
        for (String[] view :
                new String[][] {{"1", "Gold, " + OFF_THE_CUT + " M SOUTH"}, {"2", "Gold, 10 M EAST"}, {"3", "Gold"}}) {
            context.runOnClient(client -> map.enlarge(Integer.parseInt(view[0])));
            context.waitTicks(3);
            List<String> labels = context.computeOnClient(client -> List.copyOf(map.labels()));
            require(labels.contains(view[1]), "view " + view[0] + " says " + view[1] + ", got " + labels);
            context.takeScreenshot("waypoint-view-" + view[0]);
        }
        context.runOnClient(client -> map.showAllDepths(false));
        context.waitTicks(3);
        List<String> level = context.computeOnClient(client -> List.copyOf(map.labels()));
        require(level.contains("Gold, 20 M DOWN"), "one level from above says how far down, got " + level);
        context.runOnClient(client -> {
            map.enlarge(1);
            map.moveTo(place);
        });
        context.waitTicks(3);
        List<String> on = context.computeOnClient(client -> List.copyOf(map.labels()));
        require(on.contains("Gold"), "in the cut it says only its name, got " + on);
        closeMap(context);
    }

    private static void aRightClickOnItRenamesOrRemovesIt(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos ground) {
        openMap(context);
        ExploredViewScreen map =
                context.computeOnClient(client -> ClientSession.screen(client, ExploredViewScreen.class));
        BlockPos place = ground.offset(10, -20, OFF_THE_CUT);
        context.runOnClient(client -> {
            map.enlarge(1);
            map.moveTo(ground);
        });
        BlockPos cut = context.computeOnClient(client -> map.crosshair());
        rightClick(context, map, place);
        ClientWait.screen(context, WaypointScreen.class);
        RealInput.type(context, "Silver");
        clickButton(context, "SAVE");
        ClientWait.until(
                context,
                "the new name",
                client -> ClientWaypoints.rows(client)
                        .getFirst()
                        .name()
                        .getString()
                        .equals("Silver"));
        require(
                context.computeOnClient(client -> map.crosshair()).equals(cut),
                "a right click leaves the crosshair where it was");
        rightClick(context, map, place);
        ClientWait.screen(context, WaypointScreen.class);
        clickButton(context, "REMOVE");
        require(WaypointScene.state(singleplayer).waypoints().size() == 1, "one press does not remove it");
        clickButton(context, "SURE?");
        ClientWait.until(
                context, "it gone", client -> ClientWaypoints.rows(client).isEmpty());
        ClientWait.screen(context, ExploredViewScreen.class);
        clickButton(context, "WAYPOINTS");
        ClientWait.screen(context, WaypointsScreen.class);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ExploredViewScreen.class);
        context.runOnClient(client -> require(client.gui.screen() == map, "the key goes back to the same map"));
        // What arrives after that is drawn: the map was let go of while the list covered it.
        BlockPos later = ground.offset(-8, -16, 0);
        context.waitTicks(3);
        require(
                hover(context, map, later).equals("nothing"),
                "nothing known there yet, got " + hover(context, map, later));
        singleplayer
                .getServer()
                .runOnServer(server -> ExploredProbe.dug(
                        WreckMarkerScene.player(server),
                        BlockPos.betweenClosed(later.offset(-1, -1, -1), later.offset(1, 1, 1))));
        ClientWait.until(
                context,
                "the block dug after the list closed",
                client -> !hoverOn(map, map.onScreen(later)).equals("nothing"));
        closeMap(context);
    }

    private static void onFootTheListMarksWhereThePlayerStands(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = WreckMarkerScene.player(server);
            PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
            player.stopRiding();
            pod.discard();
        });
        ClientWait.until(
                context,
                "the player on foot",
                client -> ClientSession.player(client).getVehicle() == null);
        BlockPos feet =
                context.computeOnClient(client -> ClientSession.player(client).blockPosition());
        WreckMarkerScene.openList(context);
        clickButton(context, "NEW HERE");
        ClientWait.screen(context, WaypointScreen.class);
        clickButton(context, "SAVE");
        ClientWait.screen(context, WaypointsScreen.class);
        ClientWait.until(
                context, "the waypoint", client -> ClientWaypoints.rows(client).size() == 1);
        Waypoint placed = WaypointScene.state(singleplayer).waypoints().getFirst();
        require(
                placed.name().equals("Waypoint " + placed.id())
                        && placed.spot().x() == feet.getX()
                        && placed.spot().z() == feet.getZ(),
                "it is where the player stands, " + feet + ", the pod gone, got " + placed);
        clickButton(context, "NEW HERE");
        ClientWait.screen(context, WaypointScreen.class);
        context.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ClientWait.screen(context, WaypointsScreen.class);
        require(WaypointScene.state(singleplayer).waypoints().size() == 1, "Esc places nothing");
    }

    /** With the list open and one waypoint in it. Closes the list. */
    private static void theListFollowsAndHides(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        clickButton(context, "TRACK");
        ClientWait.until(
                context,
                "it followed",
                client -> ClientWaypoints.rows(client).getFirst().followed());
        context.waitTicks(2);
        clickButton(context, "TRACKED");
        ClientWait.until(
                context,
                "it followed no longer",
                client -> !ClientWaypoints.rows(client).getFirst().followed());
        context.waitTicks(2);
        clickButton(context, "HIDE");
        ClientWait.until(
                context,
                "it hidden",
                client -> !ClientWaypoints.rows(client).getFirst().shown());
        context.waitTicks(2);
        context.takeScreenshot("waypoints-hidden-row");
        clickButton(context, "TRACK");
        ClientWait.until(
                context,
                "it shown and followed",
                client -> ClientWaypoints.rows(client).getFirst().shown()
                        && ClientWaypoints.rows(client).getFirst().followed());
        require(WaypointScene.state(singleplayer).followed().isPresent(), "and the server has it so");
        editsFromTheListHoldWhatWasSaved(context, singleplayer);
        WreckMarkerScene.closeList(context);
    }

    /** With the list open: another icon alone, saved, is the one the row opens with next; and the screen's switches. */
    private static void editsFromTheListHoldWhatWasSaved(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        Waypoint before = WaypointScene.state(singleplayer).waypoints().getFirst();
        clickButton(context, before.name());
        ClientWait.screen(context, WaypointScreen.class);
        context.runOnClient(
                client -> ClientSession.screen(client, WaypointScreen.class).pick(WaypointMark.BARS));
        clickButton(context, "SAVE");
        ClientWait.screen(context, WaypointsScreen.class);
        ClientWait.until(
                context,
                "the new icon",
                client -> Waypoints.of(ClientSession.player(client))
                        .waypoints()
                        .getFirst()
                        .mark()
                        .equals(WaypointMark.BARS));
        clickButton(context, before.name());
        ClientWait.screen(context, WaypointScreen.class);
        context.runOnClient(client -> require(
                ClientSession.screen(client, WaypointScreen.class).mark() == WaypointMark.BARS,
                "the row opens with the icon that was saved"));
        clickButton(context, "TRACKED");
        ClientWait.until(
                context,
                "it tracked no longer",
                client -> !ClientWaypoints.rows(client).getFirst().followed());
        context.waitTicks(2);
        clickButton(context, "HIDE");
        ClientWait.until(
                context,
                "it hidden",
                client -> !ClientWaypoints.rows(client).getFirst().shown());
        context.waitTicks(2);
        clickButton(context, "SHOW");
        context.waitTicks(2);
        clickButton(context, "CANCEL");
        ClientWait.screen(context, WaypointsScreen.class);
    }

    private static void theRowsFitTheSmallestGui(ClientGameTestContext context) {
        WreckMarkerScene.openList(context);
        context.runOnClient(client -> {
            WaypointsScreen screen = ClientSession.screen(client, WaypointsScreen.class);
            Component widest = Component.translatable("hud.deepcharter.marker.down", 2000, 2000);
            for (int width : new int[] {NARROW_WIDTH, client.getWindow().getGuiScaledWidth()}) {
                require(
                        WaypointsScreen.rowFit(client.font, Component.empty(), widest, screen.contentWidthOn(width))
                                        .over()
                                <= 0,
                        "the longest distance fits a " + width + " wide GUI");
            }
            String cut = CrtText.cut(client.font, "W".repeat(Waypoint.MAX_NAME), 60);
            require(
                    cut.endsWith("..") && CrtText.width(client.font, cut) <= 60,
                    "a name with no room is cut to it, got " + cut);
        });
        WreckMarkerScene.closeList(context);
    }

    private static void fit(TestSingleplayerContext singleplayer, ComponentTrack track) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = WreckMarkerScene.player(server);
            ScannerPods.fit(server, player, TestEntities.vehicle(player, PodEntity.class), track, 1);
        });
    }

    private static void openMap(ClientGameTestContext context) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ExploredViewScreen.class);
        context.waitTicks(3);
    }

    private static void closeMap(ClientGameTestContext context) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the map closed", client -> client.gui.screen() == null);
    }

    /** The GUI point in the middle of the block at {@code pos} in the large view. */
    private static double[] point(ClientGameTestContext context, ExploredViewScreen map, BlockPos pos) {
        ScreenRectangle box = context.computeOnClient(client -> map.onScreen(pos));
        return new double[] {box.left() + box.width() / 2.0, box.top() + box.height() / 2.0};
    }

    private static String hover(ClientGameTestContext context, ExploredViewScreen map, BlockPos pos) {
        return context.computeOnClient(client -> hoverOn(map, map.onScreen(pos)));
    }

    private static String hoverOn(ExploredViewScreen map, ScreenRectangle box) {
        return map.hover(box.left() + box.width() / 2.0, box.top() + box.height() / 2.0)
                .map(Component::getString)
                .orElse("nothing");
    }

    private static void rightClick(ClientGameTestContext context, ExploredViewScreen map, BlockPos pos) {
        context.waitTicks(2);
        double[] at = point(context, map, pos);
        ClientCursor.moveTo(context, at[0], at[1]);
        RealInput.click(context, InputConstants.MOUSE_BUTTON_RIGHT);
    }

    private static void clickButton(ClientGameTestContext context, String label) {
        ClientChecks.Box box = context.computeOnClient(
                client -> ClientChecks.Box.of(ClientChecks.button(ClientSession.screen(client, Screen.class), label)));
        ClientCursor.moveTo(context, box.x() + box.width() / 2.0, box.y() + box.height() / 2.0);
        RealInput.click(context, InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(1);
    }
}
