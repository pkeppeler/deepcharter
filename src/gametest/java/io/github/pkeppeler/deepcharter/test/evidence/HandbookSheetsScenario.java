package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookMemory;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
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
 * Every sheet of the whole handbook (#2767), everything found, at both sizes: the contents, the chapters' texts running
 * on, the controls and the end of the book. Chapter 5's last text is unread. It names no page by its number, so it also
 * runs on a tree from before the parts ran on, for the pictures of how it was.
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
            List<HandbookPage> pages = context.computeOnClient(ShippedHandbook::everyChapterFull);
            Predicate<Identifier> isRead = id -> !id.getPath().endsWith("staying_safe.text.10");
            for (Size size : SIZES) {
                context.getInput().resizeWindow(size.width(), size.height());
                context.runOnClient(client -> client.options.guiScale().set(2));
                context.waitTicks(5); // tick-wait: the resize reaches the GUI
                context.setScreen(() -> new HandbookScreen(pages, isRead, id -> {}, List.of(), new HandbookMemory()));
                ClientWait.screen(context, HandbookScreen.class);
                HandbookScreen screen =
                        context.computeOnClient(client -> ClientSession.screen(client, HandbookScreen.class));
                for (int sheet = 1; sheet <= MAX_SHEETS; sheet++) {
                    shoot(context, size, String.format("%s-sheet-%02d", size.name(), sheet));
                    if (!context.computeOnClient(client -> nextIsActive(screen))) {
                        break;
                    }
                    context.runOnClient(client -> screen.keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, 0, 0)));
                }
                context.setScreen(() -> null);
            }
            context.getInput()
                    .resizeWindow(SIZES.getFirst().width(), SIZES.getFirst().height());
        }
    }

    /** Frames are recorded in the default window only. */
    private void shoot(ClientGameTestContext context, Size size, String shot) {
        context.waitTicks(HandbookScreenTuning.current().flipTicks() + 1); // tick-wait: the page flip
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
