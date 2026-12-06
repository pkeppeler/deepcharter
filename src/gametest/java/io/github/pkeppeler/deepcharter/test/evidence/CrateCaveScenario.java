package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.scanner.ScannerRegistry;
import io.github.pkeppeler.deepcharter.test.ScannerHudTest;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.FindBlocks;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "crate-caves" for #1653: in layer 2, a small crate cave sealed in the green shale beside the pod
 * with two deep crates on its floor, seen by a tier 2 scanner (the crates glint: something's here) and a tier 3 on a
 * Prospector (named: crate cave); then a survey slip, read from the seat of a tier 1 pod, marks a find behind the rock
 * that the tier 1 scanner then shows as the find it is.
 */
public class CrateCaveScenario extends EvidenceScenario {
    private static final int SETTLE_TICKS = 30;
    private static final int TRANSMISSION_TICKS = 600;

    /** The cave's open cells at (ahead, up), inside a tier 1 scanner's 6 blocks sideways and 8 down. */
    private static final int[][] CAVE = {{3, -5}, {4, -5}, {5, -5}, {3, -4}, {4, -4}, {5, -4}};

    /** The cave's two crates, on its floor. */
    private static final int[][] CRATES = {{3, -5}, {5, -5}};

    /** The find the slip marks, at (ahead, up). */
    private static final int[] FIND = {-4, -6};

    @Override
    protected String name() {
        return "crate-caves";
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
            for (int tier : new int[] {2, 3}) {
                mount(server, tier == 3 ? PodRegistry.PROSPECTOR : PodRegistry.POD, tier);
                awaitSeated(context);
                if (tier == 2) {
                    // Joining a charter plays its layer 2 transmission over the map; let it finish.
                    context.waitTicks(TRANSMISSION_TICKS);
                }
                buildCave(server);
                context.waitTicks(SETTLE_TICKS);
                fullView(context, CRATES[0], "crate-caves-tier-" + tier);
                ScannerHudTest.leavePod(context, server);
            }
            mount(server, PodRegistry.POD, 1);
            awaitSeated(context);
            // A dark pod at depth plays a transmission over the cockpit; let it finish before the slip's still.
            context.waitTicks(TRANSMISSION_TICKS);
            ScannerHudTest.placeBesidePod(
                    server,
                    FIND[0],
                    FIND[1],
                    FindBlocks.of(FindKind.COLONY_RELICS).in(LayerBlocks.GREEN_SHALE.defaultBlockState()));
            context.waitTicks(SETTLE_TICKS);
            fullView(context, FIND, "survey-slip-tier-1-before");
            readSlip(server);
            context.waitTicks(SETTLE_TICKS);
            screenshot(context, "survey-slip-read");
            frame(context);
            fullView(context, FIND, "survey-slip-tier-1-after");
            ScannerHudTest.leavePod(context, server);
        }
    }

    /** The cave: its open cells carved in the scan plane, then the two crates on its floor. */
    private static void buildCave(TestServerContext server) {
        for (int[] cell : CAVE) {
            ScannerHudTest.placeBesidePod(server, cell[0], cell[1], Blocks.AIR.defaultBlockState());
        }
        for (int[] crate : CRATES) {
            ScannerHudTest.placeBesidePod(server, crate[0], crate[1], LayerBlocks.CAVE_CRATE.in(2, Direction.NORTH));
        }
    }

    /** The pilot reads a survey slip from the seat, as a right click with it in hand does. */
    private static void readSlip(TestServerContext server) {
        server.runOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ScannerRegistry.SURVEY_SLIP));
            ScannerRegistry.SURVEY_SLIP.use(player.level(), player, InteractionHand.MAIN_HAND);
        });
    }

    private static void awaitSeated(ClientGameTestContext context) {
        ClientWait.until(
                context,
                "the player riding a pod",
                client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
    }

    /**
     * The scanner's full view, zoomed in round {@code cell} with the pointer on it, so the line under the map names it.
     */
    private void fullView(ClientGameTestContext context, int[] cell, String still) {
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
        int x = pod[0] + cell[0] * zoom + zoom / 2;
        int y = pod[1] - cell[1] * zoom + zoom / 2;
        context.getInput().setCursorPos(x * scale + scale / 2.0, y * scale + scale / 2.0);
        context.waitTicks(5);
        for (int step = zoom; step < Math.max(zoom, ScannerViewScreen.fullZoom(scale) - 1); step++) {
            context.getInput().scroll(1);
            context.waitTicks(3);
        }
        context.waitTicks(10);
        screenshot(context, still);
        frame(context);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the full view closed", client -> client.gui.screen() == null);
    }

    // seats-pod: the scenario's own mount, as ScannerHudTest.mountFirstPlayer with a chassis of its choice
    private static void mount(TestServerContext server, EntityType<PodEntity> chassis, int scannerTier) {
        server.runOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            PodEntity pod = TestEntities.create(chassis, player.level());
            pod.setPos(player.position());
            player.level().addFreshEntity(pod);
            ScannerPods.fit(minecraftServer, player, pod, scannerTier);
            if (!player.startRiding(pod)) {
                throw new AssertionError("the player could not mount the new pod");
            }
        });
    }
}
