package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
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

/**
 * Evidence scenario "pod-screen-swap" for #2412: a tier 2 drill unit's tooltip says what it replaces; shift-clicked
 * onto the fitted tier 1 drill it swaps in and the message line says so, in the narrow window too. Stills of each step.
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
            context.getInput().resizeWindow(WINDOW_WIDTH, WINDOW_HEIGHT);
            ClientWait.until(
                    context,
                    "the wide layout",
                    client -> screen.shows(screen.getMenu().holdSlot(0)));
            context.setScreen(() -> null);
        }
    }
}
