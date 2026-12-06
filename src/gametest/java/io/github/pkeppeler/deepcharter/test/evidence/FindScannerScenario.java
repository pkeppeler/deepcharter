package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Evidence scenario "find-scanner" for #1659: in layer 2, a find of each kind in the green shale beside the pod, seen
 * by a tier 1 scanner (the rock it sits in), a tier 2 (a glint: something's here) and a tier 3 on a Prospector (the
 * find, its kind drawn).
 */
public class FindScannerScenario extends EvidenceScenario {
    private static final int SETTLE_TICKS = 30;
    private static final int TRANSMISSION_TICKS = 600;

    /** A find of each kind at (ahead, up), inside a tier 1 scanner's 6 blocks sideways and 8 down. */
    private static final int[][] FINDS = {{3, -3}, {-4, -5}, {5, -7}};

    @Override
    protected String name() {
        return "find-scanner";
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
            for (int tier = 1; tier <= 3; tier++) {
                mount(server, tier == 3 ? PodRegistry.PROSPECTOR : PodRegistry.POD, tier);
                ClientWait.until(
                        context,
                        "the player riding a pod",
                        client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
                if (tier == 1) {
                    // Joining a charter plays its layer 2 transmission over the map; let it finish.
                    context.waitTicks(TRANSMISSION_TICKS);
                }
                BlockState rock = LayerBlocks.GREEN_SHALE.defaultBlockState();
                FindKind[] kinds = FindKind.values();
                for (int i = 0; i < FINDS.length; i++) {
                    ScannerHudTest.placeBesidePod(
                            server,
                            FINDS[i][0],
                            FINDS[i][1],
                            FindBlocks.of(kinds[i]).in(rock));
                }
                context.waitTicks(SETTLE_TICKS);
                fullView(context, tier);
                ScannerHudTest.leavePod(context, server);
            }
        }
    }

    /**
     * The scanner's full view, zoomed in a few steps round the first find with the pointer on it, so the line under the
     * map names the cell as the tier reads it.
     */
    private void fullView(ClientGameTestContext context, int tier) {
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
        int findX = pod[0] + FINDS[0][0] * zoom + zoom / 2;
        int findY = pod[1] - FINDS[0][1] * zoom + zoom / 2;
        context.getInput().setCursorPos(findX * scale + scale / 2.0, findY * scale + scale / 2.0);
        context.waitTicks(5);
        for (int step = zoom; step < Math.max(zoom, ScannerViewScreen.fullZoom(scale) - 1); step++) {
            context.getInput().scroll(1);
            context.waitTicks(3);
        }
        context.waitTicks(10);
        screenshot(context, "find-scanner-tier-" + tier);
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
