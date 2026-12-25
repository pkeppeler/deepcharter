package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.FittedPods;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.SlotClicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartUnits;
import io.github.pkeppeler.deepcharter.upgrade.UnitTier;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Evidence scenario "pod-screen-shift-click" for #2412: a Badger whose hold page 1 is full takes a shift-clicked stack
 * on page 2 and says so, in the narrow window too, then the page is turned to it; then a tier 2 drill unit is
 * shift-clicked onto the fitted tier 1 drill, swaps in and is said. Stills of each step.
 */
public class PodScreenShiftClickScenario extends EvidenceScenario {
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
        return "pod-screen-shift-click";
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
                for (int i = 0; i < PodMenu.HOLD_WINDOW; i++) {
                    pod.cargo().setAt(pod, HoldReason.BY_HAND, i, new ItemStack(Items.STICK, 64));
                }
                ItemStack unit = new ItemStack(PartUnits.unit(ComponentTrack.DRILL));
                unit.set(PartUnits.UNIT_TIER, new UnitTier(2));
                player.getInventory().add(new ItemStack(Items.TORCH, 16));
                player.getInventory().add(unit);
            });
            PodScreen screen = FittedPods.openScreen(context, singleplayer, id);
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            typeOut(context, () -> screen.typewriter().done());
            still(context, "page-one-full");

            shiftClick(context, screen, SlotClicks.inventorySlot(context, screen, Items.TORCH));
            still(context, "stowed-on-page-two");
            context.getInput().resizeWindow(NARROW_WIDTH, NARROW_HEIGHT);
            ClientWait.until(
                    context,
                    "the narrow layout",
                    client -> !screen.shows(screen.getMenu().holdSlot(0)));
            resizedStill(context, "narrow-stowed-on-page-two");
            context.getInput().resizeWindow(WINDOW_WIDTH, WINDOW_HEIGHT);
            ClientWait.until(
                    context,
                    "the wide layout",
                    client -> screen.shows(screen.getMenu().holdSlot(0)));
            context.clickScreenButton(">");
            ClientWait.until(context, "page 2", client -> screen.getMenu().page() == 1);
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            still(context, "page-two");

            shiftClick(
                    context, screen, SlotClicks.inventorySlot(context, screen, PartUnits.unit(ComponentTrack.DRILL)));
            ClientWait.until(
                    context,
                    "the tier 2 drill in its slot",
                    client -> ComponentItems.labelOf(screen.getMenu()
                                    .partSlot(ComponentTrack.DRILL)
                                    .getItem())
                            .map(label -> label.tier() == 2)
                            .orElse(false));
            still(context, "tier-two-drill-swapped-in");
            context.setScreen(() -> null);
        }
    }

    private void shiftClick(ClientGameTestContext context, PodScreen screen, Slot slot) {
        SlotClicks.hover(context, screen, slot);
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
        SlotClicks.shiftClick(context, screen, slot);
        context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
        context.waitTicks(10);
    }
}
