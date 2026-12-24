package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.WaypointsScreen;
import io.github.pkeppeler.deepcharter.client.waypoint.ClientWaypoints;
import io.github.pkeppeler.deepcharter.client.waypoint.WaypointScreen;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.scanner.explored.MapFeatures;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.CrewMapScene;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.WaypointScene;
import io.github.pkeppeler.deepcharter.test.support.WaypointScene.Place;
import io.github.pkeppeler.deepcharter.test.support.WreckMarkerScene;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.waypoint.Waypoint;
import io.github.pkeppeler.deepcharter.waypoint.WaypointMark;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Add;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Remove;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Share;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.ShowCrews;
import io.github.pkeppeler.deepcharter.waypoint.Waypoints;
import java.util.List;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "crew-map" (#2290) with two players: the same mine on the pilot's map before and after the crew
 * map is fitted, in each view, the mate at work in it, a waypoint the mate shares and one the pilot does.
 */
public class CrewMapScenario extends EvidenceScenario {
    /** A window whose GUI is 320 x 240 at scale 2. */
    private static final int[] SMALL_WINDOW = {640, 480};

    private static final int ZOOM = 6;

    @Override
    protected String name() {
        return "crew-map";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            BlockPos ground = WreckMarkerScene.platform(context, singleplayer);
            WreckMarkerScene.seat(context, singleplayer);
            WaypointScene.fit(singleplayer, ComponentTrack.SCANNER);
            ClientWait.until(context, "a scan", ScannerViewScreen::opens);
            BlockPos gallery = ground.offset(44, -78, 0);
            MockPlayer mate = CrewMapScene.mate(context, singleplayer, "Riggs", gallery);
            digOwn(singleplayer, ground);
            CrewMapScene.dug(
                    singleplayer,
                    mate,
                    List.of(
                            box(ground.offset(29, -80, -1), ground.offset(31, 0, 1)),
                            box(ground.offset(30, -79, -1), ground.offset(46, -77, 1)),
                            box(ground.offset(2, -45, -1), ground.offset(30, -43, 1)),
                            box(ground.offset(-32, -90, -25), ground.offset(-30, 0, -23)),
                            box(ground.offset(-31, -70, -25), ground.offset(20, -68, -23))));
            ore(singleplayer, mate, ground);
            singleplayer.getServer().runOnServer(server -> {
                BlockPos vein = ground.offset(16, -44, 0);
                int depth = Depth.of(mate.player().level(), vein.getY());
                WaypointScene.open(mate.player());
                Waypoints.handle(
                        mate.player(),
                        new Add("Gold vein", WaypointMark.DIAMOND, new Waypoint.Spot(vein.getX(), depth, vein.getZ())));
                Waypoints.handle(mate.player(), new Share(1, true));
            });
            CrewMapScene.fit(singleplayer, false);
            CrewMapScene.awaitFitted(context, new MapFeatures(true, true, true, false, false));
            WaypointScene.give(
                    context,
                    singleplayer,
                    List.of(new Place("Great cave", WaypointMark.RING, ground.offset(-16, -60, 0))));
            quiet(context);
            BlockPos middle = ground.offset(4, -46, 0);
            Consumer<ExploredViewScreen> westEast = screen -> {
                screen.enlarge(1);
                screen.zoomTo(ZOOM);
                screen.moveTo(middle);
            };
            map(context, "crew-map-before", westEast);
            closeMap(context);
            WaypointScene.fit(singleplayer, ComponentTrack.MAP_CREW);
            ClientWait.until(
                    context,
                    "the mate's waypoint",
                    client -> ClientWaypoints.rows(client).size() == 2);
            map(context, "crew-map-west-east", westEast);
            shot(context, "crew-map-close", screen -> {
                screen.zoomTo(ZOOM + 2);
                screen.moveTo(ground.offset(24, -52, 0));
            });
            shot(context, "crew-map-ore-lava-and-a-cave", screen -> screen.moveTo(ground.offset(-24, -82, 0)));
            shot(context, "crew-map-zoom-1x", screen -> {
                screen.zoomTo(3);
                screen.moveTo(middle);
            });
            shot(context, "crew-map-zoom-quarter", screen -> screen.zoomTo(1));
            shot(context, "crew-map-from-above", screen -> {
                screen.zoomTo(ZOOM);
                screen.enlarge(3);
                screen.moveTo(middle);
            });
            shot(context, "crew-map-one-level", screen -> screen.showAllDepths(false));
            shot(context, "crew-map-north-south", screen -> {
                screen.showAllDepths(true);
                screen.enlarge(2);
            });
            context.runOnClient(client -> westEast.accept(ClientSession.screen(client, ExploredViewScreen.class)));
            // The mate digs on while the map is open.
            for (int step = 1; step <= 20; step++) {
                BlockPos next = gallery.offset(2 + step, 0, 0);
                CrewMapScene.dug(
                        singleplayer, mate, List.<BlockPos[]>of(box(next.offset(0, -1, -1), next.offset(0, 1, 1))));
                singleplayer
                        .getServer()
                        .runOnServer(
                                server -> mate.player().teleportTo(next.getX() + 0.5, next.getY(), next.getZ() + 0.5));
                tickFrames(context, 4);
            }
            screen(context, "crew-map-dug-on");
            context.clickScreenButton("screen.deepcharter.waypoints.open");
            ClientWait.screen(context, WaypointsScreen.class);
            screen(context, "crew-map-list");
            int[] window = context.computeOnClient(client ->
                    new int[] {client.getWindow().getWidth(), client.getWindow().getHeight()});
            resize(context, SMALL_WINDOW);
            screen(context, "crew-map-list-keep-small-window");
            resize(context, window);
            context.clickScreenButton("screen.deepcharter.waypoints.keep");
            context.waitTicks(5); // tick-wait: the server answers
            screen(context, "crew-map-list-kept");
            context.runOnClient(client -> ClientWaypoints.rows(client)
                    .getFirst()
                    .edit()
                    .orElseThrow()
                    .accept(ClientSession.screen(client, WaypointsScreen.class)));
            ClientWait.screen(context, WaypointScreen.class);
            context.clickScreenButton("screen.deepcharter.waypoints.share");
            context.waitTicks(5); // tick-wait: the server answers
            screen(context, "crew-map-shared");
            resize(context, SMALL_WINDOW);
            screen(context, "crew-map-shared-small-window");
            context.getInput().pressKey(InputConstants.KEY_ESCAPE);
            ClientWait.screen(context, WaypointsScreen.class);
            screen(context, "crew-map-list-small-window");
            context.getInput().pressKey(InputConstants.KEY_ESCAPE);
            ClientWait.screen(context, ExploredViewScreen.class);
            shot(context, "crew-map-small-window", westEast);
            resize(context, window);
            twoMates(context, singleplayer, ground, gallery);
            closeMap(context);
            handbook(context);
            inTheWorld(context, singleplayer, ground);
        }
    }

    private static void resize(ClientGameTestContext context, int[] window) {
        context.getInput().resizeWindow(window[0], window[1]);
        context.waitTicks(5); // tick-wait: the window's new size reaches the screen
    }

    /** Two mates side by side, one with the longest name there is; one at the view's edge; and the two outlines. */
    private void twoMates(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos ground, BlockPos gallery) {
        BlockPos riggs = gallery.offset(22, 0, 0);
        CrewMapScene.mate(context, singleplayer, "Quartermaster_XL", riggs.offset(-5, 0, 0));
        shot(context, "crew-map-two-mates", screen -> screen.moveTo(riggs.offset(-20, 12, 0)));
        shot(context, "crew-map-mate-at-the-edge", screen -> screen.moveTo(riggs.offset(-67, 20, 0)));
        // Cut between the two tunnels: the player's own to the south, the crew's to the north.
        shot(context, "crew-map-outlines", screen -> {
            screen.zoomTo(ZOOM + 2);
            screen.moveTo(ground.offset(-14, -64, -12));
        });
    }

    /** The handbook's scanner controls, at the sheet with the crew map's row. */
    private void handbook(ClientGameTestContext context) {
        List<HandbookPage> pages = context.computeOnClient(ShippedHandbook::everyChapterFull);
        context.setScreen(() -> new HandbookScreen(pages, id -> true, id -> {}, List.of()));
        ClientWait.screen(context, HandbookScreen.class);
        context.getInput().setCursorPos(-10_000, -10_000);
        context.runOnClient(client -> {
            HandbookScreen screen = ClientSession.screen(client, HandbookScreen.class);
            for (int turned = 0; turned < 500; turned++) {
                for (int tick = 0; tick < HandbookScreenTuning.current().flipTicks(); tick++) {
                    screen.tick();
                }
                if (DrawnText.of(screen).stream().anyMatch(drawn -> drawn.text().contains("slanted"))) {
                    return;
                }
                screen.keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, 0, 0));
            }
            throw new AssertionError("the book has no sheet that names the slanted lines");
        });
        screen(context, "crew-map-handbook");
        context.setScreen(() -> null);
    }

    /** The mate's waypoint through the rock, on foot after the ride. */
    private void inTheWorld(ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos ground) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = WreckMarkerScene.player(server);
            PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
            player.stopRiding();
            pod.discard();
            // Its copy was kept, and theirs hidden with that: theirs alone is what this shows.
            Waypoints.handle(player, new Remove(2));
            Waypoints.handle(player, new ShowCrews(1, true));
        });
        ClientWait.until(
                context,
                "the player on foot",
                client -> ClientSession.player(client).getVehicle() == null);
        WreckMarkerScene.face(context, singleplayer, ground, -90, 62);
        screen(context, "crew-map-in-the-world");
    }

    /** Rock that the mate scanned, off their tunnel: ore in it, a pool of lava and a cave. */
    private static void ore(TestSingleplayerContext singleplayer, MockPlayer mate, BlockPos ground) {
        singleplayer.getServer().runOnServer(server -> {
            BlockPos middle = ground.offset(-24, -82, 0);
            Reading rock = new Reading(Reading.Kind.ROCK, LayerBlocks.GREEN_SHALE.defaultBlockState());
            Reading gold = new Reading(Reading.Kind.ORE, Blocks.GOLD_ORE.defaultBlockState());
            ExploredProbe.shown(mate.player(), around(middle, 14, 9), rock);
            for (int vein = 0; vein < 6; vein++) {
                ExploredProbe.shown(
                        mate.player(), around(middle.offset(5 * vein - 12, vein % 3 * 5 - 5, 0), 1, 0), gold);
            }
            ExploredProbe.shown(mate.player(), around(middle.offset(7, -6, 0), 4, 1), ExploredProbe.lava());
            ExploredProbe.shown(mate.player(), around(middle.offset(-4, 0, 0), 5, 2), Reading.OPEN);
        });
    }

    private static Iterable<BlockPos> around(BlockPos middle, int across, int up) {
        return BlockPos.betweenClosed(middle.offset(-across, -up, 0), middle.offset(across, up, 0));
    }

    private static BlockPos[] box(BlockPos from, BlockPos to) {
        return new BlockPos[] {from, to};
    }

    /** The pilot's own shaft and tunnel. */
    private static void digOwn(TestSingleplayerContext singleplayer, BlockPos ground) {
        singleplayer.getServer().runOnServer(server -> {
            for (BlockPos[] box : List.of(
                    box(ground.offset(-1, -62, -1), ground.offset(1, 0, 1)),
                    box(ground.offset(-22, -61, -1), ground.offset(0, -59, 1)))) {
                ExploredProbe.dug(WreckMarkerScene.player(server), BlockPos.betweenClosed(box[0], box[1]));
            }
        });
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
        context.waitTicks(12); // tick-wait: the screen draws, and the places of the crew arrive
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
