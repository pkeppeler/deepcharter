package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.client.waypoint.WaypointScreen;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.test.evidence.ScanMarksScenario;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.WaypointScene;
import io.github.pkeppeler.deepcharter.waypoint.Waypoint;
import io.github.pkeppeler.deepcharter.waypoint.WaypointRequestPayload.Remove;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Client GameTest for what lies under and over the scan's marks in the big view (#2160): a find reads as the cell reads
 * it, the map says how far beside a creature is as the plain view does with the cut moved, a right click marks the
 * place the line names, and a tunnel's distance gives way to a creature that walks onto it.
 */
public class ScanMarksPointerClientTest implements FabricClientGameTest {
    private static final int GUI_SCALE = 2;
    /** The find the scene puts in the scan's plane: 5 ahead of the pod that faces south, 1 down. */
    private static final int FIND_AHEAD = 5;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.getInput().resizeWindow(320 * GUI_SCALE, 240 * GUI_SCALE);
            context.runOnClient(client -> client.options.guiScale().set(GUI_SCALE));
            context.waitTicks(40);
            ScanMarksScenario.stage(context, singleplayer);
            try {
                List<String> problems = new ArrayList<>();
                plainView(context, problems);
                rememberedMap(context, singleplayer, problems);
                require(problems.isEmpty(), String.join("; ", problems));
            } finally {
                ScanMarksScenario.release();
            }
        }
    }

    private static void plainView(ClientGameTestContext context, List<String> problems) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ScannerViewScreen.class);
        context.waitTicks(2);
        String read = context.computeOnClient(client -> {
            ScannerViewScreen view = ClientSession.screen(client, ScannerViewScreen.class);
            int[] pod = view.podCell();
            int zoom = view.zoom();
            return view.hoverAt(pod[0] + FIND_AHEAD * zoom + zoom / 2.0, pod[1] + zoom + zoom / 2.0)
                    .map(Component::getString)
                    .orElse("nothing");
        });
        cellReads("the plain view", read, problems);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the plain view closed", client -> client.gui.screen() == null);
    }

    private static void cellReads(String where, String read, List<String> problems) {
        if (!read.startsWith("Something's here")) {
            problems.add(where + " reads the find under its mark as '" + read + "', not as its cell");
        }
    }

    private static void rememberedMap(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, List<String> problems) {
        ScanMarksScenario.fitMapParts(context, singleplayer);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ExploredViewScreen.class);
        ScanMarksScenario.awaitWholeMap(context);
        BlockPos pod =
                context.computeOnClient(client -> TestEntities.vehicle(ClientSession.player(client), PodEntity.class)
                        .blockPosition());
        // The scan's own view: the pod faces south.
        ownView(context, pod, 7);
        ScreenRectangle find = onScreen(context, pod.offset(0, -1, FIND_AHEAD));
        cellReads(
                "the map",
                context.computeOnClient(client -> ClientSession.screen(client, ExploredViewScreen.class)
                        .hover(find.left() + find.width() / 2.0, find.top() + find.height() / 2.0)
                        .map(Component::getString)
                        .orElse("nothing")),
                problems);
        aMovedCut(context, pod, problems);
        aRightClickOnAHeardMark(context, singleplayer, pod, problems);
        aRightClickOnTheVaultsArrow(context, pod, problems);
        aCreatureOnADistance(context, singleplayer, pod, problems);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the map closed", client -> client.gui.screen() == null);
    }

    private static void ownView(ClientGameTestContext context, BlockPos middle, int scale) {
        context.runOnClient(client -> {
            ExploredViewScreen map = ClientSession.screen(client, ExploredViewScreen.class);
            map.enlarge(2);
            map.zoomTo(scale);
            map.moveTo(middle);
        });
        context.waitTicks(3);
    }

    private static ScreenRectangle onScreen(ClientGameTestContext context, BlockPos pos) {
        return context.computeOnClient(
                client -> ClientSession.screen(client, ExploredViewScreen.class).onScreen(pos));
    }

    /** Cut 3 blocks east of the scan's plane, the frame still shows, and the creature is as far off it as ever. */
    private static void aMovedCut(ClientGameTestContext context, BlockPos pod, List<String> problems) {
        ownView(context, pod.offset(3, 0, 0), 5);
        List<String> texts = context.computeOnClient(client ->
                DrawnText.of(ClientSession.screen(client, ExploredViewScreen.class), -1, -1).stream()
                        .map(DrawnText.Drawn::text)
                        .toList());
        if (!texts.contains("HEARD 19 M EAST")) {
            problems.add("with the cut moved, the map says " + texts);
        }
    }

    private static void click(ClientGameTestContext context, double x, double y) {
        ClientCursor.moveTo(context, x, y);
        RealInput.click(context, InputConstants.MOUSE_BUTTON_RIGHT);
        context.waitTicks(5);
    }

    private static boolean opened(ClientGameTestContext context) {
        return context.computeOnClient(client -> client.gui.screen() instanceof WaypointScreen);
    }

    /** A right click on the mark of the creature 19 blocks east marks its own place, which the line names. */
    private static void aRightClickOnAHeardMark(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos pod, List<String> problems) {
        ownView(context, pod, 7);
        ScreenRectangle mark = onScreen(context, ScanMarksScenario.BESIDE);
        click(context, mark.left() + mark.width() / 2.0, mark.top() + mark.height() / 2.0);
        if (!opened(context)) {
            problems.add("a right click on the heard mark opens nothing");
            return;
        }
        AbstractWidget save = context.computeOnClient(
                client -> ClientChecks.button(ClientSession.screen(client, Screen.class), "SAVE"));
        ClientCursor.moveTo(context, save.getX() + save.getWidth() / 2.0, save.getY() + save.getHeight() / 2.0);
        RealInput.click(context, InputConstants.MOUSE_BUTTON_LEFT);
        ClientWait.screen(context, ExploredViewScreen.class);
        context.waitTicks(10);
        Waypoint placed = WaypointScene.state(singleplayer).waypoints().getFirst();
        if (placed.spot().x() != ScanMarksScenario.BESIDE.getX()
                || placed.spot().z() != ScanMarksScenario.BESIDE.getZ()) {
            problems.add("a right click on the heard mark marks " + placed.spot() + ", not the creature's place");
        }
        WaypointScene.ask(context, singleplayer, new Remove(placed.id()));
        context.waitTicks(3);
    }

    /** The vault's arrow is no place: a right click on it opens nothing. */
    private static void aRightClickOnTheVaultsArrow(
            ClientGameTestContext context, BlockPos pod, List<String> problems) {
        ownView(context, pod, 5);
        int vault = ScannerLook.current().finds().vaultMarkColor();
        ClientChecks.Box arrow = context.computeOnClient(client ->
                DrawnText.frame(ClientSession.screen(client, ExploredViewScreen.class), -1, -1).fills().stream()
                        .filter(fill -> fill.color() == vault)
                        .map(DrawnText.Fill::box)
                        .filter(box -> box.width() <= 5 && box.height() <= 5)
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("no vault arrow")));
        click(context, arrow.x() + 0.5, arrow.y() + 0.5);
        if (opened(context)) {
            problems.add("a right click on the vault's arrow opens a waypoint screen");
            context.getInput().pressKey(InputConstants.KEY_ESCAPE);
            ClientWait.screen(context, ExploredViewScreen.class);
        }
    }

    /**
     * A tunnel's distance is kept where it was first placed. A creature that walks onto it is not painted over, and the
     * distance is back once the creature has gone.
     */
    private static void aCreatureOnADistance(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos pod, List<String> problems) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            // A shaft 8 blocks east of the plane, behind the pod that faces south.
            BlockPos shaft = pod.offset(8, 0, -12);
            ExploredProbe.dug(
                    player,
                    BlockPos.betweenClosed(
                            shaft.north(2).below(12), shaft.south(2).below()));
        });
        ownView(context, pod, 7);
        context.waitTicks(100);
        context.takeScreenshot("scan-marks-shaft");
        List<String> written = context.computeOnClient(client -> List.copyOf(
                ClientSession.screen(client, ExploredViewScreen.class).labels()));
        require(written.contains("8 M EAST"), "labels " + written);
        ScreenRectangle label = context.computeOnClient(client ->
                distance(ClientSession.screen(client, ExploredViewScreen.class)).orElseThrow());
        BlockPos under = context.computeOnClient(client -> ClientSession.screen(client, ExploredViewScreen.class)
                .blockAt(label.left() + label.width() / 2.0, label.top() + label.height() / 2.0)
                .orElseThrow());
        ScanMarksScenario.walkTo(under);
        context.waitTicks(40);
        context.takeScreenshot("scan-marks-on-a-distance");
        Optional<ScreenRectangle> still =
                context.computeOnClient(client -> distance(ClientSession.screen(client, ExploredViewScreen.class)));
        ScreenRectangle mark = onScreen(context, under);
        if (still.filter(box -> box.overlaps(mark)).isPresent()) {
            problems.add("a distance is painted over the creature at " + under + ": " + still + " over " + mark);
        }
        ScanMarksScenario.walkTo(pod.offset(0, 0, -6));
        context.waitTicks(40);
        if (context.computeOnClient(client -> distance(ClientSession.screen(client, ExploredViewScreen.class)))
                .isEmpty()) {
            problems.add("the distance does not come back once the creature has gone");
        }
    }

    /** Where the large view writes the distance of the shaft 8 blocks east. */
    private static Optional<ScreenRectangle> distance(ExploredViewScreen screen) {
        return screen.placed().entrySet().stream()
                .filter(entry -> entry.getValue().text().equals("8 M EAST"))
                .map(Map.Entry::getKey)
                .findFirst();
    }
}
