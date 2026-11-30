package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/**
 * Evidence scenario "handbook-cockpit-sheet" (#1794): the Mole's cockpit sheet, whose legend says which values turn
 * red and why, at the default GUI (427 x 240) and the narrowest a GUI scale gives (320 x 240), where the legend runs
 * on to the next sheet, every chapter in full.
 */
public class HandbookCockpitSheetScenario extends EvidenceScenario {
    private static final int[] WIDTHS = {427, 320};
    private static final int HEIGHT = 240;
    private static final int HOLD_FRAMES = 3;
    /** Where the cursor waits: off the window, so nothing shows a tooltip. */
    private static final double OFF_SCREEN = -10_000;

    @Override
    protected String name() {
        return "handbook-cockpit-sheet";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext _ = context.worldBuilder().create()) {
            ClientWait.until(
                    context,
                    "the player and the synced chapters",
                    client -> client.player != null && client.getConnection() != null);
            String title = context.computeOnClient(
                    client -> Component.translatable("deepcharter.handbook.controls.cockpit.title")
                            .getString());
            for (int width : WIDTHS) {
                context.setScreen(() -> null);
                List<HandbookPage> pages = context.computeOnClient(ShippedHandbook::everyChapterFull);
                context.setScreen(() -> new HandbookScreen(pages, id -> true, id -> {}, List.of()));
                ClientWait.screen(context, HandbookScreen.class);
                context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
                HandbookScreen screen =
                        context.computeOnClient(client -> ClientSession.screen(client, HandbookScreen.class));
                context.runOnClient(client -> {
                    screen.resize(width, HEIGHT);
                    for (int turned = 0; turned <= pages.size(); turned++) {
                        for (int tick = 0; tick < HandbookScreenTuning.current().flipTicks(); tick++) {
                            screen.tick();
                        }
                        if (DrawnText.of(screen).stream()
                                .anyMatch(drawn -> drawn.text().equals(title))) {
                            return;
                        }
                        screen.keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, 0, 0));
                    }
                    throw new AssertionError("the book at " + width + " wide has no sheet titled '" + title + "'");
                });
                for (int frame = 0; frame < HOLD_FRAMES; frame++) {
                    context.waitTicks(1);
                    frame(context);
                }
                screenshot(context, "handbook-cockpit-sheet-" + width);
                if (width < WIDTHS[0]) {
                    // The narrow sheet holds fewer lines, so the legend runs on to the next one: show where it ends.
                    context.runOnClient(client -> {
                        screen.keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, 0, 0));
                        for (int tick = 0; tick < HandbookScreenTuning.current().flipTicks(); tick++) {
                            screen.tick();
                        }
                    });
                    for (int frame = 0; frame < HOLD_FRAMES; frame++) {
                        context.waitTicks(1);
                        frame(context);
                    }
                    screenshot(context, "handbook-cockpit-sheet-" + width + "-next");
                }
            }
            context.setScreen(() -> null);
        }
    }
}
