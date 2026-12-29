package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPages;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CataloguePanel;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.SpecSheetOpener;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.SpecSheetScreen;
import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.RepairStationClientTest;
import io.github.pkeppeler.deepcharter.test.RepairStationClientTest.Scene;
import io.github.pkeppeler.deepcharter.test.support.CatalogueScene;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HandbookSheets;
import io.github.pkeppeler.deepcharter.test.support.ScreenScroll;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Evidence scenario "hand-drill-ui" (#1647): everything the player reads about the two drills, at the narrowest GUI
 * (320 wide) and the default (427 wide). Each screen is laid out at that width, as the layout gate does (evidence
 * frames keep the 854 x 480 window), so each still is the layout a player of that width sees: the
 * repair station's SUPPLIES rows for both drills with their prices, each drill's spec sheet (its uses and the time a
 * block in each layer it cuts), the hand drill's tooltip with vanilla's attribute lines under it, and the handbook page
 * that tells of hard rock and the drills.
 */
public class HandDrillUiScenario extends EvidenceScenario {
    private static final int GUI_SCALE = 2;
    private static final int[] GUI_WIDTHS = {320, 427};
    /** The GUI height at scale 2 of the 854 x 480 window every evidence frame keeps. */
    private static final int GUI_HEIGHT = 240;

    private static final int HOLD_FRAMES = 4;
    private static final int TICKS_PER_FRAME = 3;
    /** The narrowest GUI the catalogue's panels draw at; narrower, a sheet opens on its own screen. */
    private static final int CATALOGUE_NARROWEST = 425;
    /** More rows than the SUPPLIES tab holds: scrolling to it stops at the list's end. */
    private static final int MAX_ROWS = 60;
    /** The chapter whose text tells of hard rock and names the drills: Staying Safe. */
    private static final String CHAPTER = "staying_safe";

    @Override
    protected String name() {
        return "hand-drill-ui";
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
            Item hand = RepairRegistry.item(Consumable.HAND_DRILL);
            Item rock = RepairRegistry.item(Consumable.ROCK_DRILL);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.getInventory().setItem(0, new ItemStack(hand));
                player.getInventory().setItem(1, new ItemStack(rock));
                player.getInventory().setSelectedSlot(2);
            });
            context.runOnClient(client -> client.options.guiScale().set(GUI_SCALE));
            for (int width : GUI_WIDTHS) {
                shopRows(context, scene, width, "shop-drills-" + width);
                sheet(context, width, hand, "sheet-hand-drill-" + width);
                sheet(context, width, rock, "sheet-rock-drill-" + width);
                tooltip(context, width, "tooltip-hand-drill-" + width);
                handbookPage(context, width, "handbook-hard-rock-" + width);
            }
            context.setScreen(() -> null);
        }
    }

    /** Lays the open screen out {@code width} GUI pixels wide. */
    private static void layOut(ClientGameTestContext context, int width) {
        context.runOnClient(client ->
                Objects.requireNonNull(client.gui.screen(), "no screen is open").resize(width, GUI_HEIGHT));
    }

    /** The SUPPLIES tab at its end, where both drills' rows show with their prices. */
    private void shopRows(ClientGameTestContext context, Scene scene, int width, String still) {
        context.setScreen(() -> null);
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.station())));
        ClientWait.screen(context, RepairStationScreen.class);
        RepairStationScreen screen =
                context.computeOnClient(client -> ClientSession.screen(client, RepairStationScreen.class));
        layOut(context, width);
        context.runOnClient(client -> screen.showTab(RepairStationScreen.Tab.SUPPLIES));
        // The drills are the tab's last rows: the list at its end shows both, whole.
        context.runOnClient(client -> ScreenScroll.scrollTo(screen, MAX_ROWS));
        for (String prefix : List.of("BUY HAND DRILL", "BUY ROCK DRILL")) {
            boolean shown = context.computeOnClient(client -> ClientChecks.buttons(screen).stream()
                    .anyMatch(button -> button.getMessage().getString().startsWith(prefix)));
            if (!shown) {
                throw new AssertionError("the end of the SUPPLIES rows has no row that starts " + prefix);
            }
        }
        hold(context);
        screenshot(context, still);
    }

    /**
     * The drill's spec sheet: over the inventory's catalogue where it draws (425 wide and up), else on the sheet's own
     * screen, as a player of a narrow GUI meets it.
     */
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

    /** The inventory with the cursor on the hand drill in the first hotbar slot. */
    private void tooltip(ClientGameTestContext context, int width, String still) {
        context.setScreen(() -> null);
        CatalogueScene.openInventory(context);
        layOut(context, width);
        InventoryScreen screen = context.computeOnClient(client -> ClientSession.screen(client, InventoryScreen.class));
        CatalogueScene.hover(
                context,
                CatalogueScene.slotCell(
                        context, screen, slot -> slot.getItem().is(RepairRegistry.item(Consumable.HAND_DRILL))));
        hold(context);
        screenshot(context, still);
    }

    private void handbookPage(ClientGameTestContext context, int width, String still) {
        context.setScreen(() -> null);
        Map<Identifier, HandbookChapter> chapters = context.computeOnClient(client -> {
            Map<Identifier, HandbookChapter> shipped = new LinkedHashMap<>();
            HandbookChapters.all(ClientSession.connection(client).registryAccess()).stream()
                    .filter(chapter -> !chapter.key().identifier().getPath().equals("sample"))
                    .forEach(chapter -> shipped.put(chapter.key().identifier(), chapter.value()));
            return shipped;
        });
        // Every step done, and every other thing that binds a text page, so all the pages are in the book.
        Set<Identifier> done = new HashSet<>();
        chapters.values().forEach(chapter -> {
            chapter.directives().forEach(entry -> done.add(entry.id()));
            done.addAll(chapter.pages());
        });
        List<HandbookPage> pages = HandbookPages.of(chapters, done);
        // One page names both drills ("hand and rock drills"), and no other page of the chapter has all their words.
        List<String> words = Stream.of(Consumable.HAND_DRILL, Consumable.ROCK_DRILL)
                .flatMap(drill -> Arrays.stream(new ItemStack(RepairRegistry.item(drill))
                        .getHoverName()
                        .getString()
                        .toLowerCase(Locale.ROOT)
                        .split(" ")))
                .toList();
        int index = context.computeOnClient(client -> IntStream.range(0, pages.size())
                .filter(i -> pages.get(i) instanceof HandbookPage.ChapterText text
                        && text.id().getPath().equals(CHAPTER)
                        && text.parts().stream()
                                .anyMatch(part -> words.stream()
                                        .allMatch(I18n.get(HandbookScreen.textKey(text.id(), part))
                                                .toLowerCase(Locale.ROOT)::contains)))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no text page of " + CHAPTER + " has all of " + words)));
        context.setScreen(() -> new HandbookScreen(pages, id -> true, id -> {}, List.of()));
        ClientWait.screen(context, HandbookScreen.class);
        context.waitTicks(2);
        layOut(context, width);
        HandbookScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HandbookScreen.class));
        int target = index;
        context.runOnClient(client -> HandbookSheets.turnTo(screen, target, words));
        context.waitTicks(HandbookScreenTuning.current().flipTicks());
        hold(context);
        screenshot(context, still);
    }

    /** Frames with the toasts cleared: the set-up's directive toasts would cover the rows and the tooltip. */
    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.runOnClient(client -> client.gui.toastManager().clear());
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }
}
