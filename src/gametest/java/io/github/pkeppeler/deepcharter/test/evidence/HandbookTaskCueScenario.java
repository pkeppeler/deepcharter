package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.Window;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookMemory;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPages;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.client.handbook.QuestMapTuning;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueLayout.Rect;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks.Box;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Evidence scenario "handbook-task-cue" for #1413: a new player's handbook, open on chapter 1's map in the default
 * window, with the mouse away and then on the second step. The steps a click opens carry a chevron and light under
 * the mouse; chapter 2's map, only previewed, carries neither. Then, for #1425, the index card of a made-up step at
 * rest and with the mouse on its first item's icon: the item carries the same chevron and lights the same way. The
 * step asks for three items with long counts, one an any-of slot, so the items wrap and every chevron stays on the
 * card. Last, at GUI scale 4, where the window has no room for the catalogue, the chevron is in disabled ink, and the
 * mouse on the item shows why instead of lighting it. The screenshot does not show the system cursor, so the pointing
 * hand is not in the stills.
 */
public class HandbookTaskCueScenario extends EvidenceScenario {
    private static final int GUI_SCALE = 2;
    private static final int HOLD_FRAMES = 3;
    /** Where the mouse rests, in GUI pixels, when it is off the steps: the screen's top left corner. */
    private static final int AWAY = 0;
    /** The close-up of the hovered step: a cut this wide and tall, in GUI pixels, with the step a quarter in. */
    private static final int ZOOM_WIDTH = 220;

    private static final int ZOOM_HEIGHT = 60;
    /** The close-up of the card's item: a cut this wide and tall, in GUI pixels, centred on the item's count. */
    private static final int CARD_ZOOM_WIDTH = 100;

    private static final int CARD_ZOOM_HEIGHT = 40;
    /** A GUI scale whose window has no room for the catalogue, as the client test's small window. */
    private static final int SMALL_GUI_SCALE = 4;
    /** The close-up of a whole card: this much paper kept round it, in GUI pixels. */
    private static final int CARD_MARGIN = 6;

    @Override
    protected String name() {
        return "handbook-task-cue";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext _ = context.worldBuilder().create()) {
            ClientWait.until(context, "the player", client -> client.player != null && client.getConnection() != null);
            context.runOnClient(client -> client.options.guiScale().set(GUI_SCALE));
            HandbookScreen screen = open(context, 1);
            ClientCursor.moveTo(context, AWAY, AWAY);
            hold(context);
            screenshot(context, "chapter-1-map");

            String open = Component.translatable("deepcharter.handbook.chapter.directive.open", "")
                    .getString();
            Box step = context.computeOnClient(client -> DrawnText.of(screen).stream()
                    .filter(drawn -> drawn.text().startsWith(open))
                    .map(DrawnText.Drawn::box)
                    .sorted(Comparator.comparingInt(Box::y).thenComparingInt(Box::x))
                    .skip(1)
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("chapter 1's map draws fewer than two open steps")));
            ClientCursor.moveTo(context, step.x() + step.width() / 2.0, step.y() + step.height() / 2.0);
            hold(context);
            screenshot(context, "chapter-1-map-hover");
            zoomStill(
                    context,
                    "chapter-1-map-hover",
                    "chapter-1-map-hover-zoom",
                    Math.max(0, step.x() - ZOOM_WIDTH / 4),
                    Math.max(0, step.y() - ZOOM_HEIGHT / 4),
                    ZOOM_WIDTH,
                    ZOOM_HEIGHT);

            // No step of chapter 1 asks for a counted item since #2218, so the card is read off the made-up chapter
            // below.
            HandbookScreen wrap = show(context, wrappingPages(), 1);
            Box count = context.computeOnClient(client -> DrawnText.of(wrap).stream()
                    .filter(drawn -> drawn.text().matches("\\d+/\\d+"))
                    .map(DrawnText.Drawn::box)
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("the index card draws no counted item")));
            ClientCursor.moveTo(context, AWAY, AWAY);
            hold(context);
            screenshot(context, "card-item");
            zoomCard(context, "card-item", count);
            QuestMapTuning q = QuestMapTuning.current();
            ClientCursor.moveTo(
                    context,
                    count.x() - q.itemCountGap() - q.itemIconSize() / 2.0,
                    count.y() - q.itemCountTop() + q.itemIconSize() / 2.0);
            hold(context);
            screenshot(context, "card-item-hover");
            zoomCard(context, "card-item-hover", count);

            ClientCursor.moveTo(context, AWAY, AWAY);
            hold(context);
            screenshot(context, "card-items-wrap");
            Rect card = context.computeOnClient(client -> wrap.indexCardBox(1));
            zoomStill(
                    context,
                    "card-items-wrap",
                    "card-items-wrap-zoom",
                    Math.max(0, card.x() - CARD_MARGIN),
                    Math.max(0, card.y() - CARD_MARGIN),
                    card.width() + 2 * CARD_MARGIN,
                    card.height() + 2 * CARD_MARGIN);

            HandbookScreen small = show(context, wrappingPages(), 1);
            context.runOnClient(client -> {
                Window window = client.getWindow();
                window.setGuiScale(SMALL_GUI_SCALE);
                small.init(window.getGuiScaledWidth(), window.getGuiScaledHeight());
            });
            try {
                Box smallCount = context.computeOnClient(client -> DrawnText.of(small).stream()
                        .filter(drawn -> drawn.text().matches("\\d+/\\d+"))
                        .map(DrawnText.Drawn::box)
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("the index card draws no counted item")));
                ClientCursor.moveTo(context, AWAY, AWAY);
                hold(context);
                screenshot(context, "card-item-disabled");
                ClientCursor.moveTo(
                        context,
                        smallCount.x() - q.itemCountGap() - q.itemIconSize() / 2.0,
                        smallCount.y() - q.itemCountTop() + q.itemIconSize() / 2.0);
                hold(context);
                screenshot(context, "card-item-disabled-hover");
            } finally {
                context.runOnClient(client -> {
                    Window window = client.getWindow();
                    window.setGuiScale(window.calculateScale(GUI_SCALE, false));
                    small.init(window.getGuiScaledWidth(), window.getGuiScaledHeight());
                });
            }

            open(context, 2);
            ClientCursor.moveTo(context, AWAY, AWAY);
            hold(context);
            screenshot(context, "chapter-2-preview");
            context.setScreen(() -> null);
        }
    }

    /** Opens the handbook, as the shipped chapters and the synced progress make it, on the map of {@code chapter}. */
    private static HandbookScreen open(ClientGameTestContext context, int chapter) {
        return show(context, context.computeOnClient(ShippedHandbook::pages), chapter);
    }

    /**
     * A handbook of one chapter whose one step, done, asks for 128 iron, 64 copper and 64 torches or lanterns: counts
     * long enough that the three items take two rows.
     */
    private static List<HandbookPage> wrappingPages() {
        Identifier step = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook/evidence/stock_up");
        HandbookChapter chapter = new HandbookChapter(
                1,
                Component.literal("Stocking up"),
                List.of(new HandbookChapter.Entry(
                        step,
                        Component.literal("Stock the pod for a long dig"),
                        List.of(
                                new HandbookChapter.Target(Identifier.parse("minecraft:iron_ingot"), 128),
                                new HandbookChapter.Target(Identifier.parse("minecraft:copper_ingot"), 64),
                                new HandbookChapter.AnyOf(
                                        List.of(
                                                new HandbookChapter.Choice(Identifier.parse("minecraft:torch"), false),
                                                new HandbookChapter.Choice(
                                                        Identifier.parse("minecraft:lantern"), false)),
                                        64)))));
        return HandbookPages.of(
                Map.of(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "welcome"), chapter), Set.of(step));
    }

    /** Opens a handbook of {@code pages} on the map of {@code chapter}. */
    private static HandbookScreen show(ClientGameTestContext context, List<HandbookPage> pages, int chapter) {
        context.setScreen(() -> new HandbookScreen(pages, id -> true, id -> {}, List.of(), new HandbookMemory()));
        ClientWait.screen(context, HandbookScreen.class);
        HandbookScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HandbookScreen.class));
        context.runOnClient(client -> {
            for (int index = 0; index < pages.size(); index++) {
                if (pages.get(index) instanceof HandbookPage.Chapter map && map.number() == chapter) {
                    screen.goTo(index);
                    return;
                }
            }
            throw new AssertionError("the handbook has no map of chapter " + chapter);
        });
        context.waitTicks(HandbookScreenTuning.current().flipTicks() + 2);
        return screen;
    }

    /**
     * The close-up of an index card item whose count is drawn at {@code count}: a cut centred on the count, kept inside
     * the GUI.
     */
    private void zoomCard(ClientGameTestContext context, String still, Box count) {
        int guiWidth = context.computeOnClient(client -> client.getWindow().getGuiScaledWidth());
        zoomStill(
                context,
                still,
                still + "-zoom",
                Math.clamp(count.x() - CARD_ZOOM_WIDTH / 2, 0, guiWidth - CARD_ZOOM_WIDTH),
                Math.max(0, count.y() - CARD_ZOOM_HEIGHT / 2),
                CARD_ZOOM_WIDTH,
                CARD_ZOOM_HEIGHT);
    }

    private void hold(ClientGameTestContext context) {
        for (int frame = 0; frame < HOLD_FRAMES; frame++) {
            frame(context);
        }
    }
}
