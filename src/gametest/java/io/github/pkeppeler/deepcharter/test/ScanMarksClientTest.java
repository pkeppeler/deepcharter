package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.test.evidence.ScanMarksScenario;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;

/**
 * Client GameTest for the marks in the big view (#2160), on the narrowest GUI: a pod in layer 1 stands on 3 rows of
 * stone over a cave, facing south, with a find the claim set's perk marks, its vault far ahead and beside, and two
 * creatures its fossil sensor hears, one behind and one 19 blocks east of the scan's plane. Each view draws a mark at
 * its true place, as an arrow toward it, or not at all, names it under the pointer and keeps it inside the map.
 */
public class ScanMarksClientTest implements FabricClientGameTest {
    private static final int FALL = ScanMarksScenario.FALL;
    private static final int GUI_SCALE = 2;
    /** More wheel steps than any view's ladder has. */
    private static final int STEPS = 40;
    /** The map's opening scale, on {@link ExploredViewScreen#zoomTo}. */
    private static final int OPENING_SCALE = 5;
    /** The breadth of the widest mark: a longer fill of its colour is not one. */
    private static final int MARK = 9;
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
                List<String> problems = new ArrayList<>();
                plainView(context, singleplayer, problems);
                rememberedMap(context, singleplayer, problems);
                require(problems.isEmpty(), String.join("; ", problems));
            } finally {
                ScanMarksScenario.release();
            }
        }
    }

    /**
     * A vault inside the scan's cells is still 10 blocks beside them: it is a hollow diamond, says how far ahead and
     * down it is and that its side is unknown, and gives no distance from the pod.
     */
    private static void vaultInside(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, String where, List<String> problems) {
        ScanMarksScenario.moveVault(context, singleplayer, ScanMarksScenario.VAULT_INSIDE);
        int vault = ScannerLook.current().finds().vaultMarkColor();
        List<ClientChecks.Box> drawn = marks(context, vault);
        if (drawn.isEmpty() || drawn.stream().anyMatch(box -> box.width() > 1 || box.height() > 1)) {
            problems.add(where + " draws the vault inside the scan as a diamond of single pixels, got " + drawn);
        }
        String read = under(context, vault);
        int width = context.computeOnClient(client -> client.font.width(read));
        if (!read.equals("Vault · 20 M ahead, 4 M down · side? turn the pod") || width > 316) {
            problems.add(where + " reads the vault inside the scan as '" + read + "'");
        }
        ScanMarksScenario.moveVault(context, singleplayer, ScanMarksScenario.VAULT);
    }

    private static void plainView(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, List<String> problems) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ScannerViewScreen.class);
        context.waitTicks(2);
        context.takeScreenshot("scan-marks-plain");
        String where = "the plain view";
        drawsAll(context, where, problems);
        if (texts(context).stream().noneMatch("HEARD 19 M EAST"::equals)) {
            problems.add(where + " does not say 'HEARD 19 M EAST': " + texts(context));
        }
        // The vault is past the cells: an arrow at their edge, which says no more than that.
        pastScan(context, where, problems);
        vaultInside(context, singleplayer, where, problems);
        everyZoom(context, where, problems);
        // Panned as far as it goes, the marks that leave the view are drawn at its edge.
        context.runOnClient(
                client -> ClientSession.screen(client, ScannerViewScreen.class).pan(10_000, 10_000));
        context.waitTick();
        insideMap(context, "the panned plain view", problems);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the plain view closed", client -> client.gui.screen() == null);
    }

    private static void rememberedMap(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, List<String> problems) {
        ScanMarksScenario.fitMapParts(context, singleplayer);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, ExploredViewScreen.class);
        ScanMarksScenario.awaitWholeMap(context);
        int find = ScannerLook.current().finds().glintColor();
        int vault = ScannerLook.current().finds().vaultMarkColor();
        int edge = ScannerLook.current().cavity().edgeColor();

        // The pod faces south, so the large view it opens on crosses the scan.
        show(context, 1, "scan-marks-map");
        String crossing = "the view across the scan";
        lines(context, crossing, problems);
        none(context, find, crossing + " draws a find, which has no place in it", problems);
        none(context, vault, crossing + " draws the vault", problems);
        heardBeside(context, crossing, false, problems);
        everyZoom(context, crossing, problems);

        show(context, 2, "scan-marks-map-own");
        String own = "the scan's own view";
        drawsAll(context, own, problems);
        heardBeside(context, own, true, problems);
        pastScan(context, own, problems);
        namesUnderThePointer(context, find, "Find", own, problems);
        everyZoom(context, own, problems);
        show(context, 2, "scan-marks-map-own-vault");
        vaultInside(context, singleplayer, own, problems);

        show(context, 3, "scan-marks-above");
        String above = "the view from above";
        lines(context, above, problems);
        if (marks(context, find).isEmpty()) {
            problems.add(above + " draws no find");
        }
        none(context, vault, above + " draws the vault", problems);
        heardBeside(context, above, true, problems);
        if (context.computeOnClient(client -> fills(client).stream().anyMatch(fill -> fill.color() == edge))) {
            problems.add(above + " draws the cavity round the pod");
        }
        everyZoom(context, above, problems);

        // Zoomed right in and moved off, so that little of the scan is in view.
        show(context, 2, "scan-marks-map-own-again");
        context.runOnClient(client -> {
            ExploredViewScreen map = ClientSession.screen(client, ExploredViewScreen.class);
            map.zoomTo(STEPS);
            BlockPos pod = TestEntities.vehicle(ClientSession.player(client), PodEntity.class)
                    .blockPosition();
            map.look(pod.getX(), pod.getY(), pod.getZ() + 40);
        });
        context.waitTicks(2);
        insideMap(context, "a sliver of the scan", problems);

        turned(context, singleplayer, vault, problems);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the map closed", client -> client.gui.screen() == null);
    }

    /** Turned to face east, the pod's scan lies in the west to east view, and the vault goes with it. */
    private static void turned(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, int vault, List<String> problems) {
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod =
                    TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
            pod.setYRot(-90f);
        });
        ClientWait.until(
                context,
                "the pod turned east on the client",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && pod.getDirection() == Direction.EAST);
        context.waitTicks(ScannerTuning.DEFAULT.rescanTicks() + 2);
        show(context, 1, "scan-marks-turned");
        if (marks(context, vault).isEmpty()) {
            problems.add("the turned pod's own view draws no vault");
        }
        show(context, 2, "scan-marks-turned-across");
        none(context, vault, "the view across the turned pod's scan draws the vault", problems);
    }

    private static void show(ClientGameTestContext context, int view, String still) {
        context.getInput().setCursorPos(0, 0);
        context.runOnClient(client -> {
            ExploredViewScreen map = ClientSession.screen(client, ExploredViewScreen.class);
            map.enlarge(view);
            map.zoomTo(OPENING_SCALE);
            map.moveTo(TestEntities.vehicle(ClientSession.player(client), PodEntity.class)
                    .blockPosition());
        });
        context.waitTicks(3);
        context.takeScreenshot(still);
    }

    private static List<DrawnText.Fill> fills(Minecraft client) {
        return DrawnText.frame(Objects.requireNonNull(client.gui.screen()), -1, -1)
                .fills();
    }

    /** The fills of {@code colour} no larger than a mark. */
    private static List<ClientChecks.Box> marks(ClientGameTestContext context, int colour) {
        return context.computeOnClient(client -> fills(client).stream()
                .filter(fill -> fill.color() == colour)
                .map(DrawnText.Fill::box)
                .filter(box -> box.width() <= MARK && box.height() <= MARK)
                .toList());
    }

    private static void none(ClientGameTestContext context, int colour, String problem, List<String> problems) {
        List<ClientChecks.Box> drawn = marks(context, colour);
        if (!drawn.isEmpty()) {
            problems.add(problem + ": " + drawn);
        }
    }

    private static List<String> texts(ClientGameTestContext context) {
        return context.computeOnClient(
                client -> DrawnText.of(Objects.requireNonNull(client.gui.screen()), -1, -1).stream()
                        .map(DrawnText.Drawn::text)
                        .toList());
    }

    private static void lines(ClientGameTestContext context, String where, List<String> problems) {
        List<String> drawn = texts(context);
        for (String line : List.of("VOID " + FALL, HEARD)) {
            if (drawn.stream().noneMatch(text -> text.startsWith(line))) {
                problems.add(where + " writes no '" + line + "' line: " + drawn);
            }
        }
    }

    private static void drawsAll(ClientGameTestContext context, String where, List<String> problems) {
        ScannerLook look = ScannerLook.current();
        lines(context, where, problems);
        Map<Integer, String> wanted = Map.of(
                look.finds().glintColor(), "the find's mark",
                look.finds().heardMarkColor(), "the heard mark",
                look.finds().vaultMarkColor(), "the vault's mark",
                look.cavity().edgeColor(), "the cavity's edge");
        List<Integer> drawn = context.computeOnClient(
                client -> fills(client).stream().map(DrawnText.Fill::color).toList());
        wanted.forEach((colour, what) -> {
            if (!drawn.contains(colour)) {
                problems.add(where + " does not draw " + what);
            }
        });
    }

    /**
     * The creature 19 blocks east is marked at its own place in the remembered map, never on the scan's line, and where
     * the view is not cut through it, says how far off it is.
     */
    private static void heardBeside(ClientGameTestContext context, String where, boolean off, List<String> problems) {
        int heard = ScannerLook.current().finds().heardMarkColor();
        ScreenRectangle place = context.computeOnClient(
                client -> ClientSession.screen(client, ExploredViewScreen.class).onScreen(ScanMarksScenario.BESIDE));
        double x = place.left() + place.width() / 2.0;
        double y = place.top() + place.height() / 2.0;
        if (marks(context, heard).stream()
                .noneMatch(box -> Math.abs(box.x() + box.width() / 2.0 - x) <= 4
                        && Math.abs(box.y() + box.height() / 2.0 - y) <= 4)) {
            problems.add(where + " marks the creature beside at " + x + "," + y + ", it drew " + marks(context, heard));
        }
        labelOffTheFrame(context, where, problems);
        if (off && texts(context).stream().noneMatch("HEARD 19 M EAST"::equals)) {
            problems.add(where + " does not say 'HEARD 19 M EAST': " + texts(context));
        }
    }

    /** No heard mark's offset lies across the edge of the scan's frame or on the row of its name. */
    private static void labelOffTheFrame(ClientGameTestContext context, String where, List<String> problems) {
        problems.addAll(context.computeOnClient(client -> {
            ExploredViewScreen map = ClientSession.screen(client, ExploredViewScreen.class);
            Optional<ScreenRectangle> frame = map.scanFrame();
            return DrawnText.of(map, -1, -1).stream()
                    .filter(text ->
                            text.text().startsWith("HEARD ") && !text.text().startsWith(HEARD))
                    .filter(text -> frame.filter(edge -> {
                                ScreenRectangle box = new ScreenRectangle(
                                        text.box().x(),
                                        text.box().y(),
                                        text.box().width(),
                                        text.box().height());
                                boolean inside = box.left() > edge.left()
                                        && box.right() < edge.right()
                                        && box.top() > edge.top()
                                        && box.bottom() < edge.bottom();
                                return !inside
                                        && box.overlaps(new ScreenRectangle(
                                                edge.left(), edge.top() - 9, edge.width(), edge.height() + 9));
                            })
                            .isPresent())
                    .map(text -> where + " lays '" + text.text() + "' on the frame at " + text.box())
                    .toList();
        }));
    }

    /** What the screen reads under the mark of {@code colour} that lies farthest right. */
    private static String under(ClientGameTestContext context, int colour) {
        Optional<ClientChecks.Box> mark =
                marks(context, colour).stream().max(Comparator.comparingInt(ClientChecks.Box::right));
        if (mark.isEmpty()) {
            return "no mark";
        }
        double x = mark.get().x() + mark.get().width() / 2.0;
        double y = mark.get().y() + mark.get().height() / 2.0;
        return context.computeOnClient(client -> {
            Optional<Component> line = client.gui.screen() instanceof ScannerViewScreen plain
                    ? plain.hoverAt(x, y)
                    : ClientSession.screen(client, ExploredViewScreen.class).hover(x, y);
            return line.map(Component::getString).orElse("nothing");
        });
    }

    private static void pastScan(ClientGameTestContext context, String where, List<String> problems) {
        String vault = under(context, ScannerLook.current().finds().vaultMarkColor());
        if (!vault.equals("Vault · past the scan")) {
            problems.add(where + " reads the vault's arrow as '" + vault + "'");
        }
    }

    private static void namesUnderThePointer(
            ClientGameTestContext context, int colour, String name, String where, List<String> problems) {
        String read = under(context, colour);
        if (!read.startsWith(name)) {
            problems.add(where + " reads a " + name + " mark as '" + read + "'");
        }
    }

    /** At every step of the wheel, from the closest to the farthest, nothing of the marks leaves the map. */
    private static void everyZoom(ClientGameTestContext context, String where, List<String> problems) {
        for (int way : new int[] {1, -1}) {
            for (int step = 0; step < STEPS; step++) {
                context.getInput().scroll(way);
                context.waitTick();
                insideMap(context, where + " after " + (step + 1) + " steps of " + way, problems);
            }
        }
    }

    private static void insideMap(ClientGameTestContext context, String where, List<String> problems) {
        List<String> outside = context.computeOnClient(client -> {
            Screen screen = Objects.requireNonNull(client.gui.screen());
            ScreenRectangle area = screen instanceof ScannerViewScreen plain
                    ? plain.mapArea()
                    : ClientSession.screen(client, ExploredViewScreen.class).mapArea();
            DrawnText.Frame frame = DrawnText.frame(screen, -1, -1);
            ScannerLook look = ScannerLook.current();
            Set<Integer> marks = Set.of(
                    look.finds().glintColor(),
                    look.finds().heardMarkColor(),
                    look.finds().vaultMarkColor());
            List<String> found = new ArrayList<>();
            frame.fills().stream()
                    .filter(fill -> marks.contains(fill.color()))
                    .filter(fill -> fill.box().width() <= MARK && fill.box().height() <= MARK)
                    .filter(fill -> fill.box().x() < area.left()
                            || fill.box().y() < area.top()
                            || fill.box().right() > area.right()
                            || fill.box().bottom() > area.bottom())
                    .forEach(fill -> found.add("a mark at " + fill.box() + " leaves the map " + area));
            frame.text().stream()
                    .filter(text ->
                            text.text().startsWith("VOID ") || text.text().startsWith(HEARD))
                    .filter(text -> text.box().x() < area.left()
                            || text.box().y() < area.top()
                            || text.box().right() > area.right()
                            || text.box().bottom() > area.bottom())
                    .forEach(text -> found.add("'" + text.text() + "' at " + text.box() + " leaves the map " + area));
            return found;
        });
        if (!outside.isEmpty()) {
            problems.add(where + ": " + String.join(", ", outside));
        }
    }
}
