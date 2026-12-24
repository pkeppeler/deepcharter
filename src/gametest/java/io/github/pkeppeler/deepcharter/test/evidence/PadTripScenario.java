package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.pad.PadScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.OutpostScene;
import io.github.pkeppeler.deepcharter.test.support.OutpostScene.Scene;
import io.github.pkeppeler.deepcharter.test.support.PadScene;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

/**
 * Evidence scenario "pad-trip" for #2208: a charter sets a pad plate in its layer 1 outpost, and its pilot goes home to
 * Prosperity from the seat by the fuel pump's PADS button, and back again.
 */
public class PadTripScenario extends EvidenceScenario {

    @Override
    protected String name() {
        return "pad-trip";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            Scene scene = singleplayer.getServer().computeOnServer(OutpostScene::stage);
            ClientWait.until(
                    context,
                    "the player in layer 1",
                    client -> client.player != null && TestLayers.clientIsIn(client, 1));
            // The Hoist House before its fuse: the shutter in its door, on the town's west side.
            singleplayer.getServer().runOnServer(server -> standInTown(server, -14, -33, -90f));
            ClientWait.until(
                    context,
                    "the player in town",
                    client -> client.level != null && TestLayers.clientIsIn(client, LayerChain.SURFACE));
            context.waitTicks(60);
            clearTransmissions(context);
            // The town is at night: the still needs light to show the shutter.
            nightVision(singleplayer);
            context.waitTicks(20);
            context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
            still(context, "pad-0-the-shut-door");
            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            server.getPlayerList().getPlayers().getFirst().removeAllEffects());

            singleplayer.getServer().runOnServer(server -> OutpostScene.standIn(server, scene, 0.5, 2.5, 180f, 10f));
            ClientWait.until(
                    context,
                    "the player back in layer 1",
                    client -> client.level != null && TestLayers.clientIsIn(client, 1));
            singleplayer.getServer().runOnServer(server -> {
                PadScene.build(server, scene);
                OutpostScene.standIn(server, scene, 0.5, 0.5, 90f, 30f);
            });
            context.waitTicks(40);
            clearTransmissions(context);
            // The still is taken in the hall's own light, once the hall is lit and drawn.
            ClientWait.chunksAround(context, scene.floor().getX(), scene.floor().getZ(), 8);
            ClientWait.lightSettled(
                    context,
                    singleplayer.getServer(),
                    1,
                    scene.floor().getX(),
                    scene.floor().getZ(),
                    8);
            ClientWait.until(context, "the hall drawn", client -> client.levelRenderer.hasRenderedAllSections());
            context.waitTicks(10);
            still(context, "pad-1-plate-in-the-hall");
            singleplayer.getServer().runOnServer(server -> PadScene.seatOnPlate(server, scene));
            context.waitTicks(30);
            goByPad(context, scene.pump(), "pad-2-pads-home");
            ClientWait.until(
                    context,
                    "the client back on the surface",
                    client -> client.level != null && TestLayers.clientIsIn(client, LayerChain.SURFACE));
            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
            record(context, 40);
            still(context, "pad-3-at-the-apron");
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));

            BlockPos townPump = singleplayer
                    .getServer()
                    .computeOnServer(server -> Colony.anchor(server, ColonyAnchor.FUEL_PUMP)
                            .orElseThrow(() -> new AssertionError("the colony is built")));
            goByPad(context, townPump, "pad-4-pads-out");
            ClientWait.until(
                    context,
                    "the client back in layer 1",
                    client -> client.level != null && TestLayers.clientIsIn(client, 1));
            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
            nightVision(singleplayer);
            record(context, 40);
            still(context, "pad-5-on-the-plate");
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));

            // Ore in the hold: the press is refused, and the page stays open with its row greyed.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                if (player.getVehicle() instanceof PodEntity pod) {
                    pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
                }
            });
            PadScene.openPads(context, scene.pump());
            context.waitTicks(10);
            still(context, "pad-6-greyed-row");
            context.runOnClient(client -> client.gui.setScreen(null));

            // Ore in the pack instead: the row is open, and the press answers on the page with who carries what.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                if (player.getVehicle() instanceof PodEntity pod) {
                    pod.cargo().takeAll(pod, HoldReason.DUMPED);
                }
                player.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
            });
            PadScene.openPads(context, scene.pump());
            PadScreen refused = context.computeOnClient(client -> ClientSession.screen(client, PadScreen.class));
            String row = context.computeOnClient(client ->
                    refused.destinationButtons().getFirst().getMessage().getString());
            context.clickScreenButton(row);
            ClientWait.until(
                    context,
                    "the refusal on the page",
                    client -> DrawnText.of(refused).stream()
                            .anyMatch(line -> line.text().contains("You carry")));
            clearTransmissions(context);
            typeOut(context, () -> refused.typewriter().done());
            still(context, "pad-6b-refused-press");
            context.runOnClient(client -> client.gui.setScreen(null));

            // The desk in the Hoist House: it sells no second plate, and says why.
            singleplayer.getServer().runOnServer(server -> {
                server.getPlayerList().getPlayers().getFirst().stopRiding();
                standInTown(server, -8, -33, -90f);
            });
            ClientWait.until(
                    context,
                    "the player in the Hoist House",
                    client -> client.level != null && TestLayers.clientIsIn(client, LayerChain.SURFACE));
            context.waitTicks(40);
            BlockPos desk = singleplayer.getServer().computeOnServer(server -> town(server, -6, -33));
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(desk)));
            ClientWait.screen(context, PadScreen.class);
            clearTransmissions(context);
            typeOut(context);
            still(context, "pad-7-the-desk");
            context.runOnClient(client -> client.gui.setScreen(null));

            // Another crew's shared outpost, listed by its charter's name.
            singleplayer.getServer().runOnServer(server -> {
                joinAsGuest(server, scene);
                standInTown(server, -22, -11, 180f);
            });
            context.waitTicks(40);
            PadScene.openPads(context, townPump);
            context.waitTicks(10);
            clearTransmissions(context);
            still(context, "pad-8-a-shared-outpost");
        }
    }

    private static void nightVision(TestSingleplayerContext singleplayer) {
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .addEffect(new MobEffectInstance(
                                MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION, 0, false, false)));
    }

    private static BlockPos town(MinecraftServer server, int x, int z) {
        BlockPos centre = Colony.placed(server)
                .orElseThrow(() -> new AssertionError("the colony is built"))
                .center();
        return centre.offset(x, 1, z);
    }

    private static void standInTown(MinecraftServer server, int x, int z, float yaw) {
        BlockPos at = town(server, x, z);
        server.getPlayerList()
                .getPlayers()
                .getFirst()
                .teleportTo(server.overworld(), at.getX() + 0.5, at.getY(), at.getZ() + 0.5, Set.of(), yaw, 5f, true);
    }

    /** The player leaves their charter to a partner, who shares its outposts, and founds another of their own. */
    private static void joinAsGuest(MinecraftServer server, Scene scene) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        UUID partner = UUID.randomUUID();
        if (Charters.signOn(server, partner, scene.charter()).isPresent()
                || Charters.leave(server, player.getUUID()).isPresent()
                || Charters.setOutpostsShared(server, partner, true).isPresent()
                || Charters.found(server, player.getUUID(), "Night Shift").isPresent()) {
            throw new AssertionError("the player should join another crew as its guest");
        }
        Charters.charterOfOrThrow(server, player.getUUID())
                .ifPresent(charter -> TestMoney.deposit(server, charter.id(), 10_000));
    }

    /** Opens the pump at {@code pump}, presses PADS and the first destination, taking a still named {@code still}. */
    private void goByPad(ClientGameTestContext context, BlockPos pump, String still) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(pump)));
        ClientWait.screen(context, FuelPumpScreen.class);
        clearTransmissions(context);
        FuelPumpScreen pumpScreen =
                context.computeOnClient(client -> ClientSession.screen(client, FuelPumpScreen.class));
        typeOut(context, () -> pumpScreen.typewriter().done());
        still(context, still + "-button");
        context.clickScreenButton("PADS");
        ClientWait.screen(context, PadScreen.class);
        PadScreen screen = context.computeOnClient(client -> ClientSession.screen(client, PadScreen.class));
        typeOut(context, () -> screen.typewriter().done());
        still(context, still);
        String label = context.computeOnClient(
                client -> screen.destinationButtons().getFirst().getMessage().getString());
        context.clickScreenButton(label);
        // The count: stand still while the pad sparks.
        record(context, 6);
        screenshot(context, still + "-count");
    }

    private void record(ClientGameTestContext context, int frames) {
        for (int i = 0; i < frames; i++) {
            context.waitTicks(2);
            frame(context);
        }
        clearTransmissions(context);
    }

    private static void clearTransmissions(ClientGameTestContext context) {
        context.runOnClient(client -> TransmissionOverlay.reset());
    }
}
