package io.github.pkeppeler.deepcharter.client.handbook;

import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueLayout.Rect;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueScreens;
import io.github.pkeppeler.deepcharter.client.theme.Colors;
import io.github.pkeppeler.deepcharter.client.ui.ScrollList;
import io.github.pkeppeler.deepcharter.client.ui.TextFit;
import io.github.pkeppeler.deepcharter.fuel.ClimbHomeHint;
import io.github.pkeppeler.deepcharter.fuel.ReturnGauge;
import io.github.pkeppeler.deepcharter.handbook.ControlSheet;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookParts;
import io.github.pkeppeler.deepcharter.handbook.HandbookReadPayload;
import io.github.pkeppeler.deepcharter.handbook.HandbookVisibility;
import io.github.pkeppeler.deepcharter.handbook.Notes;
import io.github.pkeppeler.deepcharter.handbook.Revisions;
import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.outpost.tower.LightTowerTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodCoolantTuning;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import org.jspecify.annotations.Nullable;

/**
 * The Employee Handbook: a paper booklet, with a Handbook tab (cover, issue slip, Founder's letter, contents, the chapters and the
 * end page) and a Notes tab. All text is the vanilla italic font in coloured ink.
 *
 * <p>What each chapter shows is decided by {@link HandbookVisibility}, before the screen is made: this class only draws the pages
 * it is given. It reports a chapter the first time the player flips to it, if the chapter is fully visible and not yet read, and
 * the owner of the screen sends that to the server ({@link #open}). The Notes tab lists the Notes the charter has found, unread ones
 * marked; opening a Note shows its text and reports it the same way, once, if it is not read yet.
 */
public final class HandbookScreen extends Screen {
    /** The Fuel Is Life page on the rescue tug, which quotes its price. */
    private static final String TUG_PAGE = "deepcharter.handbook.chapter.deepcharter.fuel_is_life.text.5";
    /** The Welcome page on a player's Mole, which quotes what restoring one costs. */
    private static final String MOLE_PAGE = "deepcharter.handbook.chapter.deepcharter.welcome.text.3";
    /** The Fuel Is Life page on giving a wreck up, which quotes the debt. */
    private static final String WRITE_OFF_PAGE = "deepcharter.handbook.chapter.deepcharter.fuel_is_life.text.4";
    /** The page on the Prospector, which quotes what restoring one costs. */
    private static final String PROSPECTOR_PAGE = "deepcharter.handbook.chapter.deepcharter.company_property.text.1";
    /** The Fuel Is Life page on the low-fuel tone, which names the key that opens the fuel slot (#2254). */
    private static final String FUEL_PAGE = "deepcharter.handbook.chapter.deepcharter.fuel_is_life.text.1";
    /** The Fuel Is Life page on the climb home (#1275), which quotes what a climb of 100 m burns. */
    private static final String CLIMB_PAGE = "deepcharter.handbook.chapter.deepcharter.fuel_is_life.text.3";
    /** The lava loop's page (#1667), which names the lining key as the player has it bound. */
    private static final String LAVA_PAGE = "deepcharter.handbook.chapter.deepcharter.staying_safe.text.3";
    /** The page on the hull's defences, which quotes the cells a coolant canister quenches. */
    private static final String COOLANT_PAGE = "deepcharter.handbook.chapter.deepcharter.staying_safe.text.4";
    /** The light tower's page (#1614), which quotes its radius and how long a full tank burns. */
    private static final String TOWER_PAGE = "deepcharter.handbook.chapter.deepcharter.staying_safe.text.9";

    /** The page on limpets (#921), which names the keys that get one off. */
    private static final String LIMPET_PAGE = "deepcharter.handbook.chapter.deepcharter.staying_safe.text.10";

    /** The sheet is wide enough for a margin column from this width on. */
    private static final int MARGIN_MIN_PAPER_WIDTH = 220;
    /** The gap before a row's stamp (DONE, NEW). */
    private static final int STAMP_GAP = 4;
    /** The label of the intro's tab: the chapters' tabs carry their numbers. */
    private static final String INTRO_TAB = "i";

    /** The look in force: read at each use, never kept, so a resource reload restyles an open screen. */
    private static HandbookScreenTuning tuning() {
        return HandbookScreenTuning.current();
    }

    /** One line of the Notes list: the box it fills, and the Note a click on it opens. */
    public record NoteRow(Identifier note, int left, int top, int right, int bottom) {
        boolean contains(double x, double y) {
            return x >= left && x < right && y >= top && y < bottom;
        }
    }

    /** A one-line row of the sheet: the line drawn, and how many pixels its uncut form runs past the row. */
    private record Row(String line, int over) {}

    /** One row of the contents: the box it fills, and the page a click on it goes to. */
    public record ContentsEntry(int page, int left, int top, int right, int bottom) {
        boolean contains(double x, double y) {
            return x >= left && x < right && y >= top && y < bottom;
        }
    }

    private final List<HandbookPage> pages;
    /** The index in {@link #pages} of each chapter, by chapter number. */
    private final Map<Integer, Integer> chapterPages;
    /** Each chapter, by chapter number. */
    private final Map<Integer, HandbookPage.Chapter> chapters;

    private final Predicate<Identifier> isRead;
    private final Consumer<Identifier> onViewed;
    private final List<HandbookNote> notes;
    private final Set<Identifier> reported = new HashSet<>();
    private final PartMarks marks;
    private final HandbookMemory memory;
    /**
     * How many chapters, from the first, have a tab and a row in the contents: one further on may have a text already.
     */
    private final int listed;
    /** The index of the first page of any chapter: the pages before it are the intro. */
    private final int firstChapterPage;
    /** The index of the contents, which the intro's tab opens; the cover's in a book without them. */
    private final int contentsPage;
    /** The index of the first pencil sheet, or -1 when no Note has drawn a path. */
    private final int pencilPage;

    private int page;
    private int previousPage;
    /**
     * The sheet of the page in view, from 0: a page whose text does not fit one sheet runs on to the next ({@link
     * RunOn}).
     */
    private int sheet;

    private int previousSheet;
    /**
     * A page that runs on, as this window lays it out: the heading every sheet repeats, and its sheets. A chapter's
     * first sheet has its {@code steps} in place of that heading, and its last the {@code closing} note.
     */
    private record Laid(
            List<SheetFlow.Line> heading,
            List<RunOn.Sheet> sheets,
            @Nullable Steps steps,
            @Nullable Closing closing) {
        private static final Laid NONE = new Laid(List.of(), List.of(), null, null);
    }

    /**
     * A chapter's own note: its lines on the last sheet, the first at {@code y}, in the margin, or
     * under the texts, where they end at {@code right}.
     */
    private record Closing(List<FormattedCharSequence> lines, int y, int right, boolean inMargin) {}

    /**
     * Each page as {@link #layOutSheets} last laid it out, by page index: what is drawn, turned and marked read. No
     * sheets for a page that does not run on, and before {@link #init}.
     */
    private List<Laid> runs;

    /** Where the link of a step's index card leads: a sheet of the step's chapter, from 0. */
    private record TextLink(int sheet, String label) {}

    /** The card links of this layout, by step: a step without one is not in it. */
    private Map<Identifier, TextLink> links = Map.of();

    /** The revision the book opened at, which it keeps: one that changed under it would move its sheets. */
    private final int revision = ClientHandbook.revision();

    private int flipTicks;
    private boolean notesTab;
    private @Nullable Identifier openNote;
    private final ScrollList noteScroll =
            new ScrollList(this::noteCount, () -> Math.max(1, noteRows().size()), () -> {});
    /** The sheet of the open Note being read, from 0: a Note longer than one sheet runs on to the next. */
    private int notePage;

    private int paperLeft;
    private int paperTop;
    private int paperWidth;
    private int paperHeight;
    private int textLeft;
    private int textWidth;
    private int marginLeft;
    private int marginWidth;
    /** The widgets {@link #init} builds. */
    private record Buttons(
            PaperButton back,
            PaperButton next,
            PaperButton handbookTab,
            PaperButton notesButton,
            PaperButton noteBack,
            List<PaperButton> chapterTabs) {}

    /** Absent until {@link #init} has built the widgets. */
    private @Nullable Buttons buttons;

    /** Ticks since the screen opened: the clock an any-of slot's icon cycles on. */
    private int cycleTicks;

    /** The screen closing returns to; none returns to the game. */
    private @Nullable Screen parent;

    /**
     * @param pages    the pages of the Handbook tab, from {@link HandbookPages#of}
     * @param isRead   whether the player has already read an entry: a chapter or a Note
     * @param onViewed told the id of a chapter or Note the player has just opened, once, if it is not read yet
     * @param notes    what the Notes tab lists; empty shows its empty state
     */
    // test-seam: a test builds the book with no memory, so it opens at the cover whatever an earlier test left
    public HandbookScreen(
            List<HandbookPage> pages,
            Predicate<Identifier> isRead,
            Consumer<Identifier> onViewed,
            List<HandbookNote> notes) {
        this(pages, isRead, onViewed, notes, new HandbookMemory());
    }

    /** As above, opening on the page {@code memory} holds, with the flowcharts as it holds them; the screen keeps it up to date. */
    public HandbookScreen(
            List<HandbookPage> pages,
            Predicate<Identifier> isRead,
            Consumer<Identifier> onViewed,
            List<HandbookNote> notes,
            HandbookMemory memory) {
        super(Component.translatable("deepcharter.handbook.screen.title"));
        if (pages.isEmpty()) {
            throw new IllegalArgumentException("the handbook needs at least one page");
        }
        this.pages = List.copyOf(pages);
        this.marks = new PartMarks(this.pages, revision, isRead, onViewed);
        this.runs = Collections.nCopies(this.pages.size(), Laid.NONE);
        Map<Integer, Integer> firstPages = new HashMap<>();
        Map<Integer, HandbookPage.Chapter> byNumber = new HashMap<>();
        int rows = Integer.MAX_VALUE;
        int contentsAt = 0;
        int firstPencil = -1;
        for (int index = 0; index < this.pages.size(); index++) {
            switch (this.pages.get(index)) {
                case HandbookPage.Pencil pencil -> firstPencil = firstPencil < 0 ? index : firstPencil;
                case HandbookPage.Contents contents -> {
                    rows = contents.chapters();
                    contentsAt = index;
                }
                case HandbookPage.Chapter chapter -> {
                    firstPages.put(chapter.number(), index);
                    byNumber.put(chapter.number(), chapter);
                }
                default -> {}
            }
        }
        this.chapterPages = Map.copyOf(firstPages);
        this.chapters = Map.copyOf(byNumber);
        this.contentsPage = contentsAt;
        this.listed = Math.min(rows, firstPages.size());
        this.pencilPage = firstPencil;
        this.firstChapterPage =
                firstPages.values().stream().min(Integer::compare).orElse(this.pages.size());
        this.memory = memory;
        this.page = memory.pageIn(this.pages);
        this.previousPage = page;
        this.isRead = isRead;
        this.onViewed = onViewed;
        this.notes = List.copyOf(notes);
    }

    /** Opens the handbook with the chapters the server synced and the progress it last sent. Marks a viewed chapter read on the server. */
    public static void open(Minecraft client) {
        open(client, null);
    }

    /** As {@link #open(Minecraft)}, and closing the handbook returns to {@code parent} (none: the game). */
    public static void open(Minecraft client, @Nullable Screen parent) {
        if (client.player == null || client.getConnection() == null) {
            return;
        }
        HandbookScreen screen = new HandbookScreen(
                currentPages(client),
                ClientReadMarks::isRead,
                entry -> ClientPlayNetworking.send(new HandbookReadPayload(entry)),
                ClientNotes.entries(),
                HandbookMemory.SESSION);
        screen.parent = parent;
        client.gui.setScreen(screen);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    /**
     * Opens the handbook on {@code note}, because the player used its block in the world. The Note is listed even when the charter has
     * not found it, so it can be read all the same.
     */
    public static void openNoteFromWorld(Minecraft client, Identifier note) {
        if (client.player == null || client.getConnection() == null || !Notes.exists(note)) {
            return;
        }
        List<HandbookNote> listed = new ArrayList<>(ClientNotes.entries());
        if (listed.stream().noneMatch(entry -> entry.id().equals(note))) {
            listed.add(ClientNotes.entry(note));
            listed.sort(Comparator.comparingInt(HandbookNote::number));
        }
        HandbookScreen screen = new HandbookScreen(
                currentPages(client),
                ClientReadMarks::isRead,
                entry -> ClientPlayNetworking.send(new HandbookReadPayload(entry)),
                listed);
        client.gui.setScreen(screen);
        screen.openNote(note);
    }

    /** The pages of the Handbook tab, from the chapters, progress and pencil paths the server synced. */
    public static List<HandbookPage> currentPages(Minecraft client) {
        Map<Identifier, HandbookChapter> chapters = new LinkedHashMap<>();
        HandbookChapters.all(Objects.requireNonNull(
                                client.getConnection(),
                                "the handbook pages need a connection to the server for its chapters")
                        .registryAccess())
                .forEach(chapter -> chapters.put(chapter.key().identifier(), chapter.value()));
        return HandbookPages.withPencil(HandbookPages.of(chapters, ClientHandbook.completed()), ClientPencil.entries());
    }

    /**
     * The lang key of the margin note of a chapter: {@code deepcharter.handbook.chapter.<namespace>.<path>.margin}, with each
     * {@code /} of the path turned into a dot, so that two namespaces never share a note.
     */
    public static String marginKey(Identifier chapter) {
        return HandbookParts.chapterKey(chapter) + ".margin";
    }

    /** The lang key of page {@code part} (from 1) of the text of a chapter: the chapter's key, then {@code .text.<part>}. */
    public static String textKey(Identifier chapter, int part) {
        return HandbookParts.textKey(chapter, part);
    }

    /**
     * Page {@code part} of the text of a chapter, with the tuned numbers and keys it quotes: the pages on a
     * Mole, a write-off, the rescue tug (#1627) and the Prospector give their prices, so a retune cannot leave one
     * behind, the climb home's page what a climb of
     * 100 m burns (#1275), the lava loop's page the lining key
     * as bound, the hull's defences page the cells a coolant canister quenches (#1888), and the light tower's page
     * its burn and radius (#1614).
     */
    // test-seam: the tests read a page at the client's revision; an open screen keeps the one it opened at
    public static Component chapterText(Identifier chapter, int part) {
        return RevisedText.of(printedText(chapter, part), ClientHandbook.revision());
    }

    /** As {@link #chapterText}, before any revision. */
    private static Component printedText(Identifier chapter, int part) {
        String key = textKey(chapter, part);
        if (key.equals(TUG_PAGE)) {
            return Component.translatable(TUG_PAGE, Money.format(HangarPrices.tug()));
        }
        if (key.equals(MOLE_PAGE)) {
            return Component.translatable(MOLE_PAGE, Money.format(HangarPrices.restoringOwn(0)));
        }
        if (key.equals(WRITE_OFF_PAGE)) {
            return Component.translatable(WRITE_OFF_PAGE, Money.format(HangarPrices.writeOff(0)));
        }
        if (key.equals(PROSPECTOR_PAGE)) {
            return Component.translatable(PROSPECTOR_PAGE, Money.format(HangarPrices.restoring(Chassis.PROSPECTOR)));
        }
        if (key.equals(FUEL_PAGE)) {
            return Component.translatable(key, Component.keybind("key.inventory"));
        }
        if (key.equals(CLIMB_PAGE)) {
            return Component.translatable(
                    key, ClimbHomeHint.litres(ReturnGauge.stockLitresPerHundredMetres()), ClimbHomeHint.PER_METRES);
        }
        if (key.equals(LAVA_PAGE)) {
            return Component.translatable(key, Component.keybind("key.deepcharter.line_slab"));
        }
        if (key.equals(COOLANT_PAGE)) {
            return Component.translatable(key, PodCoolantTuning.DEFAULT.quenchesPerCanister());
        }
        if (key.equals(LIMPET_PAGE)) {
            return Component.translatable(
                    key,
                    Component.keybind("key.attack"),
                    Component.keybind("key.sprint"),
                    Component.keybind("key.forward"));
        }
        if (key.equals(TOWER_PAGE)) {
            LightTowerTuning tower = LightTowerTuning.DEFAULT;
            return Component.translatable(key, tower.minutesOf(tower.tankLitres()), tower.radius());
        }
        return Component.translatable(key);
    }

    // test-seam: the page in view is navigation state that reaches the player only as a flipping sheet (the counter
    // shows the page being left until the flip ends), and goTo's clamping at the cover and the end is what tests pin
    public int page() {
        return page;
    }

    /** Flips to the first sheet of page {@code index}, stopping at the cover and the end page. */
    public void goTo(int index) {
        flipTo(index, 0);
    }

    /**
     * Next: the page's next sheet, or the next page. The cover leads straight to the chapter the player is on, while
     * there is one: the slip, the letter and the contents between them are for who turns back (#2788).
     */
    private void forward() {
        int open = pages.get(page) instanceof HandbookPage.Cover ? openChapter() : -1;
        if (open >= 0) {
            flipTo(open, 0);
        } else if (sheet < sheetsOf(page) - 1) {
            flipTo(page, sheet + 1);
        } else if (page < pages.size() - 1) {
            flipTo(page + 1, 0);
        }
    }

    /** The index of the chapter the player is on, the one in full with a step not done yet; -1 when there is none. */
    private int openChapter() {
        for (int index = 0; index < pages.size(); index++) {
            if (pages.get(index) instanceof HandbookPage.Chapter chapter
                    && chapter.visibility() == HandbookVisibility.FULL
                    && !chapter.isComplete()) {
                return index;
            }
        }
        return -1;
    }

    /** Back: the page's sheet before, or the last sheet of the page before. */
    private void backward() {
        if (sheet > 0) {
            flipTo(page, sheet - 1);
        } else if (page > 0) {
            flipTo(page - 1, sheetsOf(page - 1) - 1);
        }
    }

    /**
     * Flips to sheet {@code toSheet} of page {@code index}, both clamped to the book. Where the book is open is
     * remembered, and what the sheet shows is reported.
     */
    private void flipTo(int index, int toSheet) {
        int target = Mth.clamp(index, 0, pages.size() - 1);
        int targetSheet = Mth.clamp(toSheet, 0, sheetsOf(target) - 1);
        if (target == page && targetSheet == sheet) {
            return;
        }
        previousPage = page;
        previousSheet = sheet;
        page = target;
        sheet = targetSheet;
        flipTicks = tuning().flipTicks();
        remember();
        reportViewed();
        updateButtons();
    }

    /** Reports the chapter of the page in view, once, if the player may read it in full and has not read it yet. */
    private void reportViewed() {
        Identifier viewed = switch (pages.get(page)) {
            case HandbookPage.Chapter chapter when chapter.visibility() == HandbookVisibility.FULL -> chapter.id();
            default -> null;
        };
        if (viewed != null && !isRead.test(viewed) && reported.add(viewed)) {
            onViewed.accept(viewed);
        }
        reportParts();
    }

    /** Reports each part that ends on the sheet in view, once, if it is not read yet. */
    private void reportParts() {
        if (!sheets(page).isEmpty()) {
            sheets(page).get(sheet).ended().forEach(part -> marks.view(page, part));
        }
    }

    /**
     * Remembers the page in view, and on a page that runs on the line at the top of the sheet. A chapter's first sheet
     * is remembered as its steps: which text stands first under them changes as more are bound.
     */
    private void remember() {
        List<RunOn.Sheet> run = sheets(page);
        boolean onSteps = pages.get(page) instanceof HandbookPage.Chapter && sheet == 0;
        if (onSteps || run.isEmpty() || run.get(sheet).lines().isEmpty()) {
            memory.remember(pages.get(page), "", 0);
            return;
        }
        RunOn.PlacedLine top = run.get(sheet).lines().getFirst();
        memory.remember(pages.get(page), PartMarks.keys(pages.get(page)).get(top.part()), top.index());
    }

    /**
     * Opens page {@code index} on its first sheet, or, if the player has had it open before, on the sheet with the
     * first part they have not read.
     */
    private void goToNew(int index) {
        int part = marks.isOpened(index) ? marks.firstUnread(index) : -1;
        flipTo(index, part < 0 ? 0 : RunOn.sheetOf(sheets(index), part, 0));
    }

    public void showNotes() {
        notesTab = true;
        openNote = null;
        updateButtons();
    }

    public void showHandbook() {
        notesTab = false;
        // A resize on the Notes tab may have moved the book to a sheet nobody has seen yet.
        reportParts();
        updateButtons();
    }

    /** Whether the player has yet to read {@code note}, which the Notes list marks. */
    public boolean noteUnread(Identifier note) {
        return !isRead.test(note);
    }

    /** Opens {@code note} on the Notes tab. Reports it as viewed the first time, if it is not read yet. An id the tab does not list is ignored. */
    public void openNote(Identifier note) {
        if (notes.stream().noneMatch(entry -> entry.id().equals(note))) {
            return;
        }
        notesTab = true;
        openNote = note;
        notePage = 0;
        if (noteUnread(note) && reported.add(note)) {
            onViewed.accept(note);
        }
        updateButtons();
    }

    /** Back from a Note to the list. */
    public void closeNote() {
        openNote = null;
        updateButtons();
    }

    /**
     * The rows of the Notes list that fit on the sheet from the scroll position, top to bottom. Needs the screen to be initialised.
     * The same boxes are drawn and are the click targets.
     */
    public List<NoteRow> noteRows() {
        List<NoteRow> rows = new ArrayList<>();
        int y = notesTop();
        for (int index = noteScroll.first(); index < notes.size() && y + font.lineHeight + 2 <= bottom(); index++) {
            rows.add(
                    new NoteRow(notes.get(index).id(), textLeft, y - 1, textLeft + textWidth, y + font.lineHeight + 2));
            y += font.lineHeight + 4;
        }
        return rows;
    }

    private int noteCount() {
        return notes.size();
    }

    private int notesTop() {
        return paperTop + tuning().topMargin() + Math.round(font.lineHeight * 1.25f) + 2 + tuning().paragraphGap();
    }

    private static String label(HandbookNote note) {
        return Notes.label(note.id());
    }

    private HandbookNote note(Identifier id) {
        return notes.stream().filter(entry -> entry.id().equals(id)).findFirst().orElseThrow();
    }

    @Override
    protected void init() {
        paperWidth = Math.min(
                tuning().paperWidth(),
                width
                        - QuestMapTuning.current().windowMargin()
                        - QuestMapTuning.current().chapterTabWidth());
        // The sheet and the tab above it always fit the window, so in the smallest one the sheet gives up its 100
        // px floor.
        paperHeight = Mth.clamp(
                height - tuning().tabHeight() - 16,
                Math.min(100, height - tuning().tabHeight()),
                tuning().paperMaxHeight());
        paperLeft = Math.min(
                (width - paperWidth) / 2,
                width
                        - paperWidth
                        - QuestMapTuning.current().chapterTabWidth()
                        - QuestMapTuning.current().tabEdgeGap());
        paperTop = (height - paperHeight + tuning().tabHeight()) / 2;
        textLeft = paperLeft + tuning().bindingWidth() + tuning().padding();
        boolean hasMargin = paperWidth >= MARGIN_MIN_PAPER_WIDTH;
        marginWidth = hasMargin ? tuning().marginWidth() : 0;
        int textRight =
                paperLeft + paperWidth - tuning().padding() - (hasMargin ? marginWidth + tuning().marginGap() : 0);
        textWidth = textRight - textLeft;
        marginLeft = textRight + tuning().marginGap();
        layOutSheets();

        int tabY = paperTop - tuning().tabHeight() + 1;
        int tabX = paperLeft + tuning().bindingWidth() + 4;
        PaperButton handbookTab = addRenderableWidget(new PaperButton(
                tabX,
                tabY,
                tuning().tabWidth(),
                tuning().tabHeight(),
                Component.translatable("deepcharter.handbook.screen.tab.handbook"),
                button -> showHandbook()));
        PaperButton notesButton = addRenderableWidget(new PaperButton(
                tabX + tuning().tabWidth() + 2,
                tabY,
                tuning().tabWidth(),
                tuning().tabHeight(),
                Component.translatable("deepcharter.handbook.screen.tab.notes"),
                button -> showNotes()));
        int buttonY = paperTop + paperHeight - tuning().buttonHeight() - 4;
        PaperButton noteBack = addRenderableWidget(new PaperButton(
                textLeft,
                buttonY,
                tuning().buttonWidth(),
                tuning().buttonHeight(),
                Component.translatable("deepcharter.handbook.notes.back"),
                button -> closeNote()));
        PaperButton back = addRenderableWidget(new PaperButton(
                textLeft,
                buttonY,
                tuning().buttonWidth(),
                tuning().buttonHeight(),
                Component.translatable("deepcharter.handbook.screen.back"),
                button -> backward()));
        PaperButton next = addRenderableWidget(new PaperButton(
                paperLeft + paperWidth - tuning().padding() - tuning().buttonWidth(),
                buttonY,
                tuning().buttonWidth(),
                tuning().buttonHeight(),
                Component.translatable("deepcharter.handbook.screen.next"),
                button -> pressNext()));
        buttons = new Buttons(back, next, handbookTab, notesButton, noteBack, chapterTabs());
        // The page the book opens on is read by opening it.
        if (!notesTab) {
            reportParts();
        }
        // A resize can change how many sheets a Note takes, so the sheet that was on screen may be gone.
        if (openNote != null) {
            notePage = Mth.clamp(notePage, 0, noteSheets() - 1);
        }
        updateButtons();
    }

    /**
     * The tabs down the right edge of the sheet, stepped as far as the sheet is tall: the intro's first, then one for each chapter, then
     * the pencil sheet's once a Note has drawn a path. The intro's opens the contents, a chapter's opens its steps, the
     * last opens the pencil sheet. A tab is at index {@link #section} of the list.
     */
    private List<PaperButton> chapterTabs() {
        QuestMapTuning q = QuestMapTuning.current();
        int count = listed + 1 + (pencilPage >= 0 ? 1 : 0);
        int pitch = Math.min(tuning().tabHeight() + q.chapterTabGap(), (paperHeight - q.chapterTabTop()) / count);
        int tabsTop = paperTop + q.chapterTabTop();
        int minPitch = font.lineHeight + q.chapterTabGap();
        int tabHeight = pitch - q.chapterTabGap();
        if (pitch < minPitch) {
            // a window too short for the tabs to be a line of text each: they stand a line tall, the gap between them
            // goes first when even that is too long for the window, and the column starts higher
            pitch = Math.max(font.lineHeight, Math.min(minPitch, height / count));
            tabHeight = Math.max(font.lineHeight, pitch - q.chapterTabGap());
            tabsTop = Math.max(0, paperTop + paperHeight - count * pitch);
        }
        List<PaperButton> tabs = new ArrayList<>();
        for (int section = 0; section < count; section++) {
            int target = section;
            PaperButton tab = addRenderableWidget(new PaperButton(
                    paperLeft + paperWidth - 1,
                    tabsTop + section * pitch,
                    q.chapterTabWidth(),
                    tabHeight,
                    section == 0
                            ? Component.literal(INTRO_TAB)
                            : section > listed
                                    ? Component.translatable("deepcharter.handbook.pencil.tab")
                                    : Component.literal(Integer.toString(section)),
                    button -> goTo(
                            target == 0
                                    ? contentsPage
                                    : target > listed ? pencilPage : firstPageOf(chapterPage(target)))));
            tab.setJoinsLeft();
            tabs.add(tab);
        }
        return tabs;
    }

    /**
     * The section of the book the open page belongs to, whose tab reads as selected: 0 for the intro (cover, slip, letter and
     * contents), a chapter's number, the pencil sheet's own tab after the chapters, or -1 for what has no tab: a
     * chapter the contents do not list yet, the end pages and the Notes tab.
     */
    public int section() {
        if (notesTab) {
            return -1;
        }
        if (pages.get(page) instanceof HandbookPage.Pencil) {
            return listed + 1;
        }
        int chapter = HandbookPage.chapterNumber(pages.get(page));
        if (chapter > 0) {
            return chapter <= listed ? chapter : -1;
        }
        return page < firstChapterPage ? 0 : -1;
    }

    /** The next button turns a page of the handbook, or a sheet of an open Note, and from the last sheet of a Note goes back to its first. */
    private void pressNext() {
        if (notesTab) {
            turnNote((notePage + 1)
                    % notePages(note(Objects.requireNonNull(
                            openNote, "the next button turns Note sheets only while a Note is open"))));
        } else {
            forward();
        }
    }

    /** How many sheets the open Note takes, or 0 while no Note is open. */
    public int noteSheets() {
        return openNote == null ? 0 : notePages(note(openNote));
    }

    /** Turns the open Note to sheet {@code sheet}, from 0, stopping at its first and last sheet. Does nothing while no Note is open. */
    public void turnNote(int sheet) {
        if (openNote == null) {
            return;
        }
        notePage = Mth.clamp(sheet, 0, noteSheets() - 1);
        updateButtons();
    }

    private void updateButtons() {
        Buttons built = buttons;
        if (built == null) {
            return;
        }
        built.back().visible = !notesTab;
        built.next().visible = !notesTab || (openNote != null && notePages(note(openNote)) > 1);
        built.back().active = !notesTab && (page > 0 || sheet > 0);
        built.next().active = notesTab || page < pages.size() - 1 || sheet < sheetsOf(page) - 1;
        built.noteBack().visible = notesTab && openNote != null;
        int section = section();
        for (int i = 0; i < built.chapterTabs().size(); i++) {
            PaperButton tab = built.chapterTabs().get(i);
            HandbookPage.Chapter entry = chapters.get(i);
            tab.visible = !notesTab;
            tab.setSelected(i == section);
            tab.setFaded(entry != null && entry.visibility() == HandbookVisibility.CLASSIFIED);
        }
        built.handbookTab().setSelected(!notesTab);
        built.notesButton().setSelected(notesTab);
    }

    @Override
    public void tick() {
        super.tick();
        cycleTicks++;
        if (flipTicks > 0) {
            flipTicks--;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (HandbookKeys.OPEN.matches(event)) {
            onClose();
            return true;
        }
        if (!notesTab && event.isLeft()) {
            backward();
            return true;
        }
        if (!notesTab && event.isRight()) {
            forward();
            return true;
        }
        if (notesTab && openNote != null && event.isLeft()) {
            turnNote(Math.max(0, notePage - 1));
            return true;
        }
        if (notesTab && openNote != null && event.isRight()) {
            turnNote(Math.min(notePages(note(openNote)) - 1, notePage + 1));
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        if (notesTab && openNote == null) {
            for (NoteRow row : noteRows()) {
                if (row.contains(event.x(), event.y())) {
                    openNote(row.note());
                    return true;
                }
            }
        }
        if (flipTicks == 0
                && !notesTab
                && sheet == 0
                && pages.get(page) instanceof HandbookPage.Chapter chapter
                && chapter.visibility() != HandbookVisibility.CLASSIFIED
                && clickMap(chapter, event)) {
            return true;
        }
        if (flipTicks == 0 && !notesTab) {
            if (pages.get(page) instanceof HandbookPage.Contents contents) {
                for (ContentsEntry entry : contentsEntries(contents, sheet)) {
                    if (entry.contains(event.x(), event.y())) {
                        goToNew(entry.page());
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** A click on a chapter's map: the index card first (its link, its items), then a step. */
    private boolean clickMap(HandbookPage.Chapter chapter, MouseButtonEvent event) {
        MapFrame frame = mapFrame(chapter);
        if (chapter.visibility() == HandbookVisibility.FULL) {
            QuestMap.Card card = indexCard(chapter);
            if (card.link() != null && card.link().contains(event.x(), event.y())) {
                flipTo(
                        page,
                        Objects.requireNonNull(links.get(shownStep(chapter).id()))
                                .sheet());
                return true;
            }
            QuestMap.CardItem item = cardItemUnder(chapter, event.x(), event.y());
            if (item != null) {
                CatalogueScreens.open(item.shown(cycleTicks));
                return true;
            }
            if (card.box().contains(event.x(), event.y())) {
                return true;
            }
        }
        if (!frame.clip().contains(event.x(), event.y())) {
            return false;
        }
        int step = stepUnder(chapter, event.x(), event.y());
        if (step >= 0) {
            memory.pick(
                    chapter.number(), chapter.chapter().directives().get(step).id());
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (notesTab && openNote == null && scrollY != 0) {
            return noteScroll.mouseScrolled(scrollY);
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        int shown = page;
        int shownSheet = sheet;
        float squeeze = 1;
        if (flipTicks > 0 && !notesTab) {
            float progress = Mth.clamp(1 - (flipTicks - partialTick) / tuning().flipTicks(), 0, 1);
            shown = progress < 0.5f ? previousPage : page;
            shownSheet = progress < 0.5f ? previousSheet : sheet;
            squeeze = Math.max(0.03f, progress < 0.5f ? 1 - 2 * progress : 2 * progress - 1);
        }
        graphics.pose().pushMatrix();
        graphics.pose().translate(paperLeft, 0);
        graphics.pose().scale(squeeze, 1);
        graphics.pose().translate(-paperLeft, 0);
        PaperDraw.sheet(graphics, paperLeft, paperTop, paperWidth, paperHeight);
        if (notesTab) {
            drawNotes(graphics);
        } else {
            HandbookPage.Chapter under =
                    flipTicks == 0 && shownSheet == 0 && pages.get(shown) instanceof HandbookPage.Chapter chapter
                            ? chapter
                            : null;
            int hoveredStep = under == null ? -1 : stepUnder(under, mouseX, mouseY);
            QuestMap.CardItem atMouse = under == null ? null : cardItemAt(under, mouseX, mouseY);
            boolean opens = CatalogueScreens.canOpen();
            drawPage(graphics, shown, shownSheet, hoveredStep, opens ? atMouse : null);
            if (atMouse != null && !opens) {
                // The item's recipe has no room to open, so its cue is disabled; say why, and how to make room.
                graphics.setTooltipForNextFrame(
                        font,
                        List.of(tr("quest.item_closed"), tr("quest.item_closed.fix")),
                        Optional.empty(),
                        mouseX,
                        mouseY);
            }
            Buttons built = widgets();
            PaperDraw.centered(
                    graphics,
                    font,
                    Component.translatable(
                            "deepcharter.handbook.screen.page", sheetNumber(shown, shownSheet), sheetTotal()),
                    (built.next().getX() + built.back().getRight()) / 2,
                    built.back().getY() + 3,
                    1,
                    tuning().faintInkColor());
        }
        graphics.pose().popMatrix();
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    /**
     * Draws sheet {@code onSheet} (from 0) of page {@code index}; on a chapter's first, step {@code hoveredStep} and
     * the index card's item {@code hoveredItem} are under the mouse.
     */
    private void drawPage(
            GuiGraphicsExtractor graphics,
            int index,
            int onSheet,
            int hoveredStep,
            QuestMap.@Nullable CardItem hoveredItem) {
        switch (pages.get(index)) {
            case HandbookPage.Cover cover -> drawCover(graphics);
            case HandbookPage.Slip slip -> drawSlip(graphics);
            case HandbookPage.Letter letter -> drawLetter(graphics);
            case HandbookPage.Contents contents -> drawContents(graphics, contents, onSheet);
            case HandbookPage.Controls controls -> drawRun(graphics, index, onSheet);
            case HandbookPage.Chapter chapter -> {
                if (onSheet == 0) {
                    drawSteps(graphics, chapter, hoveredStep, hoveredItem);
                }
                drawRun(graphics, index, onSheet);
            }
            case HandbookPage.Pencil pencil -> drawPencil(graphics, pencil);
            case HandbookPage.Appendix appendix -> drawAppendix(graphics);
            case HandbookPage.Contract contract -> drawRun(graphics, index, onSheet);
        }
    }

    /** The middle of the page, the binding band left out. */
    private int centerX() {
        return paperLeft + tuning().bindingWidth() + (paperWidth - tuning().bindingWidth()) / 2;
    }

    private int bottom() {
        return paperTop + paperHeight - tuning().buttonHeight() - 10;
    }

    private Component tr(String key, Object... args) {
        return RevisedText.of(Component.translatable("deepcharter.handbook." + key, args), revision);
    }

    /** The line a revised book carries at its top, if it is one. */
    private void drawRevisionNotice(GuiGraphicsExtractor graphics) {
        if (revision > Revisions.FIRST) {
            // lang-fit: revision_notice
            PaperDraw.centered(
                    graphics,
                    font,
                    revisionNotice(),
                    centerX(),
                    paperTop + tuning().noticeTop(),
                    1,
                    tuning().faintInkColor());
        }
    }

    private Component revisionNotice() {
        // Each revision has a line of its own, which names the pages it changed.
        return tr("revision." + revision + ".notice");
    }

    /** How the revision's line fits the sheet. */
    // test-seam: the lang-fit gate (#1559) measures the line against the sheet the screen lays out
    public TextFit revisionNoticeFit(Component line) {
        int room = paperWidth - tuning().bindingWidth() - 4;
        return new TextFit(inkWidth(line.getString()) - room, "the sheet's " + room + " px right of its binding");
    }

    private void drawCover(GuiGraphicsExtractor graphics) {
        drawRevisionNotice(graphics);
        int y = PaperDraw.centered(
                graphics,
                font,
                tr("cover.company"),
                centerX(),
                paperTop + tuning().topMargin() + 6 + (revision > Revisions.FIRST ? tuning().noticeShift() : 0),
                1,
                tuning().faintInkColor());
        y = PaperDraw.centered(graphics, font, tr("cover.divisions"), centerX(), y, 1, tuning().faintInkColor());
        Component title = tr("cover.title");
        float scale =
                Math.min(2f, (float) textWidth / Math.max(1, font.width(PaperDraw.ink(title, tuning().inkColor()))));
        y = PaperDraw.centered(graphics, font, title, centerX(), y + 14, scale, tuning().inkColor());
        PaperDraw.centered(graphics, font, tr("cover.subtitle"), centerX(), y + 4, 1, tuning().inkColor());
        PaperDraw.stamp(graphics, font, tr("cover.stamp"), centerX(), bottom() - 28, -7, tuning().stampColor());
    }

    private void drawSlip(GuiGraphicsExtractor graphics) {
        int y = PaperDraw.centered(
                        graphics,
                        font,
                        tr("slip.heading"),
                        centerX(),
                        paperTop + tuning().topMargin(),
                        1.5f,
                        tuning().inkColor())
                + tuning().paragraphGap();
        String player = minecraft != null && minecraft.player != null
                ? minecraft.player.getName().getString()
                : "";
        y = PaperDraw.wrapped(graphics, font, tr("slip.issued_to", player), textLeft, y, textWidth, tuning().inkColor())
                + 2;
        Component charter = ClientCharter.view()
                .map(view -> (Component) Component.literal(view.name()))
                .orElseGet(() -> tr("slip.no_charter"));
        y = PaperDraw.wrapped(graphics, font, tr("slip.charter", charter), textLeft, y, textWidth, tuning().inkColor())
                + tuning().paragraphGap() * 2;
        PaperDraw.wrapped(graphics, font, tr("slip.note"), textLeft, y, textWidth, tuning().inkColor());
        margin(graphics, "deepcharter.handbook.slip.margin");
        PaperDraw.stamp(graphics, font, tr("slip.stamp"), centerX(), bottom() - 28, 6, tuning().stampColor());
    }

    private void drawLetter(GuiGraphicsExtractor graphics) {
        int y = PaperDraw.centered(
                        graphics,
                        font,
                        tr("letter.heading"),
                        centerX(),
                        paperTop + tuning().topMargin(),
                        1.25f,
                        tuning().inkColor())
                + tuning().paragraphGap();
        y = PaperDraw.wrapped(graphics, font, tr("letter.body.1"), textLeft, y, textWidth, tuning().inkColor())
                + tuning().paragraphGap();
        y = PaperDraw.wrapped(graphics, font, tr("letter.body.2"), textLeft, y, textWidth, tuning().inkColor())
                + tuning().paragraphGap();
        PaperDraw.centered(
                graphics, font, tr("letter.signature"), textLeft + textWidth * 3 / 4, y, 1, tuning().inkColor());
        margin(graphics, "deepcharter.handbook.letter.margin");
    }

    /**
     * The page each row of the contents opens: the chapters', then the controls and Appendix A once they are bound,
     * then, while one sheet has room for them too, the issue slip and the letter, which Next passes by from the cover.
     */
    private List<Integer> contentsPages(HandbookPage.Contents contents) {
        List<Integer> opens = new ArrayList<>();
        for (int number = 1; number <= contents.chapters(); number++) {
            opens.add(firstPageOf(chapterPage(number)));
        }
        for (int index = 0; index < pages.size(); index++) {
            if (pages.get(index) instanceof HandbookPage.Controls
                    || pages.get(index) instanceof HandbookPage.Contract) {
                opens.add(index);
            }
        }
        List<Integer> front = IntStream.range(0, pages.size())
                .filter(index -> pages.get(index) instanceof HandbookPage.Slip
                        || pages.get(index) instanceof HandbookPage.Letter)
                .boxed()
                .toList();
        if (opens.size() + front.size() <= contentsPerSheet()) {
            opens.addAll(front);
        }
        return opens;
    }

    /** How many rows of the contents fit one sheet, the last ending above Back and Next. */
    private int contentsPerSheet() {
        int room = paperTop + paperHeight - tuning().buttonHeight() - 4 - (contentsTop() - 1);
        return Math.max(1, (room - contentsGap()) / (font.lineHeight + 4));
    }

    /** The space above the rows under the chapters, so that they do not read as two more chapters. */
    private int contentsGap() {
        return (font.lineHeight + 4) / 2;
    }

    /**
     * The rows of sheet {@code onSheet} (from 0) of the contents, top to bottom, every one on one line. Needs the
     * screen to be initialised. The same boxes are drawn and are the click targets.
     */
    public List<ContentsEntry> contentsEntries(HandbookPage.Contents contents, int onSheet) {
        List<ContentsEntry> entries = new ArrayList<>();
        int y = contentsTop();
        for (int index : contentsPages(contents).stream()
                .skip((long) onSheet * contentsPerSheet())
                .limit(contentsPerSheet())
                .toList()) {
            if (pages.get(index) instanceof HandbookPage.Controls && !entries.isEmpty()) {
                y += contentsGap();
            }
            entries.add(new ContentsEntry(index, textLeft, y - 1, textLeft + mapWidth(), y + font.lineHeight + 2));
            y += font.lineHeight + 4;
        }
        return entries;
    }

    /** The widgets, for code that runs only on a screen that has been initialised. */
    private Buttons widgets() {
        return Objects.requireNonNull(buttons, () -> "the handbook buttons are built in init(), which has not run");
    }

    private int contentsTop() {
        return paperTop + tuning().topMargin() + Math.round(font.lineHeight * 1.25f) + 2 + tuning().paragraphGap();
    }

    private void drawContents(GuiGraphicsExtractor graphics, HandbookPage.Contents contents, int onSheet) {
        int sheets = Math.ceilDiv(contentsPages(contents).size(), contentsPerSheet());
        Component heading = sheets > 1 ? tr("contents.heading.part", onSheet + 1, sheets) : tr("contents.heading");
        PaperDraw.centered(
                graphics, font, heading, centerX(), paperTop + tuning().topMargin(), 1.25f, tuning().inkColor());
        for (ContentsEntry box : contentsEntries(contents, onSheet)) {
            int y = box.top() + 1;
            HandbookPage.Chapter chapter = chapters.get(HandbookPage.chapterNumber(pages.get(box.page())));
            Component status = contentsStatus(box.page(), chapter);
            if (chapter != null && chapter.visibility() == HandbookVisibility.CLASSIFIED) {
                PaperDraw.redacted(
                        graphics,
                        font,
                        I18n.get("deepcharter.handbook.contents.entry.classified", chapter.number()),
                        textLeft,
                        y,
                        mapWidth() - stampWidth(status),
                        tuning().inkColor());
            } else {
                // lang-fit: contents_row
                String line = chapter != null
                        ? contentsRow(chapter.number(), chapter.chapter().title(), status)
                                .line()
                        : cut(contentsLabel(pages.get(box.page())).getString(), mapWidth() - stampWidth(status));
                graphics.text(
                        font,
                        PaperDraw.ink(Component.literal(line), tuning().inkColor()),
                        textLeft,
                        y,
                        Colors.opaque(tuning().inkColor()),
                        false);
            }
            if (status != null) {
                graphics.text(
                        font,
                        PaperDraw.ink(status, tuning().stampColor()),
                        textLeft + mapWidth() - stampWidth(status) + STAMP_GAP,
                        y,
                        Colors.opaque(tuning().stampColor()),
                        false);
            }
        }
    }

    /** What the contents call a page that is no chapter. */
    private Component contentsLabel(HandbookPage page) {
        return switch (page) {
            case HandbookPage.Controls controls -> tr("controls.label");
            case HandbookPage.Slip slip -> tr("slip.heading");
            case HandbookPage.Letter letter -> tr("letter.heading");
            default -> tr("contents.appendix");
        };
    }

    /**
     * The stamp of the contents row that opens page {@code index}, of {@code chapter} if it is a chapter's: NEW while
     * the page has a part the player has not opened, or the chapter they are on has not been opened at all.
     */
    private @Nullable Component contentsStatus(int index, HandbookPage.@Nullable Chapter chapter) {
        if (marks.unread(index)) {
            return tr("contents.new");
        }
        if (chapter == null || chapter.visibility() == HandbookVisibility.CLASSIFIED) {
            return null;
        }
        if (chapter.isComplete()) {
            return tr("contents.done");
        }
        return chapter.visibility() == HandbookVisibility.FULL && !isRead.test(chapter.id())
                ? tr("contents.new")
                : null;
    }

    /** The room a row's stamp (DONE, NEW) takes at its right, with the gap before it; none without one. */
    private int stampWidth(@Nullable Component stamp) {
        return stamp == null ? 0 : font.width(stamp) + STAMP_GAP;
    }

    private int inkWidth(String line) {
        return font.width(PaperDraw.ink(Component.literal(line), 0));
    }

    /** {@code line} as it fits {@code room}: whole, or cut with dots. */
    private String cut(String line, int room) {
        return inkWidth(line) <= room ? line : font.plainSubstrByWidth(line, room - font.width("...")) + "...";
    }

    /**
     * The contents entry of chapter {@code number}, titled {@code title}, beside {@code stamp}: "9. Title". A sheet too
     * narrow for that drops the number before it cuts the title, since the chapter's tab carries the number.
     */
    private Row contentsRow(int number, Component title, @Nullable Component stamp) {
        int room = mapWidth() - stampWidth(stamp);
        String whole = tr("contents.entry", number, title).getString();
        if (inkWidth(whole) <= room) {
            return new Row(whole, inkWidth(whole) - room);
        }
        String bare = title.getString();
        return new Row(cut(bare, room), inkWidth(bare) - room);
    }

    /** The Notes list's row of the Note labelled {@code label}, titled {@code title}, beside {@code stamp}. */
    private Row noteRow(String label, Component title, @Nullable Component stamp) {
        String whole = tr("notes.entry", label, title).getString();
        int room = textWidth - stampWidth(stamp);
        return new Row(cut(whole, room), inkWidth(whole) - room);
    }

    /** How chapter {@code number}'s contents entry, titled {@code title}, fits beside the widest stamp it can carry. */
    // test-seam: the lang-fit gate (#1559) measures every chapter title against the row the screen lays out
    public TextFit contentsRowFit(int number, Component title) {
        int over = Stream.of(tr("contents.done"), tr("contents.new"))
                .mapToInt(stamp -> contentsRow(number, title, stamp).over())
                .max()
                .orElseThrow();
        return new TextFit(over, "a contents row " + mapWidth() + " px wide, less its DONE or NEW");
    }

    /** How Note {@code note}'s row, titled {@code title}, fits beside its NEW stamp. */
    // test-seam: the lang-fit gate (#1559) measures every Note title against the row the screen lays out
    public TextFit noteRowFit(Identifier note, Component title) {
        return new TextFit(
                noteRow(Notes.label(note), title, tr("notes.new")).over(),
                "a Notes row " + textWidth + " px wide, less its NEW");
    }

    /**
     * How margin note {@code note} fits the margin column, above Back and Next, on the page of this book whose text
     * starts lowest.
     */
    // test-seam: the lang-fit gate (#1559) measures every margin note against the column the screen lays out
    public TextFit marginFit(Component note) {
        if (marginWidth <= 0) {
            return TextFit.NOT_DRAWN;
        }
        int depth = PaperDraw.wrappedHeight(font, note, marginLineWidth()) - 1;
        int top = marginTop();
        for (Laid laid : runs) {
            top = Math.max(top, bodyTop(laid.heading()));
        }
        return new TextFit(
                top + depth - marginBottom(),
                "a margin column " + marginLineWidth() + " px wide and " + (marginBottom() - top) + " px deep");
    }

    /** How step {@code step} of chapter {@code number} fits its clickable box of the quest map, open or done. */
    // test-seam: the lang-fit gate (#1559) measures every directive against the step box the screen lays out
    public TextFit stepFit(int number, Identifier step) {
        HandbookPage.Chapter chapter = chapterPage(number);
        Component text = entry(chapter, step).text();
        int boxWidth = mapLayout(chapter).boxWidth();
        int over = Stream.of(false, true)
                .mapToInt(done -> QuestMap.stepOverflow(font, QuestMap.stepText(text, done), boxWidth))
                .max()
                .orElseThrow();
        return new TextFit(
                over,
                "a step box " + boxWidth + " px wide that shows "
                        + QuestMapTuning.current().stepMaxLines() + " lines");
    }

    /**
     * How the index card of step {@code step} of chapter {@code number} fits: its foot above the steps', and its head's
     * "Step N" clear of the widest page link.
     */
    // test-seam: the lang-fit gate (#1559) measures every directive against the card that shows it whole
    public TextFit indexCardFit(int number, Identifier step) {
        HandbookPage.Chapter chapter = chapterPage(number);
        QuestMap.Card card = indexCard(chapter, entry(chapter, step), pageLink(sheetTotal()), true);
        int stepsTop = mapFrame(chapter).clip().y();
        int labelRight = card.box().x()
                + QuestMapTuning.current().cardInset()
                + font.width(PaperDraw.ink(tr("quest.step", card.stepNumber()), 0));
        return new TextFit(
                Math.max(
                        card.box().bottom() - stepsTop,
                        labelRight - Objects.requireNonNull(card.link()).x()),
                "a card " + card.box().w() + " px wide whose foot ends above the steps at " + stepsTop
                        + ", its Step label clear of its page link");
    }

    private static HandbookChapter.Entry entry(HandbookPage.Chapter chapter, Identifier step) {
        return chapter.chapter().directives().stream()
                .filter(directive -> directive.id().equals(step))
                .findFirst()
                .orElseThrow(
                        () -> new IllegalArgumentException("chapter " + chapter.number() + " has no step " + step));
    }

    /** Page {@code index} laid out, with the keys the player has bound now; {@link Laid#NONE} if it does not run on. */
    private Laid layOut(int index) {
        List<String> keys = PartMarks.keys(pages.get(index));
        return switch (pages.get(index)) {
            case HandbookPage.Chapter chapter -> {
                List<RunOn.Part> parts = new ArrayList<>();
                for (int at = 0; at < keys.size(); at++) {
                    Component words = RevisedText.of(
                            printedText(chapter.id(), chapter.parts().get(at)), revision);
                    parts.add(part(
                            keys.get(at),
                            spaced(
                                    inked(words, tuning().inkColor(), textWidth, stamp(index, at)),
                                    tuning().paragraphGap())));
                }
                yield laidChapter(chapter, parts);
            }
            case HandbookPage.Controls controls -> {
                List<SheetFlow.Line> heading = heading(tr("controls.label"), null, mapWidth());
                int room = bottom() - bodyTop(heading);
                List<RunOn.Part> parts = new ArrayList<>();
                for (int at = 0; at < keys.size(); at++) {
                    ControlSheet topic = controls.sheets().get(at);
                    parts.add(new RunOn.Part(
                            controlsLines(topic, stamp(index, at), room),
                            List.of(),
                            topicTitle(
                                    Component.translatable(topic.titleKey())
                                            .append(" ")
                                            .append(tr("continued")),
                                    null)));
                }
                yield laid(heading, parts);
            }
            case HandbookPage.Contract contract -> {
                List<RunOn.Part> parts = new ArrayList<>();
                for (int at = 0; at < keys.size(); at++) {
                    parts.add(part(keys.get(at), contractLines(keys.get(at), stamp(index, at))));
                }
                yield laid(heading(tr("appendix.title"), null, textWidth), parts);
            }
            default -> Laid.NONE;
        };
    }

    /** The NEW a part carries where it stands ({@link PartMarks#isMarked}), or null. */
    private @Nullable Component stamp(int index, int part) {
        return marks.isMarked(index, part) ? PaperDraw.ink(tr("contents.new"), tuning().stampColor()) : null;
    }

    /** The part at {@code key}: its {@code lines}, with its margin note if it has one. */
    private RunOn.Part part(String key, List<SheetFlow.Line> lines) {
        String note = key + ".margin";
        return new RunOn.Part(
                lines,
                marginWidth <= 0 || !Language.getInstance().has(note) ? List.of() : marginLines(note),
                List.of());
    }

    /** {@code lines} as one paragraph with {@code gap} more below it. */
    private static List<SheetFlow.Line> spaced(List<SheetFlow.Line> lines, int gap) {
        List<SheetFlow.Line> spaced = new ArrayList<>(lines);
        SheetFlow.Line last = spaced.removeLast();
        spaced.add(new SheetFlow.Line(last.pitch() + gap, last.draw(), last.opensParagraph()));
        return spaced;
    }

    /**
     * A topic of the controls: its title, then its lines across the whole sheet, since no margin note stands beside
     * them. A topic taller than {@code room}, what a sheet holds, runs on between its lines, its title never alone at
     * the foot of a sheet; any other is one paragraph, so it stays whole.
     */
    private List<SheetFlow.Line> controlsLines(ControlSheet topic, @Nullable Component stamp, int room) {
        int color = tuning().inkColor();
        List<SheetFlow.Line> lines = new ArrayList<>(topicTitle(Component.translatable(topic.titleKey()), stamp));
        for (Component row : HandbookControls.lines(topic, Minecraft.getInstance().options)) {
            if (lines.size() > 1) {
                lines = spaced(lines, tuning().controlsGap());
            }
            for (SheetFlow.Line line : inked(row, color, mapWidth(), null)) {
                boolean opens = line.opensParagraph() && lines.size() > 1;
                lines.add(new SheetFlow.Line(line.pitch(), line.draw(), opens));
            }
        }
        if (SheetFlow.height(lines) <= room) {
            SheetFlow.Line title = lines.getFirst();
            lines = new ArrayList<>(lines.stream()
                    .map(line -> new SheetFlow.Line(line.pitch(), line.draw(), line == title))
                    .toList());
        }
        return spaced(lines, tuning().paragraphGap());
    }

    private List<SheetFlow.Line> topicTitle(Component title, @Nullable Component stamp) {
        return inked(title.copy().withStyle(ChatFormatting.UNDERLINE), tuning().inkColor(), mapWidth(), stamp);
    }

    /** Where the parts of a page start, under the {@code heading} every sheet repeats. */
    private int bodyTop(List<SheetFlow.Line> heading) {
        return paperTop + tuning().topMargin() + SheetFlow.height(heading);
    }

    /** The sheets of page {@code index} if it runs on. */
    private List<RunOn.Sheet> sheets(int index) {
        return runs.get(index).sheets();
    }

    /** {@code parts} cut into the sheets this window holds under {@code heading}. */
    private Laid laid(List<SheetFlow.Line> heading, List<RunOn.Part> parts) {
        return new Laid(heading, RunOn.sheets(parts, area(bodyTop(heading), bodyTop(heading)), -1), null, null);
    }

    /** Where the parts of a page go: from {@code firstTop} on its first sheet, from {@code top} on the others. */
    private RunOn.Area area(int firstTop, int top) {
        return new RunOn.Area(
                firstTop,
                top,
                bottom(),
                font.lineHeight + 1,
                marginBottom(),
                font.lineHeight + 1,
                tuning().paragraphGap());
    }

    /** A chapter: its steps, then its texts, {@code parts}, under them, then its own margin note. */
    private Laid laidChapter(HandbookPage.Chapter chapter, List<RunOn.Part> parts) {
        List<SheetFlow.Line> heading =
                heading(tr("chapter.label", chapter.number()), chapter.chapter().title(), textWidth);
        Steps steps = layOutSteps(chapter);
        int top = bodyTop(heading);
        RunOn.Area area = area(steps.bottom(), top);
        List<RunOn.Sheet> sheets = RunOn.sheets(parts, area, -1);
        String note = marginKey(chapter.id());
        if (chapter.visibility() != HandbookVisibility.FULL
                || !Language.getInstance().has(note)) {
            return new Laid(heading, sheets, steps, null);
        }
        Closing closing = closing(note, sheets.getLast(), sheets.size() == 1 ? steps.bottom() : top);
        if (closing == null && parts.size() > 1) {
            // The last text turns the sheet with the note, so that nobody turns to a sheet with the note alone.
            List<RunOn.Sheet> turned = RunOn.sheets(parts, area, parts.size() - 1);
            closing = closing(note, turned.getLast(), top);
            sheets = closing == null ? sheets : turned;
        }
        if (closing == null) {
            // An only text stays under its steps, and the note has a sheet of its own; none if it does not fit that.
            RunOn.Sheet own = new RunOn.Sheet(List.of(), List.of(), List.of());
            closing = closing(note, own, top);
            sheets = closing == null
                    ? sheets
                    : Stream.concat(sheets.stream(), Stream.of(own)).toList();
        }
        return new Laid(heading, sheets, steps, closing);
    }

    /** A sheet of a page that runs on: its heading, the lines that fall on it, and the margin notes beside them. */
    private void drawRun(GuiGraphicsExtractor graphics, int index, int onSheet) {
        Laid laid = runs.get(index);
        List<SheetFlow.Line> heading = laid.heading();
        RunOn.Sheet shown = laid.sheets().get(onSheet);
        if (laid.steps() == null || onSheet > 0) {
            SheetFlow.draw(graphics, heading, paperTop + tuning().topMargin());
        }
        SheetFlow.draw(graphics, shown.continued(), bodyTop(heading));
        shown.lines().forEach(line -> line.line().draw().at(graphics, line.y()));
        shown.notes()
                .forEach(note -> drawMargin(
                        graphics,
                        note.lines(),
                        note.y(),
                        note.y() + note.lines().size() * (font.lineHeight + 1)));
        Closing closing = laid.closing();
        if (closing == null || onSheet < laid.sheets().size() - 1) {
            return;
        }
        if (closing.inMargin()) {
            drawMargin(
                    graphics,
                    closing.lines(),
                    closing.y(),
                    closing.y() + closing.lines().size() * (font.lineHeight + 1));
        } else {
            int y = closing.y();
            for (FormattedCharSequence line : closing.lines()) {
                graphics.text(
                        font,
                        line,
                        closing.right() - font.width(line),
                        y,
                        Colors.opaque(tuning().marginInkColor()),
                        false);
                y += font.lineHeight + 1;
            }
        }
    }

    /**
     * A page's heading as lines, laid out once both to draw it and to find where the text under it starts:
     * {@code label} in faint ink, then {@code title} in ink if there is one, then a rule {@code width} wide.
     */
    private List<SheetFlow.Line> heading(Component label, @Nullable Component title, int width) {
        List<SheetFlow.Line> lines = new ArrayList<>(inked(label, tuning().faintInkColor(), width, null));
        if (title != null) {
            SheetFlow.Line last = lines.removeLast();
            lines.add(new SheetFlow.Line(last.pitch() + QuestMapTuning.current().headingGap(), last.draw()));
            lines.addAll(inked(title, tuning().inkColor(), width, null));
        }
        lines.add(new SheetFlow.Line(ruleHeight(), (graphics, y) -> inkRule(graphics, y + 1, width)));
        return lines;
    }

    /** From the line above an ink rule to the text under it, less that line's own pitch. */
    private int ruleHeight() {
        return tuning().paragraphGap() + 2;
    }

    private void inkRule(GuiGraphicsExtractor graphics, int y, int width) {
        graphics.fill(textLeft, y, textLeft + width, y + 1, Colors.opaque(tuning().inkColor()));
    }

    /** {@code text} in {@code color} ink, one paragraph {@code width} wide, a line each, after {@code stamp} if any. */
    private List<SheetFlow.Line> inked(Component text, int color, int width, @Nullable Component stamp) {
        Component ink = PaperDraw.ink(text, color);
        List<FormattedCharSequence> split = font.split(
                stamp == null
                        ? ink
                        : Component.empty().append(stamp).append(" ").append(ink),
                width);
        List<SheetFlow.Line> lines = new ArrayList<>();
        for (FormattedCharSequence line : split) {
            lines.add(new SheetFlow.Line(
                    font.lineHeight + 1,
                    (graphics, y) -> graphics.text(font, line, textLeft, y, Colors.opaque(color), false),
                    lines.isEmpty()));
        }
        return lines.isEmpty() ? blank() : lines;
    }

    /** An empty line, so that a text or clauses translated to nothing still make a part. */
    private List<SheetFlow.Line> blank() {
        return List.of(new SheetFlow.Line(font.lineHeight + 1, (graphics, y) -> {}, true));
    }

    private void drawSteps(
            GuiGraphicsExtractor graphics,
            HandbookPage.Chapter chapter,
            int hoveredStep,
            QuestMap.@Nullable CardItem hoveredItem) {
        if (chapter.visibility() == HandbookVisibility.CLASSIFIED) {
            drawClassified(graphics, chapter, stepsOf(chapter));
        } else {
            drawMap(graphics, chapter, hoveredStep, hoveredItem);
        }
    }

    /**
     * What stands in a classified chapter's place: its label, over a text of it its title too, redaction bars for its
     * steps, and why.
     */
    private void drawClassified(GuiGraphicsExtractor graphics, HandbookPage.Chapter chapter, Steps steps) {
        SheetFlow.draw(graphics, classifiedHeading(chapter), paperTop + tuning().topMargin());
        int barsTop = steps.headingBottom() + 4;
        for (int bar = 0; bar < steps.bars(); bar++) {
            PaperDraw.redaction(
                    graphics,
                    textLeft,
                    barsTop + bar * (font.lineHeight + 4),
                    textWidth * (9 - (chapter.number() + bar) % 3) / 10,
                    font.lineHeight);
        }
        int noteY = classifiedNoteTop(steps.headingBottom(), steps.bars());
        int noteEnd = PaperDraw.wrapped(
                graphics, font, tr("chapter.classified"), textLeft, noteY, textWidth, tuning().inkColor());
        if (!chapter.parts().isEmpty()) {
            // Its texts stand under the note, so the stamp goes over the bars, and a rule ends the note.
            inkRule(graphics, noteEnd + 1, textWidth);
            if (steps.bars() > 0) {
                PaperDraw.stamp(
                        graphics,
                        font,
                        tr("chapter.stamp.classified"),
                        centerX(),
                        (barsTop + noteY) / 2,
                        QuestMapTuning.current().classifiedStampDegrees(),
                        tuning().stampColor());
            }
            return;
        }
        int stampY = bottom() - 28;
        // The stamp's frame stands 3 px above its lettering; with no room under the note it is left out.
        if (stampY - 3 >= noteEnd) {
            PaperDraw.stamp(
                    graphics, font, tr("chapter.stamp.classified"), centerX(), stampY, -12, tuning().stampColor());
        }
    }

    private List<SheetFlow.Line> classifiedHeading(HandbookPage.Chapter chapter) {
        List<SheetFlow.Line> lines = new ArrayList<>(
                inked(tr("chapter.label", chapter.number()), tuning().faintInkColor(), textWidth, null));
        if (!chapter.parts().isEmpty()) {
            lines = spaced(lines, QuestMapTuning.current().headingGap());
            lines.addAll(inked(chapter.chapter().title(), tuning().inkColor(), textWidth, null));
        }
        return lines;
    }

    private int classifiedNoteTop(int headingBottom, int bars) {
        return headingBottom + bars * (font.lineHeight + 4) + 10;
    }

    /**
     * A chapter's steps as this window lays them out, the same whatever texts are bound: the y its title ends at, the
     * y its texts start at, and either its quest map with the frame it hangs in, or, for a classified chapter, how
     * many redaction {@code bars} stand for it.
     */
    private record Steps(
            int headingBottom, int bottom, @Nullable MapFrame frame, QuestMap.@Nullable Layout map, int bars) {}

    private Steps layOutSteps(HandbookPage.Chapter chapter) {
        if (chapter.visibility() == HandbookVisibility.CLASSIFIED) {
            int headingBottom = bodyTop(classifiedHeading(chapter));
            int noteHeight = font.split(tr("chapter.classified"), textWidth).size() * (font.lineHeight + 1);
            // A short sheet gives up redaction bars before the note runs under Back and Next.
            int bars = Mth.clamp((bottom() - headingBottom - 10 - noteHeight) / (font.lineHeight + 4), 0, 3);
            int bottom = classifiedNoteTop(headingBottom, bars) + noteHeight + ruleHeight();
            return new Steps(headingBottom, bottom, null, null, bars);
        }
        QuestMapTuning q = QuestMapTuning.current();
        int width = headingWidth(chapter);
        int titleEnd = paperTop
                + tuning().topMargin()
                + PaperDraw.wrappedHeight(font, tr("chapter.label", chapter.number()), width)
                + q.headingGap()
                + PaperDraw.wrappedHeight(font, chapter.chapter().title(), width);
        // The rule under the title is below every card of the chapter, so picking another step moves nothing.
        int headingBottom = Math.max(titleEnd, tallestCardBottom(chapter));
        int top = headingBottom + q.ruleGap();
        QuestMap.Rect clip = new QuestMap.Rect(
                paperLeft + tuning().bindingWidth(), top, paperWidth - tuning().bindingWidth() - 1, bottom() - top);
        QuestMap.Layout map =
                QuestMap.layout(font, mapWidth(), clip.h() - q.mapPad(), QuestMap.model(chapters, chapter.number()));
        MapFrame frame = new MapFrame(clip, textLeft, top + q.mapPad());
        int bottom = frame.originY() + map.height() + q.loopPadBottom() + tuning().paragraphGap();
        return new Steps(headingBottom, bottom, frame, map, 0);
    }

    /**
     * How far down the tallest index card of {@code chapter} reaches, its shadow included. Read with every item in
     * hand, so that what the player picks up does not count.
     */
    private int tallestCardBottom(HandbookPage.Chapter chapter) {
        if (chapter.visibility() != HandbookVisibility.FULL) {
            return 0;
        }
        int bottom = chapter.chapter().directives().stream()
                .mapToInt(step -> indexCard(chapter, step, null, true).box().bottom())
                .max()
                .orElse(0);
        return bottom + tuning().shadowOffset();
    }

    private Steps stepsOf(HandbookPage.Chapter chapter) {
        return Objects.requireNonNull(
                runs.get(firstPageOf(chapter)).steps(), "a chapter's steps are laid out in init(), which has not run");
    }

    /**
     * Where a chapter's own note, at {@code key}, goes on its {@code last} sheet, whose texts start at {@code top}:
     * behind the last text and the margin notes, or, where the sheet is too full, behind the last text beside them, or
     * under them in the margin. Null when neither has room for it.
     */
    private @Nullable Closing closing(String key, RunOn.Sheet last, int top) {
        int pitch = font.lineHeight + 1;
        int notesEnd = last.notes().stream()
                .mapToInt(note -> note.y() + note.lines().size() * pitch + tuning().paragraphGap())
                .max()
                .orElse(top);
        int textEnd = last.lines().isEmpty()
                ? top
                : last.lines().getLast().y() + last.lines().getLast().line().pitch();
        QuestMapTuning q = QuestMapTuning.current();
        Component note = PaperDraw.ink(Component.translatable(key), tuning().marginInkColor());
        List<FormattedCharSequence> under = font.split(note, q.noteWidth());
        int y = Math.max(textEnd, notesEnd);
        if (y + under.size() * pitch <= bottom()) {
            return new Closing(under, y, textLeft + mapWidth() - q.noteInset(), false);
        }
        List<FormattedCharSequence> column = font.split(note, Math.min(q.noteWidth(), textWidth));
        if (textEnd + column.size() * pitch <= bottom()) {
            return new Closing(column, textEnd, textLeft + textWidth, false);
        }
        List<FormattedCharSequence> beside = marginWidth <= 0 ? List.of() : marginLines(key);
        return !beside.isEmpty() && notesEnd + beside.size() * pitch <= marginBottom()
                ? new Closing(beside, notesEnd, 0, true)
                : null;
    }

    /** The map's mouse-facing geometry: the view the flowchart is clipped to, and the corner it grows from. */
    private record MapFrame(QuestMap.Rect clip, int originX, int originY) {}

    private int mapWidth() {
        return paperLeft + paperWidth - tuning().padding() - textLeft;
    }

    /** The width a chapter's label and title wrap to: short of the index card when the card is up. */
    private int headingWidth(HandbookPage.Chapter chapter) {
        if (chapter.visibility() != HandbookVisibility.FULL) {
            return mapWidth();
        }
        QuestMapTuning q = QuestMapTuning.current();
        return Math.max(q.headingMinWidth(), cardLeft() - q.headingCardGap() - textLeft);
    }

    private int cardLeft() {
        return QuestMap.cardLeft(paperLeft + paperWidth);
    }

    private MapFrame mapFrame(HandbookPage.Chapter chapter) {
        return Objects.requireNonNull(stepsOf(chapter).frame(), "a classified chapter has no map");
    }

    private QuestMap.Layout mapLayout(HandbookPage.Chapter chapter) {
        return Objects.requireNonNull(stepsOf(chapter).map(), "a classified chapter has no map");
    }

    private int heldItems(Item item) {
        return minecraft != null && minecraft.player != null
                ? minecraft.player.getInventory().countItem(item)
                : 0;
    }

    /** The link of the card of {@code step}, null when it has none ({@link #textLinks}). */
    private @Nullable String seePageLink(HandbookChapter.Entry step) {
        TextLink link = links.get(step.id());
        return link == null ? null : link.label();
    }

    private static String pageLink(int number) {
        return I18n.get("deepcharter.handbook.quest.see_page", number);
    }

    /**
     * The link of each step's card, by step: to the sheet its own text starts on. None for a step that has no text in
     * the book, or whose text stands under the steps themselves.
     */
    private Map<Identifier, TextLink> textLinks() {
        Map<Identifier, TextLink> found = new HashMap<>();
        for (HandbookPage.Chapter chapter : chapters.values()) {
            for (HandbookChapter.Entry step : chapter.chapter().directives()) {
                int page = firstPageOf(chapter);
                int onSheet = ownTextSheet(chapter, step);
                if (onSheet > 0) {
                    found.put(step.id(), new TextLink(onSheet, pageLink(sheetNumber(page, onSheet))));
                }
            }
        }
        return found;
    }

    /** The sheet of {@code chapter}, from 0, that the text {@code step} binds starts on; 0 too when it binds none. */
    private int ownTextSheet(HandbookPage.Chapter chapter, HandbookChapter.Entry step) {
        for (int at = 0; at < chapter.parts().size(); at++) {
            int text = chapter.parts().get(at) - 1;
            if (text < chapter.chapter().pages().size()
                    && chapter.chapter().pages().get(text).equals(step.id())) {
                return RunOn.sheetOf(sheets(firstPageOf(chapter)), at, 0);
            }
        }
        return 0;
    }

    private HandbookChapter.Entry shownStep(HandbookPage.Chapter chapter) {
        return QuestMap.shown(chapter, memory.picked(chapter.number()));
    }

    private QuestMap.Card indexCard(HandbookPage.Chapter chapter) {
        HandbookChapter.Entry step = shownStep(chapter);
        return indexCard(chapter, step, seePageLink(step), isDone(chapter, step));
    }

    private QuestMap.Card indexCard(
            HandbookPage.Chapter chapter, HandbookChapter.Entry step, @Nullable String link, boolean done) {
        return QuestMap.card(
                font,
                step,
                chapter.chapter().directives().indexOf(step) + 1,
                paperLeft + paperWidth,
                paperTop,
                link,
                done,
                this::heldItems);
    }

    private static boolean isDone(HandbookPage.Chapter chapter, HandbookChapter.Entry step) {
        return chapter.completed().contains(step.id());
    }

    // test-seam: where the index card of a chapter's picked step draws the icon of {@code item}, which the client test
    // clicks to see the click open the item's recipes; null when the card has no such item
    public @Nullable Rect indexCardItemBox(int chapterNumber, Item item) {
        HandbookPage.Chapter chapter = Objects.requireNonNull(
                chapters.get(chapterNumber), () -> "chapter " + chapterNumber + " has no chapter page");
        for (QuestMap.CardItem shown : indexCard(chapter).items()) {
            if (shown.items().contains(item)) {
                return new Rect(
                        shown.box().x(),
                        shown.box().y(),
                        shown.box().w(),
                        shown.box().h());
            }
        }
        return null;
    }

    // test-seam: the box of the index card of a chapter's picked step, which the layout test holds every item's hit
    // box inside
    public Rect indexCardBox(int chapterNumber) {
        return rect(indexCard(chapterPage(chapterNumber)).box());
    }

    // test-seam: the hit box of each item of the index card of a chapter's picked step, in order, which no drawn text
    // shows; the layout test holds them inside the card and clear of each other
    public List<Rect> indexCardItemHits(int chapterNumber) {
        return indexCard(chapterPage(chapterNumber)).items().stream()
                .map(item -> rect(item.hit()))
                .toList();
    }

    private HandbookPage.Chapter chapterPage(int chapterNumber) {
        return Objects.requireNonNull(
                chapters.get(chapterNumber), () -> "chapter " + chapterNumber + " has no chapter page");
    }

    private static Rect rect(QuestMap.Rect box) {
        return new Rect(box.x(), box.y(), box.w(), box.h());
    }

    // test-seam: the number the first impression rests on, which no drawn text shows: how many pixels of the sheet a
    // chapter's map leaves unused (negative when it would overflow). The fits test holds it at 0 or more for every
    // shipped chapter
    public int mapSpareHeight(int chapterNumber) {
        HandbookPage.Chapter chapter = Objects.requireNonNull(
                chapters.get(chapterNumber), () -> "chapter " + chapterNumber + " has no chapter page");
        return mapFrame(chapter).clip().h()
                - QuestMapTuning.current().mapPad()
                - mapLayout(chapter).height();
    }

    private int firstPageOf(HandbookPage.Chapter chapter) {
        return Objects.requireNonNull(
                chapterPages.get(chapter.number()),
                () -> "chapter " + chapter.number() + " has no page in the handbook");
    }

    /** Whether a click on a step of {@code chapter}'s map picks it: only a chapter in full has steps to pick. */
    private static boolean pickable(HandbookPage.Chapter chapter) {
        return chapter.visibility() == HandbookVisibility.FULL;
    }

    /**
     * The step of {@code chapter}'s map under screen point ({@code x}, {@code y}), the one a click there picks; -1 off
     * the steps, under the index card, or on a map that is not {@link #pickable}.
     */
    private int stepUnder(HandbookPage.Chapter chapter, double x, double y) {
        if (!pickable(chapter) || indexCard(chapter).box().contains(x, y)) {
            return -1;
        }
        MapFrame frame = mapFrame(chapter);
        return frame.clip().contains(x, y) ? mapLayout(chapter).stepAt(x - frame.originX(), y - frame.originY()) : -1;
    }

    /**
     * The item of {@code chapter}'s index card under screen point ({@code x}, {@code y}); null off the items, or when
     * the chapter is not in full and so has no card.
     */
    private QuestMap.@Nullable CardItem cardItemAt(HandbookPage.Chapter chapter, double x, double y) {
        return chapter.visibility() == HandbookVisibility.FULL
                ? indexCard(chapter).itemAt(x, y)
                : null;
    }

    /**
     * The item of {@code chapter}'s index card whose recipe a click at screen point ({@code x}, {@code y}) opens; null
     * off the items, or when the window has no room for the catalogue.
     */
    private QuestMap.@Nullable CardItem cardItemUnder(HandbookPage.Chapter chapter, double x, double y) {
        return CatalogueScreens.canOpen() ? cardItemAt(chapter, x, y) : null;
    }

    /**
     * A chapter's heading, then its quest map with step {@code hoveredStep} under the mouse, then the index card of
     * the step the player has picked, with its item {@code hoveredItem} under the mouse.
     */
    private void drawMap(
            GuiGraphicsExtractor graphics,
            HandbookPage.Chapter chapter,
            int hoveredStep,
            QuestMap.@Nullable CardItem hoveredItem) {
        boolean full = chapter.visibility() == HandbookVisibility.FULL;
        MapFrame frame = mapFrame(chapter);
        int headingBottom = stepsOf(chapter).headingBottom();
        int y = PaperDraw.wrapped(
                graphics,
                font,
                tr("chapter.label", chapter.number()),
                textLeft,
                paperTop + tuning().topMargin(),
                headingWidth(chapter),
                tuning().faintInkColor());
        PaperDraw.wrapped(
                graphics,
                font,
                chapter.chapter().title(),
                textLeft,
                y + QuestMapTuning.current().headingGap(),
                headingWidth(chapter),
                tuning().inkColor());
        graphics.fill(
                textLeft,
                headingBottom + 1,
                textLeft + mapWidth(),
                headingBottom + 2,
                Colors.opaque(tuning().inkColor()));
        QuestMap.Model model = QuestMap.model(chapters, chapter.number());
        QuestMap.Layout layout = mapLayout(chapter);
        QuestMap.drawChart(
                graphics,
                font,
                model,
                layout,
                frame.originX(),
                frame.originY(),
                frame.clip(),
                tr("chapter.stamp.classified"),
                pickable(chapter),
                hoveredStep);
        if (chapter.visibility() == HandbookVisibility.PREVIEW) {
            headingStamp(
                    graphics,
                    chapter,
                    tr("chapter.stamp.coming"),
                    QuestMapTuning.current().headingStampDegrees());
        } else if (chapter.isComplete()) {
            headingStamp(
                    graphics,
                    chapter,
                    tr("chapter.stamp.complete"),
                    -QuestMapTuning.current().headingStampDegrees());
        }
        if (full) {
            HandbookChapter.Entry step = shownStep(chapter);
            String link = seePageLink(step);
            QuestMap.Card card = indexCard(chapter, step, link, isDone(chapter, step));
            // lang-fit: index_card
            QuestMap.drawCard(
                    graphics,
                    font,
                    card,
                    step,
                    tr("quest.step", card.stepNumber()),
                    link,
                    cycleTicks,
                    CatalogueScreens.canOpen(),
                    hoveredItem);
        }
    }

    /**
     * The stamp of a chapter's first sheet, on the line of its label, clear of the label, the title and the index card.
     * Left out where that line has no room for it: the steps' own boxes say the same.
     */
    private void headingStamp(
            GuiGraphicsExtractor graphics, HandbookPage.Chapter chapter, Component stamp, int degrees) {
        int left = textLeft + font.width(PaperDraw.ink(tr("chapter.label", chapter.number()), 0));
        int right = textLeft + headingWidth(chapter);
        if (right - left < PaperDraw.stampWidth(font, stamp)) {
            return;
        }
        PaperDraw.stamp(
                graphics,
                font,
                stamp,
                (left + right) / 2,
                paperTop + tuning().topMargin() + QuestMapTuning.current().stampTop(),
                degrees,
                tuning().stampColor());
    }

    /** The pencil sheet: its heading and rule, then a row for each path on it. The page is fixed: nothing on it drags or zooms. */
    private void drawPencil(GuiGraphicsExtractor graphics, HandbookPage.Pencil pencil) {
        int y = PaperDraw.wrapped(
                graphics,
                font,
                tr("pencil.label"),
                textLeft,
                paperTop + tuning().topMargin(),
                mapWidth(),
                tuning().faintInkColor());
        y = PaperDraw.wrapped(
                graphics,
                font,
                tr("pencil.title"),
                textLeft,
                y + QuestMapTuning.current().headingGap(),
                mapWidth(),
                tuning().inkColor());
        // as drawMap's rule: across the whole sheet the rows are drawn on
        graphics.fill(textLeft, y + 1, textLeft + mapWidth(), y + 2, Colors.opaque(tuning().inkColor()));
        PencilSheet.draw(graphics, font, pencilLayout(pencil, y + tuning().paragraphGap() + 2));
    }

    private PencilSheet.Layout pencilLayout(HandbookPage.Pencil pencil, int top) {
        return PencilSheet.layout(pencil.entries(), textLeft, top, mapWidth(), bottom(), font.lineHeight);
    }

    private void drawAppendix(GuiGraphicsExtractor graphics) {
        int y = PaperDraw.centered(
                        graphics,
                        font,
                        tr("appendix.heading"),
                        centerX(),
                        paperTop + tuning().topMargin(),
                        1.25f,
                        tuning().inkColor())
                + tuning().paragraphGap();
        PaperDraw.wrapped(graphics, font, tr("appendix.restricted"), textLeft, y, textWidth, tuning().inkColor());
        margin(graphics, "deepcharter.handbook.appendix.margin");
        PaperDraw.stamp(graphics, font, tr("appendix.stamp"), centerX(), bottom() - 28, -9, tuning().stampColor());
    }

    /**
     * The lines of the clauses at {@code key} of Appendix A, after {@code stamp} if any: one clause a paragraph, a
     * paragraph gap after each, with a black bar over each redacted word.
     */
    private List<SheetFlow.Line> contractLines(String key, @Nullable Component stamp) {
        int color = tuning().inkColor();
        List<SheetFlow.Line> lines = new ArrayList<>();
        for (String clause : I18n.get(RevisedText.key(key, revision)).lines().toList()) {
            List<List<PaperDraw.Piece>> rows =
                    PaperDraw.redactedLines(font, clause, textWidth, color, lines.isEmpty() ? stamp : null);
            for (int row = 0; row < rows.size(); row++) {
                List<PaperDraw.Piece> pieces = rows.get(row);
                // A bar stands a pixel above and below the letters, so only a line with one needs the room.
                int pitch = pieces.stream().anyMatch(PaperDraw.Bar.class::isInstance)
                        ? PaperDraw.redactedPitch(font)
                        : font.lineHeight + 1;
                int gap = row == rows.size() - 1 ? tuning().paragraphGap() : 0;
                lines.add(new SheetFlow.Line(
                        pitch + gap,
                        (graphics, y) -> PaperDraw.redactedLine(graphics, font, pieces, textLeft, y, color),
                        row == 0));
            }
        }
        return lines.isEmpty() ? blank() : lines;
    }

    /**
     * Splits each page that runs on into the sheets this window holds, and opens the sheet with the line the book was
     * left at: a resize, or a part bound since, does not move the reader. A resource reload comes here too, since the
     * game initialises the open screen again after one.
     */
    private void layOutSheets() {
        runs = IntStream.range(0, pages.size()).mapToObj(this::layOut).toList();
        links = textLinks();
        int part = PartMarks.keys(pages.get(page)).indexOf(memory.part());
        sheet = part >= 0 ? RunOn.sheetOf(sheets(page), part, memory.line()) : Mth.clamp(sheet, 0, sheetsOf(page) - 1);
        previousSheet = Mth.clamp(previousSheet, 0, sheetsOf(previousPage) - 1);
    }

    private int sheetsOf(int index) {
        if (pages.get(index) instanceof HandbookPage.Contents contents) {
            return Math.ceilDiv(contentsPages(contents).size(), contentsPerSheet());
        }
        return Math.max(1, sheets(index).size());
    }

    /**
     * What the page counter shows for sheet {@code onSheet} of page {@code index}: how many sheets come before it, plus
     * one.
     */
    private int sheetNumber(int index, int onSheet) {
        int number = onSheet + 1;
        for (int before = 0; before < index; before++) {
            number += sheetsOf(before);
        }
        return number;
    }

    private int sheetTotal() {
        return sheetNumber(pages.size() - 1, sheetsOf(pages.size() - 1) - 1);
    }

    private void drawNotes(GuiGraphicsExtractor graphics) {
        if (openNote != null) {
            drawNote(graphics, note(openNote));
            return;
        }
        int y = PaperDraw.centered(
                        graphics,
                        font,
                        tr("notes.heading"),
                        centerX(),
                        paperTop + tuning().topMargin(),
                        1.25f,
                        tuning().inkColor())
                + tuning().paragraphGap();
        if (notes.isEmpty()) {
            y = PaperDraw.centered(
                            graphics,
                            font,
                            tr("notes.empty"),
                            centerX(),
                            y + tuning().paragraphGap() * 3,
                            1,
                            tuning().inkColor())
                    + 2;
            PaperDraw.wrapped(graphics, font, tr("notes.hint"), textLeft, y, textWidth, tuning().faintInkColor());
            return;
        }
        for (NoteRow row : noteRows()) {
            HandbookNote note = note(row.note());
            boolean unread = noteUnread(note.id());
            int color = unread ? tuning().inkColor() : tuning().faintInkColor();
            Component status = unread ? tr("notes.new") : null;
            // lang-fit: note_row
            String line = noteRow(label(note), note.title(), status).line();
            graphics.text(
                    font,
                    PaperDraw.ink(Component.literal(line), color),
                    textLeft,
                    row.top() + 1,
                    Colors.opaque(color),
                    false);
            if (status != null) {
                graphics.text(
                        font,
                        PaperDraw.ink(status, tuning().stampColor()),
                        textLeft + textWidth - stampWidth(status) + STAMP_GAP,
                        row.top() + 1,
                        Colors.opaque(tuning().stampColor()),
                        false);
            }
        }
    }

    private void drawNote(GuiGraphicsExtractor graphics, HandbookNote note) {
        List<Integer> starts = noteStarts(note);
        int y = paperTop + tuning().topMargin();
        if (notePage == 0) {
            y = SheetFlow.draw(graphics, noteHeading(note), y);
        }
        SheetFlow.draw(graphics, SheetFlow.sheet(noteBody(note), starts, notePage), y);
        if (starts.size() > 1) {
            Buttons built = widgets();
            PaperDraw.centered(
                    graphics,
                    font,
                    Component.translatable("deepcharter.handbook.screen.page", notePage + 1, starts.size()),
                    (built.next().getX() + built.noteBack().getRight()) / 2,
                    built.noteBack().getY() + 3,
                    1,
                    tuning().faintInkColor());
        }
    }

    private List<SheetFlow.Line> noteHeading(HandbookNote note) {
        return heading(tr("notes.label", label(note)), note.title(), textWidth);
    }

    private List<SheetFlow.Line> noteBody(HandbookNote note) {
        return inked(note.text(), tuning().marginInkColor(), textWidth, null);
    }

    /**
     * The first line of each sheet of a Note. Its label and title head the first sheet only: a Note is a loose paper
     * read on its own, under its own sheet counter, not a page of the book.
     */
    private List<Integer> noteStarts(HandbookNote note) {
        int top = paperTop + tuning().topMargin();
        return SheetFlow.starts(
                noteBody(note), top + SheetFlow.height(noteHeading(note)), top, bottom(), font.lineHeight + 1);
    }

    /** How many sheets a Note takes, so that none of its text runs past the buttons. */
    private int notePages(HandbookNote note) {
        return noteStarts(note).size();
    }

    /** A previous miner's note in pencil, in the margin column, if the sheet has one and the language file has a note for it. */
    private void margin(GuiGraphicsExtractor graphics, String key) {
        if (marginWidth <= 0 || !Language.getInstance().has(key)) {
            return;
        }
        drawMargin(graphics, marginLines(key), marginTop(), marginBottom());
    }

    private List<FormattedCharSequence> marginLines(String key) {
        Component note = Component.translatable(RevisedText.key(key, revision));
        return font.split(PaperDraw.ink(note, tuning().marginInkColor()), marginLineWidth());
    }

    /** The lines of a margin note from {@code y} down, beside a pencil rule that ends at {@code ruleEnd}. */
    private void drawMargin(GuiGraphicsExtractor graphics, List<FormattedCharSequence> lines, int y, int ruleEnd) {
        graphics.fill(
                marginLeft - 2,
                y - 2,
                marginLeft - 1,
                ruleEnd,
                Colors.withAlpha(tuning().marginInkColor(), tuning().marginRuleAlpha()));
        int lineY = y;
        // lang-fit: margin_note
        for (FormattedCharSequence line : lines) {
            graphics.text(font, line, marginLeft + 2, lineY, Colors.opaque(tuning().marginInkColor()), false);
            lineY += font.lineHeight + 1;
        }
    }

    /** Where a margin note's first line is drawn. */
    private int marginTop() {
        return paperTop + tuning().contentTop() * 2;
    }

    /** Where the margin column's rule ends, above Back and Next: a note's last line ends above it. */
    private int marginBottom() {
        return paperTop + paperHeight - tuning().buttonHeight() - 14;
    }

    private int marginLineWidth() {
        return marginWidth - 4;
    }
}
