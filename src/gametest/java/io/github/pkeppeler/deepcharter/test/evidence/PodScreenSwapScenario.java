package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.FittedPods;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.SlotClicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartUnits;
import io.github.pkeppeler.deepcharter.upgrade.UnitTier;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Evidence scenario "pod-screen-swap" for #2412: a tier 2 drill unit's tooltip says what it replaces; shift-clicked
 * onto the fitted tier 1 drill it swaps in and the message line says so, in the narrow window too, where the full hold,
 * the void part and the wreck's lines are shown after. Stills of each step.
 */
public class PodScreenSwapScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int TYPING_FRAMES = 60;
    private static final int HOLD_FRAMES = 12;
    /** The default window, and the smallest, both at GUI scale 2. */
    private static final int WINDOW_WIDTH = 854;

    private static final int WINDOW_HEIGHT = 480;
    private static final int NARROW_WIDTH = 640;
    private static final int NARROW_HEIGHT = 480;
    /** Where the cursor waits: off the window, so no slot shows a tooltip. */
    private static final double OFF_SCREEN = -10_000;

    @Override
    protected String name() {
        return "pod-screen-swap";
    }

    @Override
    protected Pacing pacing() {
        return new Pacing(TICKS_PER_FRAME, TYPING_FRAMES, HOLD_FRAMES);
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.arrived(context, singleplayer.getServer());
            int id = FittedPods.stage(context, singleplayer, PodRegistry.BADGER);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                if (!(player.level().getEntity(id) instanceof PodEntity pod)) {
                    throw new AssertionError("no pod " + id + " on the server");
                }
                ScannerPods.fit(server, player, pod, ComponentTrack.DRILL, 1);
                ItemStack unit = new ItemStack(PartUnits.unit(ComponentTrack.DRILL));
                unit.set(PartUnits.UNIT_TIER, new UnitTier(2));
                player.getInventory().add(unit);
            });
            PodScreen screen = FittedPods.openScreen(context, singleplayer, id);
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            typeOut(context, () -> screen.typewriter().done());
            still(context, "tier-one-fitted");
            Slot unit = SlotClicks.inventorySlot(context, screen, PartUnits.unit(ComponentTrack.DRILL));
            SlotClicks.hover(context, screen, unit);
            still(context, "tooltip-says-what-it-replaces");
            SlotClicks.shiftClick(context, screen, unit);
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            ClientWait.until(
                    context,
                    "the tier 2 drill in its slot",
                    client -> ComponentItems.labelOf(screen.getMenu()
                                    .partSlot(ComponentTrack.DRILL)
                                    .getItem())
                            .map(label -> label.tier() == 2)
                            .orElse(false));
            still(context, "tier-two-drill-swapped-in");
            context.getInput().resizeWindow(NARROW_WIDTH, NARROW_HEIGHT);
            ClientWait.until(
                    context,
                    "the narrow layout",
                    client -> !screen.shows(screen.getMenu().holdSlot(0)));
            resizedStill(context, "narrow-swap-line");
            narrowRefusals(context, singleplayer, screen, id);
            context.getInput().resizeWindow(WINDOW_WIDTH, WINDOW_HEIGHT);
            ClientWait.until(
                    context,
                    "the wide layout",
                    client -> screen.shows(screen.getMenu().holdSlot(0)));
            context.setScreen(() -> null);
        }
    }

    /** The full hold's line, the void part's and the wreck's, in the narrow window. */
    private void narrowRefusals(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodScreen screen, int id) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = pod(player, id);
            for (int i = 0; i < PodStats.of(pod).cargoSlots(); i++) {
                pod.cargo().setAt(pod, HoldReason.BY_HAND, i, new ItemStack(Items.STICK, 64));
            }
            player.getInventory().add(new ItemStack(Items.TORCH, 5));
        });
        shiftFromPack(context, screen, Items.TORCH);
        ClientWait.until(
                context,
                "the full hold's line",
                client -> screen.getMenu().refusal().isPresent());
        resizedStill(context, "narrow-full-hold");

        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = pod(player, id);
            CharterId other = Charters.charterOfOrThrow(server, new UUID(0L, 1L))
                    .map(Charter::id)
                    .orElseGet(() -> {
                        Charters.found(server, new UUID(0L, 1L), "Another Charter");
                        return Charters.charterOfOrThrow(server, new UUID(0L, 1L))
                                .orElseThrow()
                                .id();
                    });
            PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.DRILL, 1, other));
            player.getInventory().clearContent();
            player.getInventory().add(new ItemStack(PartUnits.unit(ComponentTrack.DRILL)));
        });
        ClientWait.until(
                context,
                "the void part in the drill's slot",
                client -> ComponentItems.labelOf(
                                screen.getMenu().partSlot(ComponentTrack.DRILL).getItem())
                        .map(label -> label.tier() == 1)
                        .orElse(false));
        shiftFromPack(context, screen, PartUnits.unit(ComponentTrack.DRILL));
        context.waitTicks(10);
        resizedStill(context, "narrow-void-part");

        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = pod(player, id);
            pod.cargo().setAt(pod, HoldReason.BY_HAND, 0, ItemStack.EMPTY);
            pod.damageHull(pod.maxHull());
            player.getInventory().add(new ItemStack(Items.COAL, 5));
        });
        ClientWait.until(
                context,
                "the wreck and its freed slot on the client",
                client -> ClientSession.player(client).level().getEntity(id) instanceof PodEntity pod
                        && Wrecks.isWreck(pod)
                        && screen.getMenu().occupied() < screen.getMenu().capacity());
        shiftFromPack(context, screen, Items.COAL);
        ClientWait.until(
                context,
                "the wreck's line",
                client -> screen.getMenu().refusal().isPresent());
        resizedStill(context, "narrow-wreck");
    }

    private static PodEntity pod(ServerPlayer player, int id) {
        if (player.level().getEntity(id) instanceof PodEntity pod) {
            return pod;
        }
        throw new AssertionError("no pod " + id + " on the server");
    }

    private void shiftFromPack(ClientGameTestContext context, PodScreen screen, Item item) {
        ClientWait.until(
                context,
                item + " in the pack",
                client -> screen.getMenu().slots.stream()
                        .anyMatch(slot -> slot.container instanceof Inventory
                                && slot.getItem().is(item)));
        SlotClicks.shiftClick(context, screen, SlotClicks.inventorySlot(context, screen, item));
        context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
    }
}
