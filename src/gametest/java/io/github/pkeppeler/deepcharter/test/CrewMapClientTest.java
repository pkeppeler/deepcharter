package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.ui.WaypointRow;
import io.github.pkeppeler.deepcharter.client.ui.WaypointsScreen;
import io.github.pkeppeler.deepcharter.client.waypoint.ClientWaypoints;
import io.github.pkeppeler.deepcharter.client.waypoint.WaypointScreen;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.scanner.explored.MapFeatures;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.CrewMapScene;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.WaypointScene;
import io.github.pkeppeler.deepcharter.test.support.WreckMarkerScene;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.waypoint.Waypoint;
import io.github.pkeppeler.deepcharter.waypoint.WaypointMark;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Add;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Remove;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Share;
import io.github.pkeppeler.deepcharter.waypoint.Waypoints;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Client GameTest for the crew map (#2290) with a second player: whose ground is whose under the pointer, where the
 * mate is, that the player's own ground stays theirs, a waypoint the mate shares and one the player does, and what is
 * left when the mate is off the charter.
 */
public class CrewMapClientTest implements FabricClientGameTest {
    /** A window whose GUI is 320 x 240 at scale 2. */
    private static final int[] SMALL_WINDOW = {640, 480};

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            BlockPos ground = WreckMarkerScene.platform(context, singleplayer);
            WreckMarkerScene.seat(context, singleplayer);
            BlockPos spot = ground.offset(24, -40, 0);
            MockPlayer mate = CrewMapScene.mate(context, singleplayer, "Riggs", spot);
            BlockPos crews = ground.offset(10, -20, 0);
            BlockPos both = ground.offset(-10, -20, 0);
            CrewMapScene.dug(singleplayer, mate, List.of(box(crews), box(both)));
            singleplayer
                    .getServer()
                    .runOnServer(server -> ExploredProbe.dug(
                            WreckMarkerScene.player(server), BlockPos.betweenClosed(box(both)[0], box(both)[1])));

            CrewMapScene.fit(singleplayer, false);
            CrewMapScene.awaitFitted(context, new MapFeatures(true, true, true, false, false));
            withoutThePart(context, ground, crews, both);
            WaypointScene.fit(singleplayer, ComponentTrack.MAP_CREW);
            CrewMapScene.awaitFitted(context, new MapFeatures(true, true, true, true, false));
            withThePart(context, singleplayer, mate, ground, crews, both, spot);
            // Off the ground they dug, so its icon does not lie over it.
            aMatesWaypointIsKept(context, singleplayer, mate, crews.offset(0, 10, 0));
            aPodWithoutThePartShowsNone(context, singleplayer, ground, crews, both);
            theirOwnIsShared(context, singleplayer);
            whoIsRemovedTakesTheirGround(context, singleplayer, mate, crews, both);
        }
    }

    private static BlockPos[] box(BlockPos middle) {
        return new BlockPos[] {middle.offset(-2, -2, -2), middle.offset(2, 2, 2)};
    }

    private static void withoutThePart(ClientGameTestContext context, BlockPos ground, BlockPos crews, BlockPos both) {
        ExploredViewScreen map = openMap(context, ground);
        String own = hover(context, map, both);
        require(own.startsWith("Open") && !own.contains("crew's"), "the player's own ground, got " + own);
        require(hover(context, map, crews).equals("nothing"), "none of the mate's without the part");
        require(!labels(context, map).contains("Riggs"), "nor their name");
        closeMap(context);
    }

    private static void withThePart(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            MockPlayer mate,
            BlockPos ground,
            BlockPos crews,
            BlockPos both,
            BlockPos spot) {
        ExploredViewScreen map = openMap(context, ground);
        ClientWait.until(
                context,
                "the mate's ground",
                client -> !hoverOn(map, map.onScreen(crews)).equals("nothing"));
        String theirs = hover(context, map, crews);
        require(theirs.contains("crew's"), "ground only the crew explored says so, got " + theirs);
        String own = hover(context, map, both);
        require(!own.contains("crew's"), "what the player explored too is theirs, got " + own);
        ClientWait.until(context, "the mate's name", client -> map.labels().contains("Riggs"));
        String under = hover(context, map, spot);
        int depth = singleplayer
                .getServer()
                .computeOnServer(
                        server -> Depth.of(WreckMarkerScene.player(server).level(), spot.getY()));
        require(under.startsWith("Riggs ") && under.contains("" + depth), "the mate under the pointer, got " + under);
        context.runOnClient(client -> map.moveTo(ground.offset(0, -20, 14)));
        context.waitTicks(3);
        String outlined = hover(context, map, crews);
        require(outlined.contains("crew's"), "so does the outline of a tunnel only they know, got " + outlined);
        require(!hover(context, map, both).contains("crew's"), "and not that of one the player knows too");
        aMarkOnTheOutlineIsInTheirTunnel(context, singleplayer, map, crews);
        Collection<String> away = labels(context, map);
        require(away.contains("Riggs, 14 M NORTH"), "off the cut they say how far, got " + away);
        aRightClickOnAFigureMarksTheMate(context, singleplayer, map, mate, crews, spot);
        context.runOnClient(client -> {
            map.moveTo(ground);
            map.enlarge(3);
        });
        context.waitTicks(3);
        require(labels(context, map).contains("Riggs"), "from above too, got " + labels(context, map));
        hintIsTrueAtEachZoom(context, map);
        fitsTheSmallestGui(context, map);
        closeMap(context);
    }

    /** A right click on the outline marks the mate's tunnel, which the line under the map names, not the cut. */
    private static void aMarkOnTheOutlineIsInTheirTunnel(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            ExploredViewScreen map,
            BlockPos crews) {
        ScreenRectangle box = context.computeOnClient(client -> map.onScreen(crews));
        ClientCursor.moveTo(context, box.left() + box.width() / 2.0, box.top() + box.height() / 2.0);
        RealInput.click(context, InputConstants.MOUSE_BUTTON_RIGHT);
        ClientWait.screen(context, WaypointScreen.class);
        clickButton(context, "SAVE");
        ClientWait.screen(context, ExploredViewScreen.class);
        ClientWait.until(
                context, "the waypoint", client -> ClientWaypoints.rows(client).size() == 1);
        Waypoint placed = WaypointScene.state(singleplayer).waypoints().getFirst();
        int depth = singleplayer
                .getServer()
                .computeOnServer(
                        server -> Depth.of(WreckMarkerScene.player(server).level(), crews.getY()));
        Waypoint.Spot spot = placed.spot();
        require(
                Math.abs(spot.x() - crews.getX()) <= 2
                        && Math.abs(spot.depth() - depth) <= 2
                        && Math.abs(spot.z() - crews.getZ()) <= 2,
                "the waypoint should lie in the mate's tunnel round " + crews + ", it is at " + spot);
        WaypointScene.ask(context, singleplayer, new Remove(placed.id()));
        ClientCursor.moveTo(context, 0, 0);
        context.waitTicks(3);
    }

    /** A right click on a mate's figure marks where they stand, not the tunnel their outline is of behind them. */
    private static void aRightClickOnAFigureMarksTheMate(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            ExploredViewScreen map,
            MockPlayer mate,
            BlockPos crews,
            BlockPos spot) {
        BlockPos stands = crews.offset(0, 0, -6);
        singleplayer
                .getServer()
                .runOnServer(
                        server -> mate.player().teleportTo(stands.getX() + 0.5, stands.getY(), stands.getZ() + 0.5));
        ClientWait.until(
                context, "the mate over their tunnel", client -> map.labels().contains("Riggs, 20 M NORTH"));
        ScreenRectangle box = context.computeOnClient(client -> map.onScreen(stands));
        ClientCursor.moveTo(context, box.left() + box.width() / 2.0, box.top() + box.height() / 2.0);
        RealInput.click(context, InputConstants.MOUSE_BUTTON_RIGHT);
        ClientWait.screen(context, WaypointScreen.class);
        clickButton(context, "SAVE");
        ClientWait.screen(context, ExploredViewScreen.class);
        ClientWait.until(
                context, "the waypoint", client -> ClientWaypoints.rows(client).size() == 1);
        Waypoint placed = WaypointScene.state(singleplayer).waypoints().getFirst();
        require(
                placed.spot().x() == stands.getX() && placed.spot().z() == stands.getZ(),
                "the waypoint should be at the mate's block " + stands + ", it is at " + placed.spot());
        WaypointScene.ask(context, singleplayer, new Remove(placed.id()));
        ClientCursor.moveTo(context, 0, 0);
        singleplayer
                .getServer()
                .runOnServer(server -> mate.player().teleportTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5));
        context.waitTicks(20); // tick-wait: the mate's place goes out twice a second
    }

    /** The hint says how the crew's ground is drawn: with lines, or far out in one colour. */
    private static void hintIsTrueAtEachZoom(ClientGameTestContext context, ExploredViewScreen map) {
        for (int step = 11; step >= 2; step--) {
            int zoom = step;
            String all = context.computeOnClient(client -> {
                map.zoomTo(zoom);
                return String.join(
                        "\n",
                        DrawnText.of(map, -1, -1).stream()
                                .map(DrawnText.Drawn::text)
                                .toList());
            });
            // From the sixth size on a block is three pixels or more.
            boolean lines = zoom >= 5;
            require(
                    all.contains("Stripes, dashes: crew's") == lines && all.contains("Orange: your crew's") == !lines,
                    "the hint at size " + zoom + ": " + all);
        }
        context.runOnClient(client -> map.zoomTo(5));
    }

    private static void fitsTheSmallestGui(ClientGameTestContext context, ExploredViewScreen map) {
        int[] window = context.computeOnClient(client ->
                new int[] {client.getWindow().getWidth(), client.getWindow().getHeight()});
        context.getInput().resizeWindow(SMALL_WINDOW[0], SMALL_WINDOW[1]);
        context.waitTicks(5); // tick-wait: the window's new size reaches the screen
        List<int[]> lines = context.computeOnClient(client -> map.lineWidths());
        hintIsTrueAtEachZoom(context, map);
        context.takeScreenshot("crew-map-small");
        context.getInput().resizeWindow(window[0], window[1]);
        context.waitTicks(5); // tick-wait: as above
        lines.forEach(line -> require(line[0] <= line[1], "a line of " + line[0] + " in " + line[1]));
    }

    /** With the map's list: the mate's row says whose it is, and KEEP puts a copy among the player's own. */
    private static void aMatesWaypointIsKept(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, MockPlayer mate, BlockPos vein) {
        singleplayer.getServer().runOnServer(server -> {
            int depth = Depth.of(mate.player().level(), vein.getY());
            Waypoint.Spot spot = new Waypoint.Spot(vein.getX(), depth, vein.getZ());
            WaypointScene.open(mate.player());
            Waypoints.handle(mate.player(), new Add("Gold vein", WaypointMark.DIAMOND, spot));
            Waypoints.handle(mate.player(), new Share(1, true));
        });
        ClientWait.until(
                context,
                "the mate's waypoint",
                client -> names(ClientWaypoints.rows(client)).contains("Gold vein, by Riggs"));
        List<String> world = context.computeOnClient(client -> ClientWaypoints.rows(client).stream()
                .flatMap(row -> row.target().stream())
                .map(target -> target.name().getString())
                .toList());
        require(world.contains("Gold vein, by Riggs"), "the marker in the world says whose it is, got " + world);
        openMap(context, vein);
        clickButton(context, "WAYPOINTS");
        ClientWait.screen(context, WaypointsScreen.class);
        context.takeScreenshot("crew-map-list");
        clickButton(context, "KEEP");
        ClientWait.until(
                context,
                "a copy of the player's own, and the mate's hidden",
                client -> names(ClientWaypoints.rows(client)).contains("Gold vein")
                        && ClientWaypoints.rows(client).stream()
                                .anyMatch(row -> row.keep().isPresent() && !row.shown()));
        context.waitTicks(2);
        context.runOnClient(client -> require(
                !ClientChecks.button(ClientSession.screen(client, Screen.class), "KEPT").active,
                "with a copy made there is nothing more to press"));
        context.takeScreenshot("crew-map-kept");
        context.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ClientWait.screen(context, ExploredViewScreen.class);
        closeMap(context);
    }

    /** In a pod without the part none of the crew's ground is drawn, and back in one with it it is there at once. */
    private static void aPodWithoutThePartShowsNone(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            BlockPos ground,
            BlockPos crews,
            BlockPos both) {
        for (boolean crewMap : new boolean[] {false, true}) {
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
            WreckMarkerScene.seat(context, singleplayer);
            CrewMapScene.fit(singleplayer, crewMap);
            CrewMapScene.awaitFitted(context, new MapFeatures(true, true, true, crewMap, false));
            ExploredViewScreen map = openMap(context, ground);
            require(!hover(context, map, both).equals("nothing"), "the player's own ground in either pod");
            boolean shown = !hover(context, map, crews).equals("nothing");
            require(shown == crewMap, "the crew's ground with the part alone: " + crewMap + ", shown " + shown);
            context.runOnClient(client -> map.enlarge(3));
            context.waitTicks(3);
            context.takeScreenshot("crew-map-above-" + (crewMap ? "with" : "without"));
            closeMap(context);
        }
    }

    /** The switch on the waypoint's own screen shares it, and takes it back. */
    private static void theirOwnIsShared(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        openMap(context, BlockPos.ZERO);
        clickButton(context, "WAYPOINTS");
        ClientWait.screen(context, WaypointsScreen.class);
        clickButton(context, "Gold vein");
        ClientWait.screen(context, WaypointScreen.class);
        clickButton(context, "SHARE");
        ClientWait.until(
                context,
                "it shared",
                client -> ClientChecks.visibleWidgets(ClientSession.screen(client, Screen.class)).stream()
                        .anyMatch(widget -> widget.getMessage().getString().equals("SHARED")));
        context.waitTicks(2);
        context.takeScreenshot("crew-map-shared");
        clickButton(context, "CANCEL");
        ClientWait.screen(context, WaypointsScreen.class);
        context.waitTicks(2);
        context.takeScreenshot("crew-map-list-shared");
        List<String> rows = context.computeOnClient(
                client -> ClientChecks.visibleWidgets(ClientSession.screen(client, Screen.class)).stream()
                        .map(widget -> widget.getMessage().getString())
                        .toList());
        require(rows.contains("Gold vein · shared"), "the list says which is shared, got " + rows);
        clickButton(context, "Gold vein · shared");
        ClientWait.screen(context, WaypointScreen.class);
        clickButton(context, "SHARED");
        ClientWait.until(
                context,
                "it private again",
                client -> ClientChecks.visibleWidgets(ClientSession.screen(client, Screen.class)).stream()
                        .anyMatch(widget -> widget.getMessage().getString().equals("SHARE")));
        clickButton(context, "CANCEL");
        ClientWait.screen(context, WaypointsScreen.class);
        context.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ClientWait.screen(context, ExploredViewScreen.class);
        closeMap(context);
        require(WaypointScene.state(singleplayer).waypoints().size() == 1, "sharing makes no other of it");
    }

    private static void whoIsRemovedTakesTheirGround(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            MockPlayer mate,
            BlockPos crews,
            BlockPos both) {
        ExploredViewScreen map = openMap(context, both);
        singleplayer.getServer().runOnServer(server -> {
            if (Charters.remove(
                            server,
                            WreckMarkerScene.player(server).getUUID(),
                            mate.player().getUUID())
                    .isPresent()) {
                throw new AssertionError("the Director should remove the mate");
            }
        });
        ClientWait.until(
                context,
                "the mate's ground gone",
                client -> hoverOn(map, map.onScreen(crews)).equals("nothing")
                        && !map.labels().contains("Riggs"));
        context.waitTicks(3);
        require(hover(context, map, both).startsWith("Open"), "the player's own is as it was");
        ClientWait.until(
                context,
                "their waypoint gone, the copy kept",
                client -> names(ClientWaypoints.rows(client)).equals(List.of("Gold vein")));
        closeMap(context);
    }

    private static List<String> names(List<WaypointRow> rows) {
        return rows.stream().map(row -> row.name().getString()).toList();
    }

    /** Opens the map on the view west to east, cut at {@code middle}, and waits until it is whole. */
    private static ExploredViewScreen openMap(ClientGameTestContext context, BlockPos middle) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ExploredViewScreen.class);
        ExploredViewScreen map =
                context.computeOnClient(client -> ClientSession.screen(client, ExploredViewScreen.class));
        ClientWait.until(context, "the map whole", client -> !map.loading());
        context.runOnClient(client -> {
            map.enlarge(1);
            map.moveTo(middle);
        });
        context.waitTicks(3);
        return map;
    }

    private static void closeMap(ClientGameTestContext context) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the map closed", client -> client.gui.screen() == null);
    }

    private static Collection<String> labels(ClientGameTestContext context, ExploredViewScreen map) {
        return context.computeOnClient(client -> map.labels());
    }

    private static String hover(ClientGameTestContext context, ExploredViewScreen map, BlockPos pos) {
        return context.computeOnClient(client -> hoverOn(map, map.onScreen(pos)));
    }

    private static String hoverOn(ExploredViewScreen map, ScreenRectangle box) {
        Optional<Component> line = map.hover(box.left() + box.width() / 2.0, box.top() + box.height() / 2.0);
        return line.map(Component::getString).orElse("nothing");
    }

    private static void clickButton(ClientGameTestContext context, String label) {
        ClientChecks.Box box = context.computeOnClient(
                client -> ClientChecks.Box.of(ClientChecks.button(ClientSession.screen(client, Screen.class), label)));
        ClientCursor.moveTo(context, box.x() + box.width() / 2.0, box.y() + box.height() / 2.0);
        RealInput.click(context, InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(1);
    }
}
