package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredXrayProbe;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.CrewMapScene;
import io.github.pkeppeler.deepcharter.test.support.MineTour;
import io.github.pkeppeler.deepcharter.test.support.MineTour.Leg;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.WaypointScene;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.waypoint.WaypointMark;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;

/**
 * Evidence scenario "map-xray" for #2292: a mine dug on a real seed, two shafts with side tunnels through the great
 * hollow at the top of layer 1, and a crewmate's tunnel beside it, in the map's 3D view: whole, close, with each ore
 * choice, in the smallest window, and turned and zoomed by the mouse.
 */
public class XrayViewScenario extends EvidenceScenario {
    private static final String SEED = "deepcharter-design-tour";
    /** The first shaft, away from the colony, and the second one's way from it. */
    private static final int X = 400;

    private static final int Z = 400;
    private static final int EAST = 34;
    private static final int NORTH = 22;
    /** How far down the crewmate's tunnel lies under the ground. */
    private static final int MATE_DOWN = 120;

    private static final int TURN_FRAMES = 72;
    /** Half a degree each. */
    private static final int TURN_PIXELS = 10;

    private static final int ZOOM_STEPS = 6;

    @Override
    protected String name() {
        return "map-xray";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (MineTour tour = new MineTour();
                TestSingleplayerContext singleplayer = context.worldBuilder()
                        .setUseConsistentSettings(false)
                        .adjustSettings(state -> state.setSeed(SEED))
                        .create()) {
            awaitWorld(context);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.CREATIVE);
                player.teleportTo(server.overworld(), X + 0.5, SKY_SLAB_Y, Z + 0.5, Set.of(), 0f, 0f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            int ground = singleplayer
                    .getServer()
                    .computeOnServer(server -> MineTour.board(
                            server.overworld(),
                            server.getPlayerList().getPlayers().getFirst(),
                            X,
                            Z,
                            ScannerPods.mapParts(true)));
            WaypointScene.fit(singleplayer, ComponentTrack.MAP_XRAY);
            tour.go(
                    context,
                    singleplayer,
                    List.of(
                            Leg.head(X + EAST, ground, Z - NORTH),
                            new Leg(X + EAST, ground - 160, Z - NORTH, 2),
                            new Leg(X + EAST + 24, ground - 160, Z - NORTH, 2),
                            Leg.head(X, ground, Z),
                            new Leg(X, ground - 100, Z, 2),
                            new Leg(X - 30, ground - 100, Z, 2),
                            new Leg(X, ground - 100, Z, 2),
                            new Leg(X, ground - 150, Z, 2)));
            BlockPos mates = new BlockPos(X - 24, ground - MATE_DOWN, Z + 16);
            MockPlayer mate = CrewMapScene.mate(context, singleplayer, "Riggs", mates);
            CrewMapScene.dug(
                    singleplayer,
                    mate,
                    List.<BlockPos[]>of(
                            new BlockPos[] {mates.offset(-1, 0, -1), mates.offset(1, 70, 1)},
                            new BlockPos[] {mates.offset(-1, 0, -30), mates.offset(1, 2, 1)}));
            BlockPos vein = new BlockPos(X - 30, ground - 100, Z);
            WaypointScene.give(
                    context, singleplayer, List.of(new WaypointScene.Place("Gold", WaypointMark.DIAMOND, vein)));
            pictures(context, ground);
        }
    }

    private void pictures(ClientGameTestContext context, int ground) {
        context.getInput().resizeWindow(1280, 720);
        context.waitTicks(5);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ExploredViewScreen.class);
        ExploredViewScreen map =
                context.computeOnClient(client -> ClientSession.screen(client, ExploredViewScreen.class));
        ClientWait.until(context, "the map whole", client -> !map.loading());
        look(context, map, new BlockPos(X, ground - 90, Z), 4);
        shot(context, "01-the-flat-views");
        RealInput.key(context, InputConstants.KEY_X, 0);
        ClientWait.until(
                context,
                "the mine in 3D",
                client -> ExploredXrayProbe.triangles(map) > 0 && !ExploredXrayProbe.isBuilding(map));
        shot(context, "02-in-3d");
        look(context, map, new BlockPos(X, ground - 100, Z), 7);
        shot(context, "03-close");
        RealInput.key(context, InputConstants.KEY_O, 0);
        shot(context, "04-close-no-ore");
        RealInput.key(context, InputConstants.KEY_O, 0);
        shot(context, "05-close-all-ore");
        RealInput.key(context, InputConstants.KEY_O, 0);
        context.getInput().resizeWindow(640, 480);
        shot(context, "06-smallest-window");
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(5);
        look(context, map, new BlockPos(X, ground - 90, Z), 5);
        int[] middle = context.computeOnClient(client -> map.middle());
        int scale = context.computeOnClient(client -> client.getWindow().getGuiScale());
        context.getInput().setCursorPos(middle[0] * scale, middle[1] * scale);
        context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        for (int i = 0; i < TURN_FRAMES; i++) {
            context.getInput().moveCursor(TURN_PIXELS * scale, 0);
            context.waitTick();
            frame(context);
        }
        context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        for (int i = 0; i < ZOOM_STEPS; i++) {
            context.getInput().scroll(1);
            for (int hold = 0; hold < 4; hold++) {
                context.waitTick();
                frame(context);
            }
        }
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the map closed", client -> client.gui.screen() == null);
    }

    /** Puts {@code middle} in the middle, at a step of the flat views' zoom, and shows 3D again if it was shown. */
    private static void look(ClientGameTestContext context, ExploredViewScreen map, BlockPos middle, int zoom) {
        context.runOnClient(client -> {
            boolean in3d = ExploredXrayProbe.triangles(map) > 0;
            map.show3d(false);
            map.enlarge(1);
            map.zoomTo(zoom);
            map.moveTo(middle);
            map.show3d(in3d);
        });
    }

    private void shot(ClientGameTestContext context, String name) {
        context.waitTicks(10);
        int[] window = context.computeOnClient(client ->
                new int[] {client.getWindow().getWidth(), client.getWindow().getHeight()});
        context.takeScreenshot(
                TestScreenshotOptions.of(name).withSize(window[0], window[1]).withDestinationDir(screenshotsDir()));
    }
}
