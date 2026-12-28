package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.FittedPods;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.SlotClicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Evidence scenario "pod-screen-layout" for #2361: the pod screen of a Mole, a Prospector, a Badger and a tug, each
 * with every part it takes, at the default window and at the 320 x 240 GUI, the latter in each view (#2365), and the
 * Badger's also at 400 x 240. A still of each, and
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
                int id = FittedPods.stage(context, singleplayer, type);
                PodScreen screen = FittedPods.openScreen(context, singleplayer, id);
                context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
                typeOut(context, () -> screen.typewriter().done());
                context.runOnClient(client -> client.gui.toastManager().clear());
                still(context, pod);

                narrowStills(context, pod, 320);
                if (type == PodRegistry.BADGER) {
                    narrowStills(context, pod, 400);
                    scrolledStills(context, singleplayer, screen, pod, id);
                }
                if (type == PodRegistry.POD) {
                    messageLine(context, singleplayer, screen, id);
                    shiftLines(context, singleplayer, id);
                }
                context.setScreen(() -> null);
                singleplayer
                        .getServer()
                        .runOnServer(server -> podOnServer(server, id).discard());
            }
        }
    }

    /** The rows of parts turned to the last (#928), at the default window and at 320 x 240. */
    private void scrolledStills(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodScreen screen, String pod, int id) {
        SlotClicks.hover(
                context,
                screen,
                context.computeOnClient(client -> screen.getMenu().partSlot(ComponentTrack.DRILL)));
        RealInput.scroll(context, -1);
        context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
        still(context, pod + "-last-parts");
        context.getInput().resizeWindow(640, 480);
        context.waitTicks(20);
        resizedStill(context, pod + "-last-parts-320x240");
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(10);
        // A part of another charter's in the last row, with the first rows shown: the bar's foot is marked for it.
        SlotClicks.hover(
                context,
                screen,
                context.computeOnClient(client -> screen.getMenu().partSlot(ComponentTrack.MAP_XRAY)));
        RealInput.scroll(context, 1);
        context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
        singleplayer
                .getServer()
                .runOnServer(server -> PodComponents.installAndDropReplaced(
                        podOnServer(server, id),
                        ComponentItems.mint(server, ComponentTrack.MAP_XRAY, 1, new CharterId(UUID.randomUUID()))));
        context.waitTicks(10);
        still(context, pod + "-void-part-below");
    }

    /** A still in each view at a 240 high GUI {@code width} wide, and back to the default window. */
    private void narrowStills(ClientGameTestContext context, String name, int width) {
        context.getInput().resizeWindow(width * 2, 480);
        context.waitTicks(20);
        resizedStill(context, name + "-" + width + "x240");
        context.clickScreenButton("CARGO");
        resizedStill(context, name + "-" + width + "x240-cargo");
        context.clickScreenButton("PARTS");
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(10);
    }

    /** The line a shift-click into the view not shown leaves, at 320 x 240: in the parts' view, then the cargo's. */
    private void shiftLines(ClientGameTestContext context, TestSingleplayerContext singleplayer, int id) {
        context.setScreen(() -> null);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.getInventory().clearContent();
            player.getInventory().add(OreRegistry.stack(OreType.GOLDIUM));
            player.getInventory().add(new ItemStack(Items.COAL, 4));
        });
        PodScreen screen = FittedPods.openScreen(context, singleplayer, id);
        context.getInput().resizeWindow(640, 480);
        context.waitTicks(20);
        shiftStill(context, screen, OreRegistry.item(OreType.GOLDIUM), "mole-shift-line-320x240");
        context.clickScreenButton("CARGO");
        shiftStill(context, screen, Items.COAL, "mole-shift-line-320x240-cargo");
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(10);
        context.setScreen(() -> null);
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .getInventory()
                        .clearContent());
    }

    private void shiftStill(ClientGameTestContext context, PodScreen screen, Item item, String name) {
        ClientWait.until(
                context,
                item + " in the pack",
                client -> screen.getMenu().slots.stream()
                        .anyMatch(slot -> slot.getItem().is(item)));
        SlotClicks.shiftClick(context, screen, SlotClicks.inventorySlot(context, screen, item));
        context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
        context.waitTicks(10);
        resizedStill(context, name);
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
        narrowStills(context, "mole-refusal", 320);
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
        narrowStills(context, "mole-loose-ore", 320);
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
