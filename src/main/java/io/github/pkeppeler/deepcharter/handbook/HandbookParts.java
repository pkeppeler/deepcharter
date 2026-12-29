package io.github.pkeppeler.deepcharter.handbook;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * The parts of a player's handbook that have a read mark of their own (#2767): each text of a chapter, each topic of
 * the controls and each page of Appendix A, once it is bound. A part's mark is the passage of its lang key ({@link
 * Revisions#passage}); a text that a revision has changed has the mark of the revised key instead.
 */
public final class HandbookParts {
    /** Set once a player's marks are by part. Before #2767 a chapter had one mark, and the rest had none. */
    static final Identifier BY_PART = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/read_by_part");

    private HandbookParts() {}

    static void register() {
        ServerPlayerEvents.JOIN.register(player -> settle(player.level().getServer(), player));
    }

    /** The lang key of text {@code part} (from 1) of {@code chapter}. */
    public static String textKey(Identifier chapter, int part) {
        return chapterKey(chapter) + ".text." + part;
    }

    /** The stem of the lang keys of {@code chapter}: each {@code /} of its path turned into a dot. */
    public static String chapterKey(Identifier chapter) {
        return "deepcharter.handbook.chapter." + chapter.getNamespace() + "."
                + chapter.getPath().replace('/', '.');
    }

    /** The lang key of page {@code part} (from 1) of Appendix A. Its clauses are separated by a newline. */
    public static String contractKey(int part) {
        return "deepcharter.handbook.appendix.page." + part;
    }

    /** Whether Appendix A is in a book with {@code completed}: from the first sale on. */
    public static boolean bindsContract(Set<Identifier> completed) {
        return completed.contains(HandbookTriggers.SELL_ORE);
    }

    /**
     * The texts of {@code chapter}, from 1, that a book with {@code completed} holds because their step is done or
     * their thing met (ADR 0208). None for a chapter that names no steps.
     */
    public static List<Integer> boundTexts(HandbookChapter chapter, Set<Identifier> completed) {
        return IntStream.rangeClosed(1, chapter.pages().size())
                .filter(part -> completed.contains(chapter.pages().get(part - 1)))
                .boxed()
                .toList();
    }

    /** Whether {@code entry} is the mark of a part, as first printed, that the book of {@code player} holds. */
    static boolean isBound(MinecraftServer server, ServerPlayer player, Identifier entry) {
        Set<Identifier> completed = HandbookProgress.completedFor(server, player.getUUID());
        return Stream.concat(
                        HandbookChapters.all(server.registryAccess()).stream()
                                .flatMap(chapter -> textMarks(chapter, completed)),
                        otherMarks(completed))
                .anyMatch(entry::equals);
    }

    private static Stream<Identifier> textMarks(Holder.Reference<HandbookChapter> chapter, Set<Identifier> completed) {
        return boundTexts(chapter.value(), completed).stream()
                .map(part -> Revisions.passage(textKey(chapter.key().identifier(), part)));
    }

    private static Stream<Identifier> otherMarks(Set<Identifier> completed) {
        Stream<String> controls = Stream.of(ControlSheet.values())
                .filter(sheet -> sheet.isBound(completed))
                .map(ControlSheet::titleKey);
        Stream<String> contract = bindsContract(completed)
                ? Stream.iterate(1, part -> Revisions.isPrinted(contractKey(part)), part -> part + 1)
                        .map(HandbookParts::contractKey)
                : Stream.of();
        return Stream.concat(controls, contract).map(Revisions::passage);
    }

    /**
     * Brings the marks of {@code player} from one a chapter to one a part, once: what their book already holds and did
     * not call NEW stays read. That is the texts of a chapter they have read or finished, the controls and Appendix A.
     * A revised text keeps the mark it has. Does nothing while anything it reads is unreadable; the next join tries
     * again.
     */
    public static void settle(MinecraftServer server, ServerPlayer player) {
        if (!ReadMarks.isReadable(player)
                || ReadMarks.isRead(player, BY_PART)
                || HandbookProgress.readableData(server).isEmpty()) {
            return;
        }
        Set<Identifier> completed = HandbookProgress.completedFor(server, player.getUUID());
        List<Identifier> read = new ArrayList<>(List.of(BY_PART));
        for (Holder.Reference<HandbookChapter> chapter : HandbookChapters.all(server.registryAccess())) {
            boolean finished = chapter.value().directives().stream()
                    .map(HandbookChapter.Entry::id)
                    .allMatch(completed::contains);
            if (finished || ReadMarks.isRead(player, chapter.key().identifier())) {
                textMarks(chapter, completed).forEach(read::add);
            }
        }
        if (!completed.isEmpty()) {
            otherMarks(completed).forEach(read::add);
        }
        ReadMarks.markAll(player, read);
    }
}
