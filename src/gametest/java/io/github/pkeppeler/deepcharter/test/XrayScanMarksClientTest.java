package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredXrayProbe;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.client.theme.XrayLook;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.scanner.explored.MapFeatures;
import io.github.pkeppeler.deepcharter.test.evidence.ScanMarksScenario;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.FindBlocks;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.WaypointScene;
import io.github.pkeppeler.deepcharter.test.support.XrayMapScene;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Client GameTest for the scan's marks in the explored mine in 3D (#2292), on the scene of {@link ScanMarksClientTest}:
 * a find and what is heard stand at their true places and read as in the flat views, a find past the scan is an arrow
 * at the scan's edge, a gap is a line in its edge's colour, and the vault, whose side is not known, has no mark.
 */
public class XrayScanMarksClientTest implements FabricClientGameTest {
    /** The breadth of the widest mark: a longer fill of its colour is not one. */
    private static final int MARK = 9;

    /** The find of the scene: 5 ahead of the pod, which faces south, and 1 down. */
    private static final int FIND_AHEAD = 5;

    /** More steps of the wheel than the view has to its nearest. */
    private static final int CLOSER = 20;

    /** Degrees from the first look, which is a little down, to one steeply up. */
    private static final int LOOK_UP = 90;

    /** The depths next to the pod's own, -219 M, by any step that fits there. */
    private static final List<String> BY_THE_POD = List.of("-200 M", "-210 M", "-215 M", "-220 M");

    /** The tilt, in degrees, of a view from almost straight below. */
    private static final int FROM_BELOW = -79;

    /** The farthest a gap's edge may lie from its column, in GUI pixels. */
    private static final int GAP_REACH = 30;

    private static final String VAULT_LINE = "VAULT: SEE THE FLAT MAP (X)";
    private static final String VAULT_LINE_WITH_CUT = "VAULT: SEE THE FLAT MAP (C THEN X)";

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            ScanMarksScenario.stage(context, singleplayer);
            try {
                ScanMarksScenario.fitMapParts(context, singleplayer);
                WaypointScene.fit(singleplayer, ComponentTrack.MAP_XRAY);
                ClientWait.until(
                        context,
                        "the x-ray on the client's pod",
                        client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                                && MapFeatures.of(pod).xray());
                inThreeD(context, singleplayer);
            } finally {
                ScanMarksScenario.release();
                context.runOnClient(client -> ExploredXrayProbe.forgetHowItWasLeft());
            }
        }
    }

    private static void inThreeD(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ExploredViewScreen.class);
        ScanMarksScenario.awaitWholeMap(context);
        ExploredViewScreen map = XrayMapScene.current(context);
        BlockPos pod =
                context.computeOnClient(client -> TestEntities.vehicle(ClientSession.player(client), PodEntity.class)
                        .blockPosition());
        context.runOnClient(client -> {
            map.enlarge(1);
            map.moveTo(pod);
        });
        XrayMapScene.show(context, map);
        context.takeScreenshot("xray-scan-marks");

        ScannerLook look = ScannerLook.current();
        BlockPos find = pod.offset(0, -1, FIND_AHEAD);
        at(context, map, look.finds().glintColor(), find, "the find");
        // As the flat views have it: this scanner glints at a find and does not name it.
        String glint = XrayMapScene.hover(context, map, find);
        require(glint.startsWith("Something's here"), "the find reads as " + glint);
        at(context, map, look.finds().heardMarkColor(), ScanMarksScenario.BESIDE, "what is heard beside");
        String heard = XrayMapScene.hover(context, map, ScanMarksScenario.BESIDE);
        require(heard.startsWith("Heard: ") && heard.contains("19 M"), "what is heard beside reads as " + heard);
        ScreenRectangle beside = context.computeOnClient(client -> map.onScreen(ScanMarksScenario.BESIDE));
        ClientCursor.moveTo(context, beside.left() + 0.5, beside.top() + 0.5);
        RealInput.click(context, InputConstants.MOUSE_BUTTON_LEFT);
        BlockPos crosshair = context.computeOnClient(client -> map.crosshair());
        require(crosshair.equals(ScanMarksScenario.BESIDE), "a click on what is heard put the cut at " + crosshair);
        context.runOnClient(client -> map.moveTo(pod));
        aGapIsTwoEdgesAndItsFloor(context, map, pod);
        theDepthsByThePodStay(context, map, pod);
        require(
                !fills(context, map, XrayLook.current().scanColor()).isEmpty(),
                "the scan's edge is not drawn with a mark on it");
        RealInput.key(context, InputConstants.KEY_C, 0);
        String text = XrayMapScene.text(context, map);
        require(text.contains("VOID " + ScanMarksScenario.FALL), "the fall is not named: " + text);
        noVault(context, map, "past the scan");
        require(text.contains(VAULT_LINE), "nothing says where a vault past the scan is to be seen: " + text);
        theLineOnTheVaultLeadsToIt(context, map);
        ScanMarksScenario.moveVault(context, singleplayer, ScanMarksScenario.VAULT_INSIDE);
        noVault(context, map, "inside the scan");
        allLinesFitTheSmallestGui(context, map);
        theLineOnTheVaultLeadsToIt(context, map);

        aFindPastTheScanIsAnArrow(context, singleplayer, map, pod);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the map closed", client -> client.gui.screen() == null);
    }

    /**
     * X does what the line on the vault says (#2507): to the scan's own view, cut at it, or back to a cut that the
     * player has set, wherever they set it, which C lets go of. At 320 wide there is one view, so that view is shown.
     */
    private static void theLineOnTheVaultLeadsToIt(ClientGameTestContext context, ExploredViewScreen map) {
        int[] window = context.computeOnClient(client ->
                new int[] {client.getWindow().getWidth(), client.getWindow().getHeight()});
        context.getInput().resizeWindow(640, 480);
        context.waitTicks(5); // tick-wait: the window's new size reaches the screen
        BlockPos away = context.computeOnClient(client -> map.crosshair()).offset(30, -9, 0);
        // View 1 lies across the scan's plane, where the vault never shows.
        context.runOnClient(client -> {
            map.enlarge(1);
            map.moveTo(away);
        });
        XrayMapScene.show(context, map);
        xKeepsTheCut(context, map, away, "on the flat map");
        theMouseSetsTheCutToo(context, map);

        XrayMapScene.show(context, map);
        RealInput.key(context, InputConstants.KEY_C, 0);
        xShowsTheVault(context, map, "after C in 3D");

        context.runOnClient(client -> {
            map.enlarge(1);
            map.moveTo(away);
        });
        RealInput.key(context, InputConstants.KEY_C, 0);
        XrayMapScene.show(context, map);
        xShowsTheVault(context, map, "after C on the flat map");

        RealInput.key(context, InputConstants.KEY_C, 0);
        BlockPos pod = context.computeOnClient(client -> map.crosshair());
        ScreenRectangle there = context.computeOnClient(client -> map.onScreen(pod));
        ClientCursor.moveTo(context, there.left() + there.width() / 2.0, there.top() + there.height() / 2.0);
        RealInput.click(context, InputConstants.MOUSE_BUTTON_LEFT);
        BlockPos clicked = context.computeOnClient(client -> map.crosshair());
        require(clicked.equals(pod), "a click on the cut at " + pod + ", " + there + ", moved it to " + clicked);
        XrayMapScene.show(context, map);
        xShowsTheVault(context, map, "after a click that moved nothing");

        context.runOnClient(client -> map.enlarge(1));
        XrayMapScene.show(context, map);
        RealInput.key(context, InputConstants.KEY_DOWN, 0);
        BlockPos lower = context.computeOnClient(client -> map.crosshair());
        xKeepsTheCut(context, map, lower, "in 3D");

        RealInput.key(context, InputConstants.KEY_C, 0);
        XrayMapScene.show(context, map);
        context.getInput().resizeWindow(window[0], window[1]);
        context.waitTicks(5); // tick-wait: as above
    }

    /** A cut set on the flat map by a click, and by Shift and the wheel, each after C has let go of the last. */
    private static void theMouseSetsTheCutToo(ClientGameTestContext context, ExploredViewScreen map) {
        int[] middle = context.computeOnClient(client -> map.middle());
        ClientCursor.moveTo(context, middle[0] + 40, middle[1] + 20);
        xKeepsTheCutOfTheMouse(
                context, map, "by a click", () -> RealInput.click(context, InputConstants.MOUSE_BUTTON_LEFT));
        xKeepsTheCutOfTheMouse(context, map, "by Shift and the wheel", () -> {
            context.getInput().holdKey(InputConstants.KEY_LSHIFT);
            RealInput.scroll(context, 1);
            context.getInput().releaseKey(InputConstants.KEY_LSHIFT);
        });
    }

    private static void xKeepsTheCutOfTheMouse(
            ClientGameTestContext context, ExploredViewScreen map, String how, Runnable setTheCut) {
        RealInput.key(context, InputConstants.KEY_C, 0);
        BlockPos pod = context.computeOnClient(client -> map.crosshair());
        setTheCut.run();
        BlockPos cut = context.computeOnClient(client -> map.crosshair());
        require(!cut.equals(pod), "the cut should be set " + how);
        XrayMapScene.show(context, map);
        xKeepsTheCut(context, map, cut, how);
    }

    /** Presses X in 3D with the cut at {@code cut}, which the player set {@code where}. */
    private static void xKeepsTheCut(
            ClientGameTestContext context, ExploredViewScreen map, BlockPos cut, String where) {
        String text = XrayMapScene.text(context, map);
        int large = context.computeOnClient(client -> map.large());
        RealInput.key(context, InputConstants.KEY_X, 0);
        context.waitTicks(3);
        BlockPos after = context.computeOnClient(client -> map.crosshair());
        require(after.equals(cut), "X moved the cut set " + where + " from " + cut + " to " + after);
        require(context.computeOnClient(client -> map.large()) == large, "X changed the view with a cut set " + where);
        require(text.contains(VAULT_LINE_WITH_CUT), "with a cut set " + where + " the line has to name C: " + text);
    }

    private static void xShowsTheVault(ClientGameTestContext context, ExploredViewScreen map, String when) {
        String text = XrayMapScene.text(context, map);
        RealInput.key(context, InputConstants.KEY_X, 0);
        context.waitTicks(3);
        int vault = ScannerLook.current().finds().vaultMarkColor();
        require(!marks(context, map, vault).isEmpty(), when + ", X shows no vault");
        require(text.contains(VAULT_LINE), when + " the line has to name X alone: " + text);
    }

    private static void allLinesFitTheSmallestGui(ClientGameTestContext context, ExploredViewScreen map) {
        int[] window = context.computeOnClient(client ->
                new int[] {client.getWindow().getWidth(), client.getWindow().getHeight()});
        context.getInput().resizeWindow(640, 480);
        context.waitTicks(5); // tick-wait: the window's new size reaches the screen
        context.takeScreenshot("xray-scan-marks-small");
        String text = XrayMapScene.text(context, map);
        for (String line : List.of("VOID " + ScanMarksScenario.FALL, "ARMOR STAND", VAULT_LINE)) {
            require(text.contains(line), "no '" + line + "' at 320 wide: " + text);
        }
        context.getInput().resizeWindow(window[0], window[1]);
        context.waitTicks(5); // tick-wait: as above
    }

    private static void aFindPastTheScanIsAnArrow(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, ExploredViewScreen map, BlockPos pod) {
        int reach =
                ScannerTuning.DEFAULT.area(ScannerTuning.DEFAULT.cavityTier()).halfWidth();
        BlockPos far = pod.offset(0, -1, reach + 6);
        singleplayer
                .getServer()
                .runOnServer(server -> TestLayers.level(server, 1)
                        .setBlockAndUpdate(
                                far,
                                FindBlocks.of(FindKind.COLONY_RELICS).in(LayerBlocks.GREEN_SHALE.defaultBlockState())));
        context.waitTicks(ScannerTuning.DEFAULT.rescanTicks() + 4);
        context.takeScreenshot("xray-scan-marks-past");
        int colour = ScannerLook.current().finds().glintColor();
        BlockPos edge = pod.offset(0, -1, reach);
        ClientChecks.Box arrow = nearest(context, map, colour, edge);
        ScreenRectangle place = context.computeOnClient(client -> map.onScreen(edge));
        require(away(arrow, place) <= MARK, "no arrow at the scan's edge " + place + ", the nearest is " + arrow);
        // A triangle comes to a point of one pixel; the mark of a find at its place has none.
        require(
                marks(context, map, colour).stream()
                        .anyMatch(box -> box.width() == 1 && box.height() == 1 && away(box, place) <= MARK),
                "the mark at the scan's edge is no arrow");
        ScreenRectangle there = context.computeOnClient(client -> map.onScreen(far));
        require(
                away(nearest(context, map, colour, far), there) > 2,
                "a find past the scan is marked at its place " + there + ", which the scan does not know");
        String read = context.computeOnClient(
                client -> map.hover(arrow.x() + arrow.width() / 2.0, arrow.y() + arrow.height() / 2.0)
                        .map(Component::getString)
                        .orElse("nothing"));
        require(read.equals("Find · past the scan"), "the arrow reads as " + read);
    }

    private static void at(
            ClientGameTestContext context, ExploredViewScreen map, int colour, BlockPos pos, String what) {
        ScreenRectangle place = context.computeOnClient(client -> map.onScreen(pos));
        ClientChecks.Box mark = nearest(context, map, colour, pos);
        require(away(mark, place) <= 2, what + " should be marked at " + place + ", and not at " + mark);
    }

    /** An edge down each side of the pod's column and a bar between them at the floor, and no more. */
    private static void aGapIsTwoEdgesAndItsFloor(ClientGameTestContext context, ExploredViewScreen map, BlockPos pod) {
        int column =
                context.computeOnClient(client -> map.onScreen(pod.below(4)).left());
        List<ClientChecks.Box> drawn =
                fills(context, map, ScannerLook.current().cavity().edgeColor());
        List<ClientChecks.Box> tall =
                drawn.stream().filter(box -> box.height() > 2 * box.width()).toList();
        require(
                tall.size() == 2
                        && tall.stream().anyMatch(box -> box.right() <= column)
                        && tall.stream().anyMatch(box -> box.x() > column),
                "a gap has an edge on each side of " + column + ", and not " + drawn);
        int foot = tall.getFirst().y() + tall.getFirst().height();
        require(
                drawn.stream()
                        .anyMatch(box -> box.height() == 1
                                && box.width() >= 7
                                && box.x() <= column
                                && box.right() > column
                                && Math.abs(box.y() - foot) <= 2),
                "a gap has a bar at its floor " + foot + ", and not " + drawn);
        require(drawn.size() == 3, "a gap is three lines, and not " + drawn);
        // Looked up at from close under the pod, the floor lies behind the eye and the roof before it.
        context.runOnClient(client -> {
            XrayMapScene.wheel(map, CLOSER);
            ExploredXrayProbe.tilt(map, -LOOK_UP);
            map.moveTo(pod);
            BlockPos floor = pod.below(ScanMarksScenario.FALL + 2);
            require(map.onScreen(floor).left() < 0, "the test should have the floor at " + floor + " behind the eye");
            List<ClientChecks.Box> close =
                    fillsNow(map, ScannerLook.current().cavity().edgeColor());
            require(close.size() == 2, "the floor is behind the eye, so the two edges alone show: " + close);
            int[] middle = map.middle();
            for (ClientChecks.Box box : close) {
                require(
                        box.x() >= middle[0] - GAP_REACH && box.right() <= middle[0] + GAP_REACH,
                        "a gap's edge lies far from its column at " + middle[0] + ": " + box);
            }
            ExploredXrayProbe.tilt(map, LOOK_UP);
            showAnew(map, pod);
        });
    }

    /** Looked at from under the pod the post's far end is crowded, and what is left there is by the pod (#2507). */
    private static void theDepthsByThePodStay(ClientGameTestContext context, ExploredViewScreen map, BlockPos pod) {
        context.runOnClient(client -> {
            XrayMapScene.wheel(map, CLOSER);
            int before = Math.round(ExploredXrayProbe.look(map)[1]);
            ExploredXrayProbe.tilt(map, FROM_BELOW - before);
            Collection<String> depths = XrayMapScene.depths(map).values();
            require(
                    depths.stream().anyMatch(BY_THE_POD::contains) && !depths.contains("0 M"),
                    "from under a pod at -219 M the post should count near it, and not " + depths);
            ExploredXrayProbe.tilt(map, before - FROM_BELOW);
            showAnew(map, pod);
        });
    }

    /** Shows 3D anew, as far off as the flat view was, with the cut at {@code pod}. Client thread. */
    private static void showAnew(ExploredViewScreen map, BlockPos pod) {
        map.show3d(false);
        map.show3d(true);
        map.moveTo(pod);
    }

    private static void noVault(ClientGameTestContext context, ExploredViewScreen map, String where) {
        List<ClientChecks.Box> drawn =
                marks(context, map, ScannerLook.current().finds().vaultMarkColor());
        require(drawn.isEmpty(), "a vault " + where + " has no place in 3D, and is drawn at " + drawn);
    }

    /** The fills of {@code colour} in the large view. */
    private static List<ClientChecks.Box> fills(ClientGameTestContext context, ExploredViewScreen map, int colour) {
        return context.computeOnClient(client -> fillsNow(map, colour));
    }

    private static List<ClientChecks.Box> fillsNow(ExploredViewScreen map, int colour) {
        ScreenRectangle large = map.mapArea();
        return DrawnText.frame(map, -1, -1).fills().stream()
                .filter(fill -> fill.color() == colour)
                .map(DrawnText.Fill::box)
                .filter(box -> box.x() >= large.left()
                        && box.right() <= large.right()
                        && box.y() >= large.top()
                        && box.y() < large.bottom())
                .toList();
    }

    private static List<ClientChecks.Box> marks(ClientGameTestContext context, ExploredViewScreen map, int colour) {
        return fills(context, map, colour).stream()
                .filter(box -> box.width() <= MARK && box.height() <= MARK)
                .toList();
    }

    private static ClientChecks.Box nearest(
            ClientGameTestContext context, ExploredViewScreen map, int colour, BlockPos pos) {
        ScreenRectangle place = context.computeOnClient(client -> map.onScreen(pos));
        return marks(context, map, colour).stream()
                .min(Comparator.comparingDouble(box -> away(box, place)))
                .orElseThrow(() -> new AssertionError("nothing is drawn in the colour of the mark at " + pos));
    }

    /** The GUI pixels between the middle of {@code box} and {@code place}. */
    private static double away(ClientChecks.Box box, ScreenRectangle place) {
        return Math.hypot(box.x() + box.width() / 2.0 - place.left(), box.y() + box.height() / 2.0 - place.top());
    }
}
