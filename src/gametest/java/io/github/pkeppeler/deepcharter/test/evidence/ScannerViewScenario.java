package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.test.ScannerHudTest;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "scanner-full-view" (#1507): in layer 2, a Mole with a tier 1 scanner and then a tier 2 one opens
 * the scanner's full view with its key, zooms in round an ore to the block textures at full size and on to the
 * closest zoom, four times that (#1948), pans with a drag, zooms out to 1 px a block, centres on the pod with C and
 * closes. The pointer hovers the gold, so the line under the map names it.
 */
public class ScannerViewScenario extends EvidenceScenario {
    private static final int SETTLE_TICKS = 30;
    private static final int TRANSMISSION_TICKS = 600;
    private static final int HOLD_FRAMES = 4;
    private static final int DRAG_STEPS = 8;
    private static final int DRAG_STEP_PIXELS = 12;

    /** Ore at (ahead, up): inside tier 1, and a ring that only tier 2 reaches. */
    private static final int[][] NEAR_ORE = {{-4, -6}, {5, -7}, {-2, 1}};

    private static final int[][] FAR_ORE = {{12, -5}, {-18, -14}, {10, -25}, {-20, -28}, {16, 4}};

    @Override
    protected String name() {
        return "scanner-full-view";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            server.runCommand("time set midnight");
            context.waitTicks(40);
            ScannerHudTest.goToLayer(server, 2);
            ClientWait.until(context, "the client in layer 2", client -> TestLayers.clientIsIn(client, 2));
            context.waitTicks(40);
            BlockPos carved = RoomCarver.carveAroundFirstPlayer(server);
            ClientWait.lightSettled(context, server, 2, carved.getX(), carved.getZ(), RoomCarver.ARRIVAL_RADIUS);
            for (int tier = 1; tier <= 2; tier++) {
                ScannerHudTest.rideWithGoldAhead(context, server, tier);
                if (tier == 1) {
                    // Joining a charter plays its layer 2 transmission; let it finish.
                    context.waitTicks(TRANSMISSION_TICKS);
                }
                placeOre(server, NEAR_ORE, Blocks.IRON_ORE);
                placeOre(server, FAR_ORE, Blocks.GOLD_ORE);
                context.waitTicks(SETTLE_TICKS);
                tour(context, tier);
                ScannerHudTest.leavePod(context, server);
            }
        }
    }

    private void tour(ClientGameTestContext context, int tier) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the full view open", client -> client.gui.screen() instanceof ScannerViewScreen);
        ScannerViewScreen screen = context.computeOnClient(client -> {
            if (!(client.gui.screen() instanceof ScannerViewScreen open)) {
                throw new AssertionError("the full view should be open");
            }
            return open;
        });
        int scale = context.computeOnClient(client -> client.getWindow().getGuiScale());
        int[] pod = context.computeOnClient(client -> screen.podCell());
        int zoom = context.computeOnClient(client -> screen.zoom());
        int goldX = pod[0] + ScannerHudTest.GOLD_AHEAD * zoom + zoom / 2;
        int goldY = pod[1] - ScannerHudTest.GOLD_UP * zoom + zoom / 2;
        context.getInput().setCursorPos(goldX * scale + scale / 2.0, goldY * scale + scale / 2.0);
        context.waitTick();
        hold(context);
        screenshot(context, "scanner-view-tier-" + tier + "-open");
        zoomTo(context, screen, ScannerViewScreen.fullZoom(scale), scale);
        screenshot(context, "scanner-view-tier-" + tier + "-full-size");
        zoomTo(context, screen, ScannerViewScreen.maxZoom(scale), scale);
        screenshot(context, "scanner-view-tier-" + tier + "-closest");
        context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
        for (int step = 0; step < DRAG_STEPS; step++) {
            context.getInput().moveCursor(-DRAG_STEP_PIXELS * scale, -DRAG_STEP_PIXELS / 2.0 * scale);
            context.waitTick();
            frame(context);
        }
        context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
        hold(context);
        screenshot(context, "scanner-view-tier-" + tier + "-panned");
        zoomTo(context, screen, 1, scale);
        screenshot(context, "scanner-view-tier-" + tier + "-farthest");
        context.getInput().pressKey(ScannerViewScreen.CENTRE_KEY);
        hold(context);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the full view closed", client -> client.gui.screen() == null);
        ClientWait.until(
                context,
                "the player still riding",
                client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
        hold(context);
    }

    /**
     * Scrolls one step at a time, in or out, until the view is at {@code target} px a cell, holding each step for the
     * GIF. The whole ladder is at most {@code maxZoom} steps long, so more than that means a scroll did not land.
     */
    private void zoomTo(ClientGameTestContext context, ScannerViewScreen screen, int target, int scale) {
        for (int step = 0; step <= ScannerViewScreen.maxZoom(scale); step++) {
            int zoom = context.computeOnClient(client -> screen.zoom());
            if (zoom == target) {
                return;
            }
            context.getInput().scroll(zoom < target ? 1 : -1);
            hold(context);
        }
        throw new AssertionError("the full view should have zoomed to %d px a cell, it stayed at %d"
                .formatted(target, context.computeOnClient(client -> screen.zoom())));
    }

    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTick();
            frame(context);
        }
    }

    private static void placeOre(TestServerContext server, int[][] cells, Block ore) {
        for (int[] cell : cells) {
            ScannerHudTest.placeBesidePod(server, cell[0], cell[1], ore);
        }
    }
}
