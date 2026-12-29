package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.handbook.ClientHandbook;
import io.github.pkeppeler.deepcharter.client.handbook.ClientPencil;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPages;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.PencilPaths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/**
 * The pages {@code HandbookScreen.open} builds, without the test pack's sample chapter (it is never finished, which would classify every real
 * chapter after it): the shipped chapters, the progress the server synced and the pencil paths of the Notes found. Client thread.
 */
public final class ShippedHandbook {
    private ShippedHandbook() {}

    public static List<HandbookPage> pages(Minecraft client) {
        return HandbookPages.withPencil(
                HandbookPages.of(chapters(client), ClientHandbook.completed()), ClientPencil.entries());
    }

    /**
     * The pages with every shipped directive done, so that every chapter is full and binds all of its texts. No
     * pencil sheet is bound: those come from the Notes a charter has found, not from the chapters.
     */
    public static List<HandbookPage> everyChapterFull(Minecraft client) {
        return HandbookPages.of(chapters(client), everything(client));
    }

    /** The book of a player who has just signed on, with nothing else done or met. */
    public static List<HandbookPage> signedOn(Minecraft client) {
        return HandbookPages.of(
                chapters(client),
                Set.of(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook/welcome/join_charter")));
    }

    /** The whole book of a crew that has done, met and found everything: the pencil sheets of every Note too. */
    public static List<HandbookPage> everythingFound(Minecraft client) {
        return HandbookPages.withPencil(
                everyChapterFull(client),
                PencilPaths.ALL.stream()
                        .map(path -> new HandbookPage.PencilEntry(path, true))
                        .toList());
    }

    /** Every shipped step, and everything that can be met that binds a page. */
    public static Set<Identifier> everything(Minecraft client) {
        return chapters(client).values().stream()
                .flatMap(chapter -> Stream.concat(
                        chapter.directives().stream().map(HandbookChapter.Entry::id), chapter.pages().stream()))
                .collect(Collectors.toSet());
    }

    /**
     * The pages at the end of the opening, about 20 minutes in: chapters 1 to 3 are done (a sale, a scanner bought, a
     * full tank), the scanner is fitted and the first hazard has hurt.
     */
    public static List<HandbookPage> afterTheOpening(Minecraft client) {
        Map<Identifier, HandbookChapter> chapters = chapters(client);
        Set<Identifier> done = chapters.values().stream()
                .limit(3)
                .flatMap(chapter -> chapter.directives().stream().map(HandbookChapter.Entry::id))
                .collect(Collectors.toSet());
        done.add(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook/seeing_below/install_scanner"));
        done.add(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook/met/hazard"));
        return HandbookPages.of(chapters, done);
    }

    /** The index in {@code pages} of the first page of {@code kind}. */
    public static int pageOf(List<HandbookPage> pages, Class<? extends HandbookPage> kind) {
        return pages.indexOf(pages.stream().filter(kind::isInstance).findFirst().orElseThrow());
    }

    public static HandbookPage.Chapter chapter(List<HandbookPage> pages, int number) {
        return pages.stream()
                .filter(HandbookPage.Chapter.class::isInstance)
                .map(HandbookPage.Chapter.class::cast)
                .filter(chapter -> chapter.number() == number)
                .findFirst()
                .orElseThrow(() -> new AssertionError("the book has no chapter " + number));
    }

    /** The chapters the game ships, by id, in handbook order, as the client has them synced. */
    public static Map<Identifier, HandbookChapter> chapters(Minecraft client) {
        Map<Identifier, HandbookChapter> shipped = new LinkedHashMap<>();
        HandbookChapters.all(Objects.requireNonNull(client.getConnection(), "the client is not connected")
                        .registryAccess())
                .stream()
                .filter(entry -> !entry.key().identifier().getPath().equals("sample"))
                .forEach(entry -> shipped.put(entry.key().identifier(), entry.value()));
        return shipped;
    }
}
