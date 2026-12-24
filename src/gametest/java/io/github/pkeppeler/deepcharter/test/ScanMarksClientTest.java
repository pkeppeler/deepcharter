package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.explored.MapFeatures;
import io.github.pkeppeler.deepcharter.test.evidence.ScanMarksScenario;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.server.level.ServerPlayer;

/**
 * Client GameTest for the marks in the big view (#2160), on the narrowest GUI: a pod in layer 1 stands on 3 rows of
 * stone over a cave, with a find the claim set's perk marks and a creature its fossil sensor hears. The plain view,
 * then the remembered map and its view from above, draw the find's mark, the heard mark and the cavity with their
 * lines, and keep them inside the map at every zoom.
 */
public class ScanMarksClientTest implements FabricClientGameTest {
    private static final int FALL = ScanMarksScenario.FALL;
    private static final int GUI_SCALE = 2;
    /** More wheel steps than any view's ladder has. */
    private static final int STEPS = 40;
    /** The start of the line that names the nearest heard creature, here the armor stand. */
    private static final String HEARD = "ARMOR STAND";

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.getInput().resizeWindow(320 * GUI_SCALE, 240 * GUI_SCALE);
            context.runOnClient(client -> client.options.guiScale().set(GUI_SCALE));
            context.waitTicks(40);
            ScanMarksScenario.stage(context, singleplayer);
            try {
                plainView(context);
                rememberedMap(context, singleplayer);
            } finally {
                ScanMarksScenario.release();
            }
        }
    }

    private static void plainView(ClientGameTestContext context) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ScannerViewScreen.class);
        context.waitTicks(2);
        context.takeScreenshot("scan-marks-plain");
        require(problems(context, "the plain view").isEmpty(), String.join("; ", problems(context, "the plain view")));
        everyZoom(context, "the plain view");
        // Panned as far as it goes, the marks that leave the view are drawn at its edge.
        context.runOnClient(
                client -> ClientSession.screen(client, ScannerViewScreen.class).pan(10_000, 10_000));
        context.waitTick();
        insideMap(context, "the panned plain view");
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the plain view closed", client -> client.gui.screen() == null);
    }

    private static void rememberedMap(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
            ScannerPods.mapParts(false).forEach(part -> ScannerPods.fit(server, player, pod, part, 1));
        });
        ClientWait.until(
                context,
                "the map parts on the client's pod",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && MapFeatures.of(pod).outlines());
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ExploredViewScreen.class);
        ClientWait.until(
                context,
                "the whole remembered map",
                client ->
                        !ClientSession.screen(client, ExploredViewScreen.class).loading());
        context.waitTicks(2);
        context.takeScreenshot("scan-marks-map");
        List<String> map = problems(context, "the map");
        require(map.isEmpty(), String.join("; ", map));
        everyZoom(context, "the map");
        // The scan's own side view: the pod faces south.
        context.runOnClient(
                client -> ClientSession.screen(client, ExploredViewScreen.class).enlarge(2));
        // The opening scale again, for the still.
        context.runOnClient(
                client -> ClientSession.screen(client, ExploredViewScreen.class).zoomTo(5));
        context.waitTicks(2);
        context.takeScreenshot("scan-marks-map-own");
        List<String> own = problems(context, "the scan's own side view");
        require(own.isEmpty(), String.join("; ", own));
        everyZoom(context, "the scan's own side view");
        context.runOnClient(
                client -> ClientSession.screen(client, ExploredViewScreen.class).enlarge(3));
        // The opening scale again, for the still.
        context.runOnClient(
                client -> ClientSession.screen(client, ExploredViewScreen.class).zoomTo(5));
        context.waitTicks(2);
        context.takeScreenshot("scan-marks-above");
        List<String> above = problems(context, "the view from above");
        require(above.isEmpty(), String.join("; ", above));
        everyZoom(context, "the view from above");
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the map closed", client -> client.gui.screen() == null);
    }

    /** At every step of the wheel, from the closest to the farthest, nothing of the marks leaves the map. */
    private static void everyZoom(ClientGameTestContext context, String where) {
        for (int way : new int[] {1, -1}) {
            for (int step = 0; step < STEPS; step++) {
                context.getInput().scroll(way);
                context.waitTick();
                insideMap(context, where + " after " + (step + 1) + " steps of " + way);
            }
        }
    }

    private static void insideMap(ClientGameTestContext context, String where) {
        List<String> outside = context.computeOnClient(client -> {
            Screen screen = client.gui.screen();
            ScreenRectangle area = screen instanceof ScannerViewScreen plain
                    ? plain.mapArea()
                    : ClientSession.screen(client, ExploredViewScreen.class).mapArea();
            DrawnText.Frame frame = DrawnText.frame(Objects.requireNonNull(screen), -1, -1);
            ScannerLook look = ScannerLook.current();
            Set<Integer> marks = Set.of(look.finds().glintColor(), look.finds().heardMarkColor());
            List<String> problems = new ArrayList<>();
            frame.fills().stream()
                    .filter(fill -> marks.contains(fill.color()))
                    .filter(fill -> fill.box().x() < area.left()
                            || fill.box().y() < area.top()
                            || fill.box().right() > area.right()
                            || fill.box().bottom() > area.bottom())
                    .forEach(fill -> problems.add("a mark at " + fill.box() + " leaves the map " + area));
            frame.text().stream()
                    .filter(text -> isLine(text.text()))
                    .filter(text -> text.box().x() < area.left()
                            || text.box().y() < area.top()
                            || text.box().right() > area.right()
                            || text.box().bottom() > area.bottom())
                    .forEach(
                            text -> problems.add("'" + text.text() + "' at " + text.box() + " leaves the map " + area));
            return problems;
        });
        require(outside.isEmpty(), where + ": " + String.join("; ", outside));
    }

    private static boolean isLine(String text) {
        return text.equals("VOID " + FALL) || text.startsWith(HEARD);
    }

    /** What the screen now open lacks of the three marks and their two lines. */
    private static List<String> problems(ClientGameTestContext context, String where) {
        return context.computeOnClient(client -> {
            DrawnText.Frame frame = DrawnText.frame(Objects.requireNonNull(client.gui.screen()), -1, -1);
            ScannerLook look = ScannerLook.current();
            List<String> problems = new ArrayList<>();
            Map<Integer, String> marks = Map.of(
                    look.finds().glintColor(), "the find's mark",
                    look.finds().heardMarkColor(), "the heard mark",
                    look.cavity().edgeColor(), "the cavity's edge");
            marks.forEach((colour, what) -> {
                if (frame.fills().stream().noneMatch(fill -> fill.color() == colour)) {
                    problems.add(where + " does not draw " + what);
                }
            });
            for (String line : List.of("VOID " + FALL, HEARD)) {
                if (frame.text().stream().noneMatch(text -> text.text().startsWith(line))) {
                    problems.add(where + " writes no '" + line + "' line: "
                            + frame.text().stream().map(DrawnText.Drawn::text).toList());
                }
            }
            return problems;
        });
    }
}
