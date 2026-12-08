package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.suit.SuitGaugeHud;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.outpost.DepthRatings;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.OutpostScene;
import io.github.pkeppeler.deepcharter.test.support.OutpostScene.Scene;
import io.github.pkeppeler.deepcharter.test.support.SuitScenes;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Evidence scenario "deep-outpost" for #1063: the outpost kit at the floor of layer 3. The pilot uses the kit at the
 * bottom of a shaft on layer 3's floor; the hall unfolds, and the chat says its shell leaks (the crust and rock the kit
 * leaves in its pit and hatch fall short of layer 3's pressure) and how to fix it. The suit gauge runs inside, and the
 * pump's risk line says what leaks. Patched with slag brick, the hall holds: the gauge refills and the risk line turns
 * green.
 */
public class DeepOutpostScenario extends EvidenceScenario {
    private static final int LAYER = 3;
    private static final int TICKS_PER_FRAME = 3;
    private static final int TYPING_FRAMES = 45;
    private static final int HOLD_FRAMES = 8;
    private static final float FACE_NORTH = 180f;
    private static final float LOOK_SLIGHTLY_DOWN = 8f;
    /**
     * Blocks round the player whose chunks the client must hold before a still: the shaft's stone and a little more.
     */
    private static final int SETTLE_RADIUS = 16;

    @Override
    protected String name() {
        return "deep-outpost";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            Scene scene = singleplayer.getServer().computeOnServer(server -> OutpostScene.stage(server, LAYER));
            ClientWait.until(
                    context,
                    "the player in layer 3 with the charter's balance",
                    client -> client.player != null
                            && TestLayers.clientIsIn(client, LAYER)
                            && ClientCharter.view().isPresent());
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = first(server);
                player.setPermanentlyInvulnerable(true);
                OutpostScene.build(server, scene);
                OutpostScene.standIn(server, scene, 0.5, 3.5, FACE_NORTH, LOOK_SLIGHTLY_DOWN);
                SuitScenes.setReserve(player, 150f, true);
            });
            ClientWait.until(
                    context,
                    "the suit leaking in the new hall",
                    client -> SuitGaugeHud.gauge(client)
                            .filter(gauge -> gauge.label().getString().startsWith("SUIT 1:"))
                            .isPresent());
            settle(context);
            hold(context);
            screenshot(context, "deep-outpost-2-hall-leaks");

            // The pump is in the server's reach from the middle of the floor.
            singleplayer
                    .getServer()
                    .runOnServer(
                            server -> OutpostScene.standIn(server, scene, 0.5, 0.5, FACE_NORTH, LOOK_SLIGHTLY_DOWN));
            context.waitTicks(10);
            openPump(context, scene.pump());
            screenshot(context, "deep-outpost-3-pump-says-what-leaks");
            context.setScreen(() -> null);

            singleplayer.getServer().runOnServer(server -> {
                OutpostData.Outpost outpost = OutpostData.get(server)
                        .of(scene.charter(), LAYER)
                        .orElseThrow(() -> new AssertionError("the kit recorded no outpost in layer 3"));
                SuitScenes.rateShell(
                        TestLayers.level(server, LAYER),
                        outpost,
                        DepthRatings.forLayer(LAYER).orElseThrow());
                // Low enough that the refilling gauge still shows when the still is taken.
                SuitScenes.setReserve(first(server), 20f, true);
                OutpostScene.standIn(server, scene, 0.5, 3.5, FACE_NORTH, LOOK_SLIGHTLY_DOWN);
            });
            // The leak line said at the build is out of date now.
            context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
            ClientWait.until(
                    context,
                    "the suit refilling in the patched hall",
                    client -> SuitGaugeHud.gauge(client)
                            .filter(gauge -> gauge.label().getString().equals("SUIT REFILLING"))
                            .isPresent());
            settle(context);
            hold(context);
            screenshot(context, "deep-outpost-4-patched-hall-holds");

            singleplayer
                    .getServer()
                    .runOnServer(
                            server -> OutpostScene.standIn(server, scene, 0.5, 0.5, FACE_NORTH, LOOK_SLIGHTLY_DOWN));
            context.waitTicks(10);
            openPump(context, scene.pump());
            screenshot(context, "deep-outpost-5-pump-says-it-holds");
            context.setScreen(() -> null);
        }
    }

    private static ServerPlayer first(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private void openPump(ClientGameTestContext context, BlockPos at) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(at)));
        ClientWait.screen(context, FuelPumpScreen.class);
        for (int i = 0; i < TYPING_FRAMES; i++) {
            boolean done = context.computeOnClient(
                    client -> ClientSession.screen(client, Screen.class) instanceof TerminalViewScreen view
                            && view.typewriter().done());
            if (done) {
                break;
            }
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
        hold(context);
    }

    /**
     * Clears the transmissions and toasts, and waits until the client holds the chunks round the player and has meshed
     * every section in view: the gauge reads the server's state, so it shows before a place just teleported to is
     * drawn.
     */
    private static void settle(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
        BlockPos at =
                context.computeOnClient(client -> ClientSession.player(client).blockPosition());
        ClientWait.chunksAround(context, at.getX(), at.getZ(), SETTLE_RADIUS);
        ClientWait.until(
                context, "every section in view rendered", client -> client.levelRenderer.hasRenderedAllSections());
    }

    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }
}
