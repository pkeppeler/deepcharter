package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.pad.PadScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.pad.PadRegistry;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.OutpostScene;
import io.github.pkeppeler.deepcharter.test.support.OutpostScene.Scene;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "pad-trip" for #2208: a charter sets a pad plate in its layer 1 outpost, and its pilot goes home to
 * Prosperity from the seat by the fuel pump's PADS button, and back again.
 */
public class PadTripScenario extends EvidenceScenario {
    private static final float FACE_NORTH = 180f;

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
            singleplayer.getServer().runOnServer(server -> {
                OutpostScene.build(server, scene);
                Charters.deposit(server, scene.charter(), 10_000);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                if (!Buildings.wake(player, Building.HOIST_HOUSE)) {
                    throw new AssertionError("the Hoist House should wake");
                }
                BlockPos floor = scene.floor().offset(-3, 0, 0);
                ItemStack plate = new ItemStack(PadRegistry.PLATE_ITEM);
                player.setItemInHand(InteractionHand.MAIN_HAND, plate);
                plate.useOn(new UseOnContext(
                        player,
                        InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(floor), Direction.UP, floor, false)));
                OutpostScene.standIn(server, scene, 0.5, 0.5, 90f, 30f);
            });
            context.waitTicks(40);
            clearTransmissions(context);
            still(context, "pad-1-plate-in-the-hall");

            singleplayer.getServer().runOnServer(server -> {
                OutpostScene.standIn(server, scene, -2.5, 0.5, FACE_NORTH, 5f);
                PodEntity pod = OutpostScene.parkPod(server, scene, -2.5, 0.5, 100f);
                pod.setYRot(FACE_NORTH);
                if (!server.getPlayerList().getPlayers().getFirst().startRiding(pod)) {
                    throw new AssertionError("the pilot could not mount the pod");
                }
            });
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
            record(context, 40);
            still(context, "pad-5-on-the-plate");
        }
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
