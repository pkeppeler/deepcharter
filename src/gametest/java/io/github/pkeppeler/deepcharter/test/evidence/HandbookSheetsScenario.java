package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookMemory;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HandbookSheets;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import java.util.List;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Every sheet Next turns to from the cover (#2767, #2788), at both sizes, of three books: of a player who has just
 * signed on, nothing read, at the end of the opening, and with everything found, chapter 5's last text unread. It names
 * no page by its number, so it also runs on a tree from before the parts ran on, for the pictures of how it was.
 */
public class HandbookSheetsScenario extends EvidenceScenario {
    private static final int HOLD_FRAMES = 3;
    private static final int MAX_SHEETS = 100;

    /** A window, by the size of its GUI at scale 2. */
    private record Size(String name, int width, int height) {}

    private static final List<Size> SIZES = List.of(new Size("427x240", 854, 480), new Size("320x240", 640, 480));

    @Override
    protected String name() {
        return "handbook-sheets";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext _ = context.worldBuilder().create()) {
            ClientWait.until(context, "the player", client -> client.player != null && client.getConnection() != null);
            for (Size size : SIZES) {
                context.getInput().resizeWindow(size.width(), size.height());
                context.runOnClient(client -> client.options.guiScale().set(2));
                context.waitTicks(5); // tick-wait: the resize reaches the GUI
                walk(context, size, "signed-on", context.computeOnClient(ShippedHandbook::signedOn), id -> false);
                walk(context, size, "opening", context.computeOnClient(ShippedHandbook::afterTheOpening), id -> true);
                walk(
                        context,
                        size,
                        "full",
                        context.computeOnClient(ShippedHandbook::everyChapterFull),
                        id -> !id.getPath().endsWith("staying_safe.text.10"));
            }
            context.getInput()
                    .resizeWindow(SIZES.getFirst().width(), SIZES.getFirst().height());
        }
    }

    /**
     * From the cover, presses Next to the end of the book. A still is named by the number the sheet's counter shows.
     */
    private void walk(
            ClientGameTestContext context,
            Size size,
            String book,
            List<HandbookPage> pages,
            Predicate<Identifier> isRead) {
        context.setScreen(() -> new HandbookScreen(pages, isRead, id -> {}, List.of(), new HandbookMemory()));
        ClientWait.screen(context, HandbookScreen.class);
        HandbookScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HandbookScreen.class));
        for (int turn = 0; turn < MAX_SHEETS; turn++) {
            context.waitTicks(HandbookScreenTuning.current().flipTicks() + 1); // tick-wait: the page flip
            int number = context.computeOnClient(client -> HandbookSheets.number(screen));
            shoot(context, size, String.format("%s-%s-%02d", size.name(), book, number));
            if (!context.computeOnClient(client -> nextIsActive(screen))) {
                break;
            }
            context.runOnClient(client -> screen.keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, 0, 0)));
        }
        context.setScreen(() -> null);
    }

    /** Frames are recorded in the default window only. */
    private void shoot(ClientGameTestContext context, Size size, String shot) {
        if (!size.equals(SIZES.getFirst())) {
            resizedStill(context, shot);
            return;
        }
        for (int i = 0; i < HOLD_FRAMES; i++) {
            frame(context);
        }
        screenshot(context, shot);
    }

    private static boolean nextIsActive(HandbookScreen screen) {
        String next = Component.translatable("deepcharter.handbook.screen.next").getString();
        return screen.children().stream()
                .anyMatch(child -> child instanceof AbstractWidget button
                        && button.active
                        && button.getMessage().getString().equals(next));
    }
}
