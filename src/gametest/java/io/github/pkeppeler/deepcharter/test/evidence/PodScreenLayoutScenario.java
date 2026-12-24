package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.FittedPods;
import io.github.pkeppeler.deepcharter.test.support.SlotClicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;

/**
 * Evidence scenario "pod-screen-layout" for #2361: the pod screen of a Mole, a Prospector, a Badger and a tug, each
 * with every part it takes, at the default window and at the 320 x 240 GUI. A still of each, and
 * of the Mole's with a refusal and with the loose-ore line, which its pilot sees from the seat.
 */
public class PodScreenLayoutScenario extends EvidenceScenario {
    /** Where the cursor waits: off the window, so no slot shows a tooltip. */
    private static final double OFF_SCREEN = -10_000;

    @Override
    protected String name() {
        return "pod-screen-layout";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.arrived(context, singleplayer.getServer());
            for (EntityType<PodEntity> type : FittedPods.TYPES) {
                String pod = FittedPods.nameOf(type);
                int id = singleplayer.getServer().computeOnServer(server -> {
                    ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                    return FittedPods.beside(server, player, type).getId();
                });
                ClientWait.until(
                        context,
                        "the " + pod + " on the client",
                        client -> ClientSession.player(client).level().getEntity(id) instanceof PodEntity);
                singleplayer.getServer().runOnServer(server -> {
                    ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                    FittedPods.open(player, podOnServer(server, id));
                });
                ClientWait.screen(context, PodScreen.class);
                PodScreen screen = context.computeOnClient(client -> ClientSession.screen(client, PodScreen.class));
                ClientWait.until(
                        context,
                        "the parts on the screen",
                        client -> screen.getMenu()
                                .partSlot(ComponentTrack.FUEL_TANK)
                                .hasItem());
                context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
                typeOut(context, () -> screen.typewriter().done());
                context.runOnClient(client -> client.gui.toastManager().clear());
                still(context, pod);

                narrowStill(context, pod);
                if (type == PodRegistry.POD) {
                    messageLine(context, singleplayer, screen, id);
                }
                context.setScreen(() -> null);
                singleplayer
                        .getServer()
                        .runOnServer(server -> podOnServer(server, id).discard());
            }
        }
    }

    /** A still at the 320 x 240 GUI, and back to the default window. */
    private void narrowStill(ClientGameTestContext context, String name) {
        context.getInput().resizeWindow(640, 480);
        context.waitTicks(20);
        resizedStill(context, name + "-320x240");
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(10);
    }

    /** The line under the parts: a refused click on a fitted part, then the pilot's ore in the pack. */
    private void messageLine(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodScreen onFoot, int id) {
        SlotClicks.click(
                context,
                onFoot,
                context.computeOnClient(client -> onFoot.getMenu().partSlot(ComponentTrack.DRILL)));
        ClientWait.until(
                context, "the refusal", client -> onFoot.getMenu().refusal().isPresent());
        context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
        still(context, "mole-refusal");
        narrowStill(context, "mole-refusal");
        context.runOnClient(client -> ClientSession.player(client).closeContainer());

        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.getInventory().add(OreRegistry.stack(OreType.GOLDIUM));
            if (!player.startRiding(podOnServer(server, id), true, false)) {
                throw new AssertionError("the pilot should board");
            }
        });
        ClientWait.until(
                context,
                "the pilot in the seat with ore in the pack",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity
                        && ClientSession.player(client).getInventory().countItem(OreRegistry.item(OreType.GOLDIUM))
                                > 0);
        context.getInput().pressKey(options -> options.keyInventory);
        ClientWait.screen(context, PodScreen.class);
        context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
        still(context, "mole-loose-ore");
        narrowStill(context, "mole-loose-ore");
        context.setScreen(() -> null);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.stopRiding();
            player.getInventory().clearContent();
        });
        ClientWait.until(
                context,
                "the pilot out of the seat",
                client -> ClientSession.player(client).getVehicle() == null);
    }
}
