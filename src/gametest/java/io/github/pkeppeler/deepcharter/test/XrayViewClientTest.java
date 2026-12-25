package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredXrayProbe;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayOre;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayOreFile;
import io.github.pkeppeler.deepcharter.client.waypoint.WaypointScreen;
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
import io.github.pkeppeler.deepcharter.test.support.WaypointScene;
import io.github.pkeppeler.deepcharter.test.support.WreckMarkerScene;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Client GameTest for the explored mine in 3D (#2292) on the map: only with its part, by its key and its buttons, what
 * lies under the pointer, that a click moves the crosshair of the flat views, the drags and the wheel, the ore choice,
 * and a machine that cannot draw it.
 */
public class XrayViewClientTest implements FabricClientGameTest {
    /** A window whose GUI is 320 x 240 at scale 2. */
    private static final int[] SMALL_WINDOW = {640, 480};

    /** The narrowest that shows the small views too: a GUI of 427 x 240 at scale 2. */
    private static final int[] WITH_THREE_VIEWS = {854, 480};

    /** As far off along both axes as gives a place long numbers. */
    private static final int FAR_OFF = -29_000;

    private static final int DRAG = 30;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            BlockPos ground = WreckMarkerScene.platform(context, singleplayer);
            WreckMarkerScene.seat(context, singleplayer);
            BlockPos own = ground.offset(-20, -20, 0);
            BlockPos crews = ground.offset(20, -20, 0);
            MockPlayer mate = CrewMapScene.mate(context, singleplayer, "Riggs", crews);
            CrewMapScene.dug(singleplayer, mate, List.<BlockPos[]>of(tunnel(crews)));
            singleplayer
                    .getServer()
                    .runOnServer(server -> ExploredProbe.dug(
                            WreckMarkerScene.player(server), BlockPos.betweenClosed(tunnel(own)[0], tunnel(own)[1])));
            CrewMapScene.fit(singleplayer, true);
            CrewMapScene.awaitFitted(context, new MapFeatures(true, true, true, true, false));
            notWithoutThePart(context, ground);
            WaypointScene.fit(singleplayer, ComponentTrack.MAP_XRAY);
            CrewMapScene.awaitFitted(context, new MapFeatures(true, true, true, true, true));

            ExploredViewScreen map = openMap(context, ground.below(20));
            show(context, map);
            context.takeScreenshot("xray-view");
            whatIsUnderThePointer(context, map, own, crews);
            turnsPansAndZooms(context, map, own);
            aWaypointIsMarkedAndTheViewStays(context, map, own);
            oreIsChosenAndKept(context, map);
            backToTheFlatViews(context, map);
            fitsTheSmallestGui(context, map);
            aRefusalLeavesTheFlatViews(context, map);
        } finally {
            context.runOnClient(client -> XrayOreFile.shared().save(XrayOre.FIRST));
        }
    }

    private static BlockPos[] tunnel(BlockPos middle) {
        return new BlockPos[] {middle.offset(-12, -1, -1), middle.offset(12, 1, 1)};
    }

    private static void notWithoutThePart(ClientGameTestContext context, BlockPos ground) {
        ExploredViewScreen map = openMap(context, ground);
        RealInput.key(context, InputConstants.KEY_X, 0);
        context.waitTicks(3);
        require(triangles(context, map) == 0, "a pod without the part drew the mine in 3D");
        require(!text(context, map).contains("X 3D"), "the map offers a view the pod has no part for");
        closeMap(context);
    }

    private static void show(ClientGameTestContext context, ExploredViewScreen map) {
        RealInput.key(context, InputConstants.KEY_X, 0);
        ClientWait.until(
                context,
                "the mine in 3D",
                client -> ExploredXrayProbe.triangles(map) > 0 && !ExploredXrayProbe.isBuilding(map));
        context.waitTicks(3);
        String text = text(context, map);
        require(text.contains("3D ·") && text.contains("X FLAT"), "the view and its button say 3D, got " + text);
        require(text.contains("Right-drag turns"), "the hints name the controls, got " + text);
    }

    private static void whatIsUnderThePointer(
            ClientGameTestContext context, ExploredViewScreen map, BlockPos own, BlockPos crews) {
        String mine = hover(context, map, own);
        require(mine.startsWith("Open") && !mine.contains("crew's"), "the player's tunnel, got " + mine);
        String theirs = hover(context, map, crews.west(8));
        require(theirs.startsWith("Open") && theirs.contains("crew's"), "the mate's tunnel, got " + theirs);
        String mate = hover(context, map, crews);
        require(mate.startsWith("Riggs"), "the mate in it, got " + mate);
        require(context.computeOnClient(client -> map.labels()).contains("Riggs"), "the mate's name");
        String nothing = context.computeOnClient(client ->
                map.hover(map.middle()[0], 40).map(Component::getString).orElse("nothing"));
        require(nothing.equals("nothing"), "the dark over the mine, got " + nothing);

        pointAt(context, map, own.west(6));
        RealInput.click(context, InputConstants.MOUSE_BUTTON_LEFT);
        BlockPos crosshair = context.computeOnClient(client -> map.crosshair());
        require(
                Math.abs(crosshair.getX() - own.getX() + 6) <= 2
                        && Math.abs(crosshair.getY() - own.getY()) <= 1
                        && Math.abs(crosshair.getZ() - own.getZ()) <= 1,
                "a click in the tunnel at " + own.west(6) + " put the crosshair at " + crosshair);
    }

    private static void turnsPansAndZooms(ClientGameTestContext context, ExploredViewScreen map, BlockPos own) {
        float[] before = look(context, map);
        BlockPos crosshair = context.computeOnClient(client -> map.crosshair());
        drag(context, map, InputConstants.MOUSE_BUTTON_RIGHT);
        float[] turned = look(context, map);
        require(turned[0] != before[0] && turned[2] == before[2], "a right drag should turn the view and no more");
        require(
                context.computeOnClient(client -> client.gui.screen()) == map,
                "a right drag should not open the waypoint screen");

        int left = context.computeOnClient(client -> map.onScreen(own).left());
        drag(context, map, InputConstants.MOUSE_BUTTON_LEFT);
        int moved = context.computeOnClient(client -> map.onScreen(own).left()) - left;
        require(Math.abs(moved - DRAG) <= DRAG / 3, "a drag of " + DRAG + " should pan by it, not " + moved);
        require(look(context, map)[0] == turned[0], "a drag should not turn the view");
        require(crosshair.equals(context.computeOnClient(client -> map.crosshair())), "a drag moved the crosshair");

        ScreenRectangle at = pointAt(context, map, own);
        RealInput.scroll(context, 1);
        require(look(context, map)[2] < turned[2], "the wheel should go nearer");
        ScreenRectangle after = context.computeOnClient(client -> map.onScreen(own));
        require(
                Math.abs(after.left() - at.left()) <= 4 && Math.abs(after.top() - at.top()) <= 4,
                "the place under the pointer went from " + at + " to " + after);
        RealInput.scroll(context, -1);
    }

    private static void drag(ClientGameTestContext context, ExploredViewScreen map, int button) {
        int scale = context.computeOnClient(client -> client.getWindow().getGuiScale());
        int[] middle = context.computeOnClient(client -> map.middle());
        ClientCursor.moveTo(context, middle[0], middle[1]);
        context.getInput().holdMouse(button);
        context.waitTick();
        // A first step past what still counts as a click.
        for (int i = 0; i < DRAG / 5; i++) {
            context.getInput().moveCursor(5 * scale, 0);
            context.waitTick();
        }
        context.getInput().releaseMouse(button);
        context.waitTick();
    }

    private static void aWaypointIsMarkedAndTheViewStays(
            ClientGameTestContext context, ExploredViewScreen map, BlockPos own) {
        float[] before = look(context, map);
        pointAt(context, map, own);
        RealInput.click(context, InputConstants.MOUSE_BUTTON_RIGHT);
        ClientWait.screen(context, WaypointScreen.class);
        clickButton(context, "SAVE");
        ClientWait.screen(context, ExploredViewScreen.class);
        ClientWait.until(
                context,
                "the mine in 3D again",
                client -> ExploredXrayProbe.triangles(map) > 0 && !ExploredXrayProbe.isBuilding(map));
        context.waitTicks(3);
        require(look(context, map)[2] == before[2], "the view should be as it was left");
        String mark = hover(context, map, own);
        require(mark.contains("Waypoint"), "the waypoint under the pointer, got " + mark);
    }

    private static void oreIsChosenAndKept(ClientGameTestContext context, ExploredViewScreen map) {
        require(text(context, map).contains("O ORE: NEAR"), "the ore near space shows at first");
        RealInput.key(context, InputConstants.KEY_O, 0);
        require(text(context, map).contains("O ORE: NONE"), "O goes on to none");
        clickButton(context, "O ORE: NONE");
        require(text(context, map).contains("O ORE: ALL"), "and the button on to all");
        require(text(context, map).contains("All the ore"), "under the pointer it says what that shows");
        closeMap(context);
        ExploredViewScreen again = openMap(context, BlockPos.ZERO);
        show(context, again);
        require(text(context, again).contains("O ORE: ALL"), "the choice stays for the next visit");
    }

    private static void backToTheFlatViews(ClientGameTestContext context, ExploredViewScreen before) {
        ExploredViewScreen map = current(context);
        require(map != before, "the map was opened again");
        clickButton(context, "X FLAT");
        require(text(context, map).contains("X 3D"), "the button should show the flat view");
        clickButton(context, "X 3D");
        require(text(context, map).contains("X FLAT"), "and the mine in 3D again");
        RealInput.key(context, InputConstants.KEY_2, 0);
        require(context.computeOnClient(client -> map.large()) == 2, "2 is the second flat view");
        require(text(context, map).contains("X 3D"), "a flat view's key should leave 3D");
    }

    private static void fitsTheSmallestGui(ClientGameTestContext context, ExploredViewScreen before) {
        ExploredViewScreen map = current(context);
        require(map != before, "the map was opened again");
        int[] window = context.computeOnClient(client ->
                new int[] {client.getWindow().getWidth(), client.getWindow().getHeight()});
        // With all three views the large one is narrower than the whole of the smallest window.
        for (int[] size : new int[][] {WITH_THREE_VIEWS, SMALL_WINDOW}) {
            context.getInput().resizeWindow(size[0], size[1]);
            context.waitTicks(5); // tick-wait: the window's new size reaches the screen
            for (int view = 1; view <= 3; view++) {
                int now = view;
                context.runOnClient(client -> {
                    map.enlarge(now);
                    map.moveTo(new BlockPos(FAR_OFF, map.crosshair().getY(), FAR_OFF));
                });
                fits(context, map, size[0] + " wide, flat view " + view);
            }
            context.runOnClient(client -> map.show3d(true));
            for (int choice = 0; choice < XrayOre.values().length; choice++) {
                RealInput.key(context, InputConstants.KEY_O, 0);
                for (int turn = 0; turn < 8; turn++) {
                    context.runOnClient(client -> ExploredXrayProbe.turn(map, 45));
                    fits(context, map, size[0] + " wide, 3D, ore choice " + choice + ", turn " + turn);
                }
            }
        }
        context.waitTicks(3);
        context.takeScreenshot("xray-view-small");
        context.getInput().resizeWindow(window[0], window[1]);
        context.waitTicks(5); // tick-wait: as above
    }

    private static void fits(ClientGameTestContext context, ExploredViewScreen map, String what) {
        context.computeOnClient(client -> map.lineWidths())
                .forEach(line -> require(line[0] <= line[1], what + ": a line of " + line[0] + " in " + line[1]));
    }

    private static void aRefusalLeavesTheFlatViews(ClientGameTestContext context, ExploredViewScreen before) {
        ExploredViewScreen map = current(context);
        require(map != before, "the map was opened again");
        context.runOnClient(client -> ExploredXrayProbe.refuse(map));
        context.waitTicks(3);
        String text = text(context, map);
        require(text.contains("CANNOT DRAW IT IN 3D"), "the map says why there is no 3D, got " + text);
        require(text.contains("ABOVE ·") && !text.contains("X FLAT"), "and shows the flat view, got " + text);
        context.takeScreenshot("xray-view-refused");
        closeMap(context);
    }

    private static ExploredViewScreen current(ClientGameTestContext context) {
        return context.computeOnClient(client -> ClientSession.screen(client, ExploredViewScreen.class));
    }

    private static ExploredViewScreen openMap(ClientGameTestContext context, BlockPos middle) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ExploredViewScreen.class);
        ExploredViewScreen map = current(context);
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

    private static int triangles(ClientGameTestContext context, ExploredViewScreen map) {
        return context.computeOnClient(client -> ExploredXrayProbe.triangles(map));
    }

    private static float[] look(ClientGameTestContext context, ExploredViewScreen map) {
        return context.computeOnClient(client -> ExploredXrayProbe.look(map));
    }

    /** All that the map says with the cursor where it is, the labels of its buttons too. */
    private static String text(ClientGameTestContext context, ExploredViewScreen map) {
        return context.computeOnClient(client -> Stream.concat(
                        DrawnText.atCursor(map).stream().map(DrawnText.Drawn::text),
                        ClientChecks.visibleWidgets(map).stream()
                                .map(widget -> widget.getMessage().getString()))
                .collect(Collectors.joining(" | ")));
    }

    private static ScreenRectangle pointAt(ClientGameTestContext context, ExploredViewScreen map, BlockPos pos) {
        ScreenRectangle at = context.computeOnClient(client -> map.onScreen(pos));
        ClientCursor.moveTo(context, at.left() + 0.5, at.top() + 0.5);
        return at;
    }

    private static String hover(ClientGameTestContext context, ExploredViewScreen map, BlockPos pos) {
        return context.computeOnClient(client -> {
            ScreenRectangle at = map.onScreen(pos);
            return map.hover(at.left() + 0.5, at.top() + 0.5)
                    .map(Component::getString)
                    .orElse("nothing");
        });
    }

    private static void clickButton(ClientGameTestContext context, String label) {
        ClientChecks.Box box = context.computeOnClient(
                client -> ClientChecks.Box.of(ClientChecks.button(ClientSession.screen(client, Screen.class), label)));
        ClientCursor.moveTo(context, box.x() + box.width() / 2.0, box.y() + box.height() / 2.0);
        RealInput.click(context, InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(1);
    }
}
