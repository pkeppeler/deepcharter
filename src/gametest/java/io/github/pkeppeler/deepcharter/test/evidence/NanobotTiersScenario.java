package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CataloguePanel;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.SpecSheetOpener;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.SpecSheetScreen;
import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.RepairStationClientTest;
import io.github.pkeppeler.deepcharter.test.RepairStationClientTest.Scene;
import io.github.pkeppeler.deepcharter.test.support.CatalogueScene;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RepairRows;
import io.github.pkeppeler.deepcharter.test.support.ScreenScroll;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.InputType;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Evidence scenario "nanobot-tiers" (#1671): the three nanobot tiers as a player meets them, at the narrowest GUI (320
 * wide) and the default (427 wide, the GUI scale 2 of the 854 x 480 window). The repair station's SUPPLIES rows of all
 * three with their prices, the MK 3 row focused so its spec line shows; the MK 3 spec sheet; and the hotbar with the
 * three icons side by side, their tier pips on the label.
 */
public class NanobotTiersScenario extends EvidenceScenario {
    private static final int GUI_SCALE = 2;
    private static final int[] GUI_WIDTHS = {320, 427};
    private static final int GUI_HEIGHT = 240;
    private static final int HOLD_FRAMES = 4;
    private static final int TICKS_PER_FRAME = 3;
    /** The narrowest GUI the inventory's catalogue (and so its sheet panel) draws at. */
    private static final int CATALOGUE_NARROWEST = 425;

    private static final List<Consumable> TIERS =
            List.of(Consumable.HULL_NANOBOTS, Consumable.HULL_NANOBOTS_MK2, Consumable.HULL_NANOBOTS_MK3);

    private static final List<String> LABELS =
            List.of("BUY HULL NANOBOTS MK 1", "BUY HULL NANOBOTS MK 2", "BUY HULL NANOBOTS MK 3");

    @Override
    protected String name() {
        return "nanobot-tiers";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            Scene scene = singleplayer.getServer().computeOnServer(RepairStationClientTest::setUp);
            singleplayer
                    .getServer()
                    .runOnServer(
                            server -> markBonusesFired(server, scene.charter().id()));
            ClientWait.until(
                    context,
                    "the charter's balance",
                    client -> client.player != null && ClientCharter.view().isPresent());
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                for (int slot = 0; slot < TIERS.size(); slot++) {
                    player.getInventory().setItem(slot, new ItemStack(RepairRegistry.item(TIERS.get(slot))));
                }
                player.getInventory().setSelectedSlot(TIERS.size());
            });
            context.runOnClient(client -> client.options.guiScale().set(GUI_SCALE));
            for (int width : GUI_WIDTHS) {
                shopRows(context, scene, width, "shop-nanobots-" + width);
                sheet(context, width, RepairRegistry.item(Consumable.HULL_NANOBOTS_MK3), "sheet-nanobots-mk3-" + width);
            }
            context.setScreen(() -> null);
            hold(context);
            screenshot(context, "hotbar-nanobots");
        }
    }

    /** Lays the open screen out {@code width} GUI pixels wide. */
    private static void layOut(ClientGameTestContext context, int width) {
        context.runOnClient(client ->
                Objects.requireNonNull(client.gui.screen(), "no screen is open").resize(width, GUI_HEIGHT));
    }

    /** The SUPPLIES tab scrolled to the three nanobot rows, the MK 3 row focused so its spec line shows. */
    private void shopRows(ClientGameTestContext context, Scene scene, int width, String still) {
        context.setScreen(() -> null);
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.station())));
        ClientWait.screen(context, RepairStationScreen.class);
        RepairStationScreen screen =
                context.computeOnClient(client -> ClientSession.screen(client, RepairStationScreen.class));
        layOut(context, width);
        context.runOnClient(client -> {
            screen.showTab(RepairStationScreen.Tab.SUPPLIES);
            // The first scroll that shows all three rows: the tiers stand together on the list.
            for (int first = 0; first < RepairRows.rowCount(screen) && !allShown(screen); first++) {
                ScreenScroll.scrollTo(screen, first);
            }
            for (String label : List.of("BUY HULL NANOBOTS MK 1", "BUY HULL NANOBOTS MK 2", "BUY HULL NANOBOTS MK 3")) {
                if (shown(screen, label).isEmpty()) {
                    throw new AssertionError("at " + width + " wide the SUPPLIES rows do not show '" + label + "'");
                }
            }
            // The keyboard's way to the tip: a click's focus shows none.
            client.setLastInputType(InputType.KEYBOARD_TAB);
            screen.setFocused(shown(screen, "BUY HULL NANOBOTS MK 3").orElseThrow());
        });
        hold(context);
        screenshot(context, still);
    }

    /** The MK 3 spec sheet: over the inventory's catalogue where it draws, else on the sheet's own screen. */
    private void sheet(ClientGameTestContext context, int width, Item item, String still) {
        context.setScreen(() -> null);
        if (width < CATALOGUE_NARROWEST) {
            context.runOnClient(client -> SpecSheetOpener.show(item));
            ClientWait.screen(context, SpecSheetScreen.class);
            layOut(context, width);
        } else {
            CatalogueScene.openInventory(context);
            layOut(context, width);
            CataloguePanel panel = CatalogueScene.panel(context);
            context.runOnClient(client -> SpecSheetOpener.show(item));
            ClientWait.until(context, "the sheet of " + item, client -> panel.sheetItem() == item);
        }
        hold(context);
        screenshot(context, still);
    }

    private static boolean allShown(Screen screen) {
        return LABELS.stream().allMatch(label -> shown(screen, label).isPresent());
    }

    private static Optional<CrtButton> shown(Screen screen, String label) {
        return screen.children().stream()
                .filter(CrtButton.class::isInstance)
                .map(CrtButton.class::cast)
                .filter(button -> button.getMessage().getString().startsWith(label))
                .findFirst();
    }

    /** Frames with the toasts cleared: the set-up's directive toasts would cover the rows. */
    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            // The founding queued the employer's transmission, and the set-up's directive toasts; both would cover
            // the stills.
            context.runOnClient(client -> {
                TransmissionOverlay.reset();
                client.gui.toastManager().clear();
            });
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }
}
