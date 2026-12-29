package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPages;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HandbookSheets;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.resources.Identifier;

/**
 * Evidence scenario "m2-handbook-content" for #81: the handbook is paged from the cover to Appendix A, built from the chapters the
 * server syncs. Chapters 1 to 4 are shown done and chapter 5 as the current one, so every page of the five chapters is in full.
 */
public class HandbookContentScenario extends EvidenceScenario {
    private static final int GUI_SCALE = 2;
    private static final int HOLD_FRAMES = 3;
    private static final int CHAPTERS_DONE = 4;

    @Override
    protected String name() {
        return "m2-handbook-content";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext _ = context.worldBuilder().create()) {
            context.runOnClient(client -> client.options.guiScale().set(GUI_SCALE));
            Map<Identifier, HandbookChapter> chapters = context.computeOnClient(client -> {
                Map<Identifier, HandbookChapter> shipped = new LinkedHashMap<>();
                HandbookChapters.all(ClientSession.connection(client).registryAccess()).stream()
                        .filter(chapter -> !chapter.key().identifier().getPath().equals("sample"))
                        .forEach(chapter -> shipped.put(chapter.key().identifier(), chapter.value()));
                return shipped;
            });
            Set<Identifier> done = new HashSet<>();
            chapters.values().stream()
                    .limit(CHAPTERS_DONE)
                    .forEach(chapter -> chapter.directives().forEach(entry -> done.add(entry.id())));

            List<HandbookPage> pages = HandbookPages.of(chapters, done);
            context.setScreen(() -> new HandbookScreen(pages, id -> true, id -> {}, List.of()));
            ClientWait.screen(context, HandbookScreen.class);
            context.waitTicks(2);
            HandbookScreen screen =
                    context.computeOnClient(client -> ClientSession.screen(client, HandbookScreen.class));
            int sheet = 1;
            do {
                context.waitTicks(HandbookScreenTuning.current().flipTicks());
                for (int frame = 0; frame < HOLD_FRAMES; frame++) {
                    frame(context);
                }
                int page = context.computeOnClient(client -> screen.page());
                screenshot(context, String.format("sheet-%02d-%s", sheet++, label(pages.get(page))));
            } while (context.computeOnClient(client -> {
                if (screen.page() > 0) {
                    return HandbookSheets.next(screen);
                }
                // Next on the cover opens the chapter the player is on: the slip and the rest are turned to by hand.
                HandbookSheets.open(screen, 1);
                return true;
            }));
            context.setScreen(() -> null);
        }
    }

    private static String label(HandbookPage page) {
        return switch (page) {
            case HandbookPage.Cover cover -> "cover";
            case HandbookPage.Slip slip -> "issue-slip";
            case HandbookPage.Letter letter -> "founders-letter";
            case HandbookPage.Contents contents -> "contents";
            case HandbookPage.Controls controls -> "controls";
            case HandbookPage.Chapter chapter -> "chapter-" + chapter.number();
            case HandbookPage.Pencil pencil -> "pencil-" + pencil.part();
            case HandbookPage.Appendix appendix -> "end-of-chapters";
            case HandbookPage.Contract contract -> "appendix-a";
        };
    }
}
