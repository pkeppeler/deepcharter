package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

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
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.FindBlocks;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.WaypointScene;
import io.github.pkeppeler.deepcharter.test.support.XrayMapScene;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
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

    private static final String VAULT_LINE = "VAULT: SEE THE FLAT MAP (X)";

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
        List<Integer> colours = context.computeOnClient(client -> DrawnText.frame(map, -1, -1).fills().stream()
                .map(DrawnText.Fill::color)
                .toList());
        long edges = colours.stream()
                .filter(colour -> colour == look.cavity().edgeColor())
                .count();
        require(edges >= 3, "a gap is two edges and its floor, and here " + edges + " fills");
        require(colours.contains(XrayLook.current().scanColor()), "the scan's edge is not drawn with a mark on it");
        String text = XrayMapScene.text(context, map);
        require(text.contains("VOID " + ScanMarksScenario.FALL), "the fall is not named: " + text);
        noVault(context, map, "past the scan");
        require(!text.contains(VAULT_LINE), "the line on the vault is for one in the scan: " + text);
        ScanMarksScenario.moveVault(context, singleplayer, ScanMarksScenario.VAULT_INSIDE);
        noVault(context, map, "inside the scan");
        allLinesFitTheSmallestGui(context, map);

        aFindPastTheScanIsAnArrow(context, singleplayer, map, pod);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the map closed", client -> client.gui.screen() == null);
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

    private static void noVault(ClientGameTestContext context, ExploredViewScreen map, String where) {
        int[] middle = context.computeOnClient(client -> map.middle());
        int vault = ScannerLook.current().finds().vaultMarkColor();
        // The small views at the right draw it: the large one ends as far right of its middle as it begins left.
        List<ClientChecks.Box> drawn = marks(context, map, vault).stream()
                .filter(box -> box.x() < 2 * middle[0])
                .toList();
        require(drawn.isEmpty(), "a vault " + where + " has no place in 3D, and is drawn at " + drawn);
    }

    private static List<ClientChecks.Box> marks(ClientGameTestContext context, ExploredViewScreen map, int colour) {
        return context.computeOnClient(client -> DrawnText.frame(map, -1, -1).fills().stream()
                .filter(fill -> fill.color() == colour)
                .map(DrawnText.Fill::box)
                .filter(box -> box.width() <= MARK && box.height() <= MARK)
                .toList());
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
