package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.ClientHandbook;
import io.github.pkeppeler.deepcharter.client.handbook.ClientReadMarks;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookControls;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookKeys;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookMemory;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.handbook.HandbookSyncPayload;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * Evidence scenario "m2-quest-map" for #847: the handbook's quest map, in the real game with the shipped chapters. A
 * player on a charter has done six of chapter 1's steps (the first is founding the charter, #1585), the last of them,
 * the charcoal (#1423), just now (the step popup); the card of the seventh shows the iron it asks for. Then the first
 * two chapters are done, and chapter 3's map, with the chapters after it redacted, is shown whole. Every page carries
 * the tabs: the stills show them on the Founder's letter (the intro), on a chapter text page and on the maps, and a
 * step with a very long line shows its popup grown to fit it (#962). Then the controls pages, and the first of them
 * again with the handbook key rebound (#1260). Last, with chapters 4 and 5 done too, chapter 6's map, which opens on
 * crafting the scanner (#1431), then every page but the map of each chapter that has controls bound into it (#1414),
 * then each sheet of paper of those controls at the smallest GUI, 213 x 120.
 */
public class QuestMapScenario extends EvidenceScenario {
    private static final int HOLD_FRAMES = 4;
    private static final int TOAST_SETTLE_TICKS = 40;
    /** The GUI scale that makes the 854 x 480 window the smallest real GUI, 213 x 120. */
    private static final int SMALL_GUI_SCALE = 4;
    /** Turns allowed through one chapter's controls before the walk gives up. */
    private static final int MAX_TURNS = 40;
    /** The chapters with controls bound into them (#1414), each full once chapters 4 and 5 are done. */
    private static final List<String> CONTROLS_CHAPTERS =
            List.of("meet_the_mole", "fuel_is_life", "every_sale_counts", "seeing_below");

    private static final String LONG_STEP =
            "Carry the whole of a very long instruction through the hatch, past the second sump pump and "
                    + "the old tally board, down three ladders to the Company's first fuel depot, and sign for every barrel.";

    @Override
    protected String name() {
        return "m2-quest-map";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                if (Charters.found(server, player.getUUID(), "Quest Map Charter")
                        .isPresent()) {
                    throw new AssertionError("founding the charter should succeed");
                }
            });

            // the charter and two steps done, the current step is the stone tools: one any-of slot, its icon cycling
            // through the tools
            complete(context, singleplayer, 1, 3);
            open(context, 1);
            context.runOnClient(client -> client.gui.toastManager().clear());
            hold(context);
            screenshot(context, "quest-card-stone-tools");

            // five steps at once are a handover, not news; the sixth alone is the popup
            complete(context, singleplayer, 1, 5);
            complete(context, singleplayer, 1, 6);
            context.waitTicks(TOAST_SETTLE_TICKS);
            frame(context);
            screenshot(context, "step-popup");
            context.runOnClient(client -> client.gui.toastManager().clear());
            context.runOnClient(
                    client -> client.gui.toastManager().addToast(StepToast.of(Component.literal(LONG_STEP))));
            context.waitTicks(TOAST_SETTLE_TICKS);
            frame(context);
            screenshot(context, "step-popup-long");
            context.runOnClient(client -> client.gui.toastManager().clear());

            openAt(context, page -> page instanceof HandbookPage.Letter);
            hold(context);
            screenshot(context, "tabs-intro-page");
            openAt(context, page -> page instanceof HandbookPage.ChapterText text && text.number() == 1);
            hold(context);
            screenshot(context, "tabs-chapter-text-page");

            open(context, 1);
            hold(context);
            screenshot(context, "quest-map-chapter-1");

            // the iron smelted, the current step is the light: a torch or a lantern, two items to click
            complete(context, singleplayer, 1, 7);
            open(context, 1);
            context.runOnClient(client -> client.gui.toastManager().clear());
            hold(context);
            screenshot(context, "quest-card-light");

            complete(context, singleplayer, 1, Integer.MAX_VALUE);
            complete(context, singleplayer, 2, Integer.MAX_VALUE);
            open(context, 3);
            // the two steps finished just above popped up; the stills are of the map
            context.runOnClient(client -> client.gui.toastManager().clear());
            hold(context);
            screenshot(context, "quest-map-chapter-3");
            // chapter 4 has the most steps ahead of it of any current chapter: the tightest fit
            complete(context, singleplayer, 3, Integer.MAX_VALUE);
            open(context, 4);
            context.runOnClient(client -> client.gui.toastManager().clear());
            hold(context);
            screenshot(context, "quest-map-chapter-4");

            // the controls pages name each key as it is bound now: the handbook key is H, then J once rebound (#1260)
            for (int part = 1; part <= HandbookControls.sheets(); part++) {
                int sheet = part;
                openAt(context, page -> page instanceof HandbookPage.Controls controls && controls.part() == sheet);
                hold(context);
                screenshot(context, "controls-" + part);
            }
            context.runOnClient(client -> rebind(HandbookKeys.OPEN, InputConstants.KEY_J));
            try {
                openAt(context, page -> page instanceof HandbookPage.Controls controls && controls.part() == 1);
                hold(context);
                screenshot(context, "controls-1-rebound");
            } finally {
                context.runOnClient(client -> rebind(
                        HandbookKeys.OPEN, HandbookKeys.OPEN.getDefaultKey().getValue()));
            }

            complete(context, singleplayer, 4, Integer.MAX_VALUE);
            complete(context, singleplayer, 5, Integer.MAX_VALUE);
            // chapter 6 opens on crafting the scanner, beside fitting it (#1431)
            open(context, 6);
            context.runOnClient(client -> client.gui.toastManager().clear());
            hold(context);
            screenshot(context, "quest-map-chapter-6");
            context.runOnClient(client -> client.gui.toastManager().clear());
            for (String chapter : CONTROLS_CHAPTERS) {
                List<HandbookPage> pages = context.computeOnClient(client -> pagesBeforeTheMap(client, chapter));
                for (int part = 0; part < pages.size(); part++) {
                    HandbookPage target = pages.get(part);
                    openAt(context, target::equals);
                    hold(context);
                    screenshot(context, chapter + "-" + (part + 1));
                }
            }
            // The smallest GUI, 213 x 120 (854 x 480 at scale 4): every sheet of paper of each chapter's controls,
            // run-on sheets included, turned with the right arrow from the first up to the chapter's map.
            int guiScale = context.computeOnClient(client -> client.getWindow().getGuiScale());
            context.runOnClient(client -> client.getWindow().setGuiScale(SMALL_GUI_SCALE));
            try {
                for (String chapter : CONTROLS_CHAPTERS) {
                    HandbookPage first = context.computeOnClient(client -> pagesBeforeTheMap(client, chapter)).stream()
                            .filter(HandbookPage.ChapterControls.class::isInstance)
                            .findFirst()
                            .orElseThrow(() -> new AssertionError(chapter + " has no controls page"));
                    openAt(context, first::equals);
                    HandbookScreen screen =
                            context.computeOnClient(client -> ClientSession.screen(client, HandbookScreen.class));
                    List<HandbookPage> pages = context.computeOnClient(ShippedHandbook::pages);
                    for (int turn = 1; ; turn++) {
                        if (turn > MAX_TURNS) {
                            throw new AssertionError("the right arrow never reaches " + chapter + "'s map");
                        }
                        if (pages.get(context.computeOnClient(client -> screen.page()))
                                instanceof HandbookPage.Chapter) {
                            break;
                        }
                        hold(context);
                        screenshot(context, chapter + "-controls-small-" + turn);
                        context.runOnClient(client -> screen.keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, 0, 0)));
                        context.waitTicks(HandbookScreenTuning.current().flipTicks() + 2);
                    }
                }
            } finally {
                context.runOnClient(client -> client.getWindow().setGuiScale(guiScale));
            }
            context.setScreen(() -> null);
        }
    }

    /** The pages of the shipped chapter {@code path}, as the synced progress binds them, without its map. */
    private static List<HandbookPage> pagesBeforeTheMap(Minecraft client, String path) {
        List<HandbookPage> pages = ShippedHandbook.pages(client);
        int number = pages.stream()
                .filter(page -> page instanceof HandbookPage.Chapter map
                        && map.id().getPath().equals(path))
                .mapToInt(HandbookPage::chapterNumber)
                .findFirst()
                .orElseThrow(() -> new AssertionError("no chapter " + path + " in the handbook"));
        return pages.stream()
                .filter(page -> HandbookPage.chapterNumber(page) == number && !(page instanceof HandbookPage.Chapter))
                .toList();
    }

    private static void rebind(KeyMapping mapping, int key) {
        mapping.setKey(InputConstants.Type.KEYBOARD.getOrCreate(key));
        KeyMapping.resetMapping();
    }

    /** Completes the first {@code count} directives of chapter {@code chapter} for the player's charter, and waits for the client to know. */
    private void complete(ClientGameTestContext context, TestSingleplayerContext singleplayer, int chapter, int count) {
        List<Identifier> done = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            Charter charter =
                    Charters.readableCharterOf(server, player.getUUID()).orElseThrow();
            Holder.Reference<HandbookChapter> holder = HandbookChapters.all(server).stream()
                    .filter(entry -> entry.value().order() == chapter)
                    .findFirst()
                    .orElseThrow();
            List<Identifier> ids = new ArrayList<>();
            for (HandbookChapter.Entry entry : holder.value()
                    .directives()
                    .subList(0, Math.min(count, holder.value().directives().size()))) {
                HandbookProgressData.get(server).complete(charter.id(), entry.id());
                ids.add(entry.id());
            }
            HandbookSyncPayload.send(server, player);
            return ids;
        });
        ClientWait.until(
                context,
                "the client to know directives " + done,
                client -> ClientHandbook.completed().containsAll(done));
    }

    /** Opens the handbook, as the shipped chapters and the synced progress make it, on the map of {@code chapter}. */
    private void open(ClientGameTestContext context, int chapter) {
        openAt(context, page -> page instanceof HandbookPage.Chapter map && map.number() == chapter);
    }

    /** Opens the handbook, as the shipped chapters and the synced progress make it, on the first page that {@code target} accepts. */
    private void openAt(ClientGameTestContext context, Predicate<HandbookPage> target) {
        context.setScreen(() -> {
            var client = Minecraft.getInstance();
            return new HandbookScreen(
                    ShippedHandbook.pages(client), ClientReadMarks::isRead, id -> {}, List.of(), new HandbookMemory());
        });
        ClientWait.screen(context, HandbookScreen.class);
        HandbookScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HandbookScreen.class));
        context.runOnClient(client -> {
            List<HandbookPage> pages = ShippedHandbook.pages(client);
            for (int index = 0; index < pages.size(); index++) {
                if (target.test(pages.get(index))) {
                    screen.goTo(index);
                    break;
                }
            }
        });
        context.waitTicks(HandbookScreenTuning.current().flipTicks() + 2);
    }

    private void hold(ClientGameTestContext context) {
        for (int frame = 0; frame < HOLD_FRAMES; frame++) {
            frame(context);
        }
    }
}
