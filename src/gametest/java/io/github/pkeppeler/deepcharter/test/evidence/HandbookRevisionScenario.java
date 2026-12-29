package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.ClientHandbook;
import io.github.pkeppeler.deepcharter.client.handbook.ClientReadMarks;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookMemory;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.handbook.HandbookReadPayload;
import io.github.pkeppeler.deepcharter.handbook.Revisions;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import io.github.pkeppeler.deepcharter.transmission.Transmissions;
import java.util.List;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Evidence scenario "handbook-rev-2" for #2753: the cover, the contents, chapter 1's first page, the page before
 * Appendix A and its contract pages, before and after T18 fires, at the 427 x 240 and 320 x 240 GUIs.
 */
public class HandbookRevisionScenario extends EvidenceScenario {
    private static final int HOLD_FRAMES = 3;

    /** A window and GUI scale, named by the GUI size they give. */
    private record Size(String name, int width, int height, int scale) {}

    private static final List<Size> SIZES = List.of(new Size("427x240", 854, 480, 2), new Size("320x240", 640, 480, 2));

    @Override
    protected String name() {
        return "handbook-rev-2";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            CharterId charter = singleplayer.getServer().computeOnServer(server -> {
                Charters.found(
                                server,
                                server.getPlayerList().getPlayers().getFirst().getUUID(),
                                "Deep Seven")
                        .ifPresent(refusal -> {
                            throw new IllegalStateException("founding was refused: " + refusal);
                        });
                return Charters.findByName(server, "Deep Seven").orElseThrow().id();
            });
            context.waitTicks(100);
            book(context, "before");
            singleplayer
                    .getServer()
                    .runOnServer(server -> Transmissions.fire(
                            server, charter, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t18")));
            ClientWait.until(context, "the client hears of Rev. 2", client -> ClientHandbook.revision() == 2);
            context.waitTicks(20);
            screenshot(context, "world-when-the-revision-arrives");
            book(context, "after");
            contentsOnceChapterOneIsOpened(context);
        }
    }

    /** Opens chapter 1's changed page as a player does, then takes the contents at each size: its NEW is gone. */
    private void contentsOnceChapterOneIsOpened(ClientGameTestContext context) {
        List<HandbookPage> pages = context.computeOnClient(ShippedHandbook::everyChapterFull);
        context.setScreen(() -> new HandbookScreen(
                pages,
                ClientReadMarks::isRead,
                entry -> ClientPlayNetworking.send(new HandbookReadPayload(entry)),
                List.of(),
                new HandbookMemory()));
        ClientWait.screen(context, HandbookScreen.class);
        context.runOnClient(client -> ClientSession.screen(client, HandbookScreen.class)
                .goTo(index(pages, HandbookPage.ChapterText.class::isInstance)));
        ClientWait.until(
                context,
                "the server marks chapter 1's changed page read",
                client -> ClientReadMarks.isRead(
                        Revisions.passage("deepcharter.handbook.chapter.deepcharter.welcome.text.1.rev2")));
        context.setScreen(() -> null);
        for (Size size : SIZES) {
            HandbookScreen screen = open(context, size, pages);
            shoot(
                    context,
                    screen,
                    index(pages, HandbookPage.Contents.class::isInstance),
                    "after-" + size.name() + "-6-contents-chapter-1-opened");
            context.setScreen(() -> null);
        }
        context.getInput()
                .resizeWindow(SIZES.getFirst().width(), SIZES.getFirst().height());
        context.waitTicks(5);
    }

    /** A book at {@code size} that reports nothing, so a shot leaves what is unread unread. */
    private HandbookScreen open(ClientGameTestContext context, Size size, List<HandbookPage> pages) {
        context.getInput().resizeWindow(size.width(), size.height());
        context.runOnClient(client -> client.options.guiScale().set(size.scale()));
        context.waitTicks(5);
        context.setScreen(
                () -> new HandbookScreen(pages, ClientReadMarks::isRead, id -> {}, List.of(), new HandbookMemory()));
        ClientWait.screen(context, HandbookScreen.class);
        return context.computeOnClient(client -> ClientSession.screen(client, HandbookScreen.class));
    }

    private void book(ClientGameTestContext context, String when) {
        for (Size size : SIZES) {
            List<HandbookPage> pages = context.computeOnClient(ShippedHandbook::everyChapterFull);
            HandbookScreen screen = open(context, size, pages);
            String shot = when + "-" + size.name() + "-";
            shoot(context, screen, 0, shot + "1-cover");
            shoot(context, screen, index(pages, HandbookPage.Contents.class::isInstance), shot + "2-contents");
            shoot(context, screen, index(pages, HandbookPage.ChapterText.class::isInstance), shot + "3-chapter-1");
            shoot(context, screen, index(pages, HandbookPage.Appendix.class::isInstance), shot + "4-end-of-chapters");
            int contract = index(pages, HandbookPage.Contract.class::isInstance);
            shoot(context, screen, contract, shot + "5-contract-sheet-1");
            // Appendix A ends the book, so Next is inactive on its last sheet.
            for (int sheet = 2; context.computeOnClient(client -> nextIsActive(screen)); sheet++) {
                context.runOnClient(client -> screen.keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, 0, 0)));
                snap(context, shot + "5-contract-sheet-" + sheet);
            }
            context.setScreen(() -> null);
        }
        // Frames are taken at the default window only.
        context.getInput()
                .resizeWindow(SIZES.getFirst().width(), SIZES.getFirst().height());
        context.waitTicks(5);
    }

    private static boolean nextIsActive(HandbookScreen screen) {
        String next = Component.translatable("deepcharter.handbook.screen.next").getString();
        return screen.children().stream()
                .anyMatch(child -> child instanceof AbstractWidget button
                        && button.active
                        && button.getMessage().getString().equals(next));
    }

    private static int index(List<HandbookPage> pages, Predicate<HandbookPage> wanted) {
        return pages.indexOf(pages.stream().filter(wanted).findFirst().orElseThrow());
    }

    private void shoot(ClientGameTestContext context, HandbookScreen screen, int page, String shot) {
        context.runOnClient(client -> screen.goTo(page));
        snap(context, shot);
    }

    /** Lets the flip finish and takes a still; in the default window it is recorded too. */
    private void snap(ClientGameTestContext context, String shot) {
        context.waitTicks(HandbookScreenTuning.current().flipTicks() + 1);
        boolean recorded = context.computeOnClient(
                client -> client.getWindow().getWidth() == SIZES.getFirst().width());
        if (!recorded) {
            resizedStill(context, shot);
            return;
        }
        for (int i = 0; i < HOLD_FRAMES; i++) {
            frame(context);
        }
        screenshot(context, shot);
    }
}
