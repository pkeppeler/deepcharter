package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerClientInit;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import java.util.Optional;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Client GameTest for #1507's full scanner view, through the real keys and mouse: the view key opens it on the pod's
 * scan, centred on the pod; the cell under the pointer is named with where it lies; a scroll zooms one whole step round
 * the pointer, which keeps the same cell under it; a drag pans; C centres again; the key closes it. The drag is
 * checked at the closest zoom: a drag never takes the whole map off the middle of the view, so a small map at 1 px
 * barely moves. Run at tiers 1 and 2, a Mole's.
 */
public class ScannerViewClientTest implements FabricClientGameTest {
    private static final int[] TIERS = {1, 2};
    private static final int DRAG_PIXELS = 40;
    /** The window that gives the smallest GUI the cockpit supports, 320 x 240, at GUI scale 2. */
    private static final int[] SMALL_WINDOW = {640, 480};

    private static ScannerViewScreen view(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            if (!(client.gui.screen() instanceof ScannerViewScreen screen)) {
                throw new AssertionError(
                        "the scanner's full view should be open, the screen is " + client.gui.screen());
            }
            return screen;
        });
    }

    /** The pointer's place in GUI pixels, as the screen gets it. */
    private static double[] pointer(Minecraft client) {
        double scale = client.getWindow().getGuiScale();
        return new double[] {client.mouseHandler.xpos() / scale, client.mouseHandler.ypos() / scale};
    }

    /** Puts the pointer on the middle of the GUI point ({@code x}, {@code y}). */
    private static void pointAt(ClientGameTestContext context, int x, int y) {
        int scale = context.computeOnClient(client -> client.getWindow().getGuiScale());
        context.getInput().setCursorPos(x * scale + scale / 2.0, y * scale + scale / 2.0);
        context.waitTick();
    }

    private static void check(ClientGameTestContext context, TestServerContext server, int tier) {
        ScannerHudTest.rideWithGoldAhead(context, server, tier);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the full view open", client -> client.gui.screen() instanceof ScannerViewScreen);
        context.waitTicks(2);
        ScannerViewScreen screen = view(context);

        int[] pod = context.computeOnClient(client -> screen.podCell());
        int[] middle = context.computeOnClient(client -> screen.viewMiddle());
        int zoom = context.computeOnClient(client -> screen.zoom());
        require(
                Math.abs(pod[0] + zoom / 2 - middle[0]) <= zoom && Math.abs(pod[1] + zoom / 2 - middle[1]) <= zoom,
                "tier %d: the view should open centred on the pod at %s, the pod's cell is at %s"
                        .formatted(tier, middle[0] + "," + middle[1], pod[0] + "," + pod[1]));

        // The gold, GOLD_AHEAD ahead and GOLD_UP below the pod's feet.
        int goldX = pod[0] + ScannerHudTest.GOLD_AHEAD * zoom + zoom / 2;
        int goldY = pod[1] - ScannerHudTest.GOLD_UP * zoom + zoom / 2;
        pointAt(context, goldX, goldY);
        String hover = context.computeOnClient(client -> {
            double[] at = pointer(client);
            return screen.hoverAt(at[0], at[1]).map(Component::getString).orElse("nothing");
        });
        String where = "%d M ahead, %d M down".formatted(ScannerHudTest.GOLD_AHEAD, -ScannerHudTest.GOLD_UP);
        require(
                hover.contains("Gold Ore") && hover.contains(where),
                "tier %d: the gold's cell should read Gold Ore, %s; it reads %s".formatted(tier, where, hover));
        context.takeScreenshot("scanner-view-%d-open".formatted(tier));
        require(
                context.computeOnClient(client -> ScannerClientInit.viewMapHeld()),
                "tier %d: the open view should hold its picture".formatted(tier));

        int[] before = context.computeOnClient(client -> {
            double[] at = pointer(client);
            return screen.cellAt(at[0], at[1]).orElseThrow();
        });
        context.getInput().scroll(1);
        context.waitTick();
        int zoomed = context.computeOnClient(client -> screen.zoom());
        int maxZoom = context.computeOnClient(
                client -> ScannerViewScreen.maxZoom(client.getWindow().getGuiScale()));
        require(
                zoomed == Math.min(zoom + 1, maxZoom),
                "tier %d: a scroll up should zoom one whole step from %d px, it is %d".formatted(tier, zoom, zoomed));
        Optional<int[]> after = context.computeOnClient(client -> {
            double[] at = pointer(client);
            return screen.cellAt(at[0], at[1]);
        });
        require(
                after.isPresent() && after.get()[0] == before[0] && after.get()[1] == before[1],
                "tier %d: the zoom should keep the gold's cell under the pointer".formatted(tier));
        for (int step = 0; step < maxZoom; step++) {
            context.getInput().scroll(1);
        }
        context.waitTick();
        require(
                context.computeOnClient(client -> screen.zoom()) == maxZoom,
                "tier %d: the zoom should stop at %d px, where a cell is a block's texture at full size"
                        .formatted(tier, maxZoom));
        context.takeScreenshot("scanner-view-%d-closest".formatted(tier));
        int[] podBefore = context.computeOnClient(client -> screen.podCell());
        int scale = context.computeOnClient(client -> client.getWindow().getGuiScale());
        context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTick();
        context.getInput().moveCursor(DRAG_PIXELS * scale, -DRAG_PIXELS / 2.0 * scale);
        context.waitTick();
        context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTick();
        int[] podDragged = context.computeOnClient(client -> screen.podCell());
        require(
                podDragged[0] - podBefore[0] == DRAG_PIXELS && podDragged[1] - podBefore[1] == -DRAG_PIXELS / 2,
                "tier %d: a drag of (%d, %d) should move the map by as much, it moved it by (%d, %d)"
                        .formatted(
                                tier,
                                DRAG_PIXELS,
                                -DRAG_PIXELS / 2,
                                podDragged[0] - podBefore[0],
                                podDragged[1] - podBefore[1]));

        for (int step = 0; step < maxZoom; step++) {
            context.getInput().scroll(-1);
        }
        context.waitTick();
        require(
                context.computeOnClient(client -> screen.zoom()) == 1,
                "tier %d: the zoom should stop at 1 px a cell".formatted(tier));

        context.getInput().pressKey(ScannerViewScreen.CENTRE_KEY);
        context.waitTick();
        int[] centred = context.computeOnClient(client -> screen.podCell());
        require(
                Math.abs(centred[0] - middle[0]) <= 1 && Math.abs(centred[1] - middle[1]) <= 1,
                "tier %d: C should centre the pod again at %s, it is at %s"
                        .formatted(tier, middle[0] + "," + middle[1], centred[0] + "," + centred[1]));

        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the full view closed", client -> client.gui.screen() == null);
        require(
                context.computeOnClient(
                        client -> client.player != null && client.player.getVehicle() instanceof PodEntity),
                "tier %d: closing the view should leave the player in the pod".formatted(tier));
        require(
                !context.computeOnClient(client -> ScannerClientInit.viewMapHeld()),
                "tier %d: closing the view should free its picture".formatted(tier));
        ScannerHudTest.leavePod(context, server);
    }

    /**
     * At the smallest GUI the cockpit supports, 320 x 240 (a 640 x 480 window at scale 2), every line the view writes
     * round the map fits across the screen, the pointer's line on the gold included.
     */
    private static void fitsTheSmallestGui(ClientGameTestContext context, TestServerContext server) {
        context.getInput().resizeWindow(SMALL_WINDOW[0], SMALL_WINDOW[1]);
        context.runOnClient(client -> client.options.guiScale().set(2));
        try {
            context.waitTicks(5);
            ScannerHudTest.rideWithGoldAhead(context, server, TIERS[1]);
            context.getInput().pressKey(ScannerViewKeys.OPEN);
            ClientWait.until(context, "the full view open", client -> client.gui.screen() instanceof ScannerViewScreen);
            context.waitTicks(2);
            ScannerViewScreen screen = view(context);
            int[] pod = context.computeOnClient(client -> screen.podCell());
            int zoom = context.computeOnClient(client -> screen.zoom());
            pointAt(
                    context,
                    pod[0] + ScannerHudTest.GOLD_AHEAD * zoom + zoom / 2,
                    pod[1] - ScannerHudTest.GOLD_UP * zoom + zoom / 2);
            String over = context.computeOnClient(client -> {
                double[] at = pointer(client);
                int room = client.getWindow().getGuiScaledWidth() - 2 * 4;
                return screen.lines(at[0], at[1]).stream()
                        .filter(line -> client.font.width(line) > room)
                        .map(line -> "'" + line.getString() + "' (" + client.font.width(line) + " of " + room + ")")
                        .toList()
                        .toString();
            });
            require(over.equals("[]"), "at a 320-wide GUI these lines run off the screen: " + over);
            context.takeScreenshot("scanner-view-320");
            context.getInput().pressKey(ScannerViewKeys.OPEN);
            ClientWait.until(context, "the full view closed", client -> client.gui.screen() == null);
            ScannerHudTest.leavePod(context, server);
        } finally {
            context.getInput().resizeWindow(854, 480);
        }
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            server.runCommand("time set midnight");
            context.waitTicks(20);
            for (int tier : TIERS) {
                check(context, server, tier);
            }
            fitsTheSmallestGui(context, server);
        }
    }
}
