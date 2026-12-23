package io.github.pkeppeler.deepcharter.client.records;

import io.github.pkeppeler.deepcharter.client.charter.AccountText;
import io.github.pkeppeler.deepcharter.client.sound.TypewriterSound;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.ScrollList;
import io.github.pkeppeler.deepcharter.client.ui.Typewriter;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.records.RecordsTerminal;
import io.github.pkeppeler.deepcharter.records.RecordsView;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/**
 * The records board (SPEC section 4): one entry per charter, in the order they were founded, with no score and no rank.
 * A count that began after a charter did is marked, and the foot of the board says from when.
 */
public final class RecordsScreen extends CrtScreen implements TerminalViewScreen {
    private static final int MARGIN = 24;
    private static final int BUTTON_HEIGHT = 20;
    private static final int CLOSE_WIDTH = 60;
    private static final int GAP = 6;
    private static final int ENTRY_LINES = 3;
    private static final int ENTRY_GAP = 5;

    private TerminalView view;
    private boolean opened;
    /** The foot, wrapped once by each layout. */
    private List<String> foot = List.of();
    /** The debt line the foot was wrapped with. */
    private Optional<String> builtDebt = Optional.empty();

    private final Typewriter typewriter;
    private final ScrollList list = new ScrollList(
            "screen.deepcharter.records.scroll", () -> entries().size(), this::entriesShown, this::rebuildWidgets);

    public RecordsScreen(TerminalView view) {
        super(Component.translatable(RecordsTerminal.TYPE.block().getDescriptionId()));
        this.view = view;
        this.typewriter = typewriter(Component.empty(), new TypewriterSound());
    }

    @Override
    public boolean accepts(TerminalView other) {
        return view.pos().equals(other.pos()) && view.type().equals(other.type());
    }

    @Override
    public void update(TerminalView newer) {
        view = newer;
        rebuildWidgets();
    }

    /** The board types nothing out: it is there to be read. */
    @Override
    public Typewriter typewriter() {
        return typewriter;
    }

    private List<RecordsView.Entry> entries() {
        return view.feature(RecordsView.class).map(RecordsView::entries).orElse(List.of());
    }

    private boolean anyLate() {
        return entries().stream().anyMatch(RecordsView.Entry::late);
    }

    private int listTop() {
        return contentTop(MARGIN) + font.lineHeight + 12;
    }

    /** The foot: what a mark means, and, under a list that needs no scrolling, the Company's word. */
    private List<String> footnote() {
        int room = contentWidth(MARGIN);
        List<String> lines = new ArrayList<>();
        // As on every terminal, a reader in debt is told so (#2196).
        debtLine().ifPresent(debt -> lines.addAll(CrtText.wrap(font, debt, room)));
        if (anyLate()) {
            lines.addAll(CrtText.wrap(font, text("since"), room));
        }
        if (!entries().isEmpty() && entries().size() <= entriesAbove(lines.size() + 1)) {
            lines.addAll(CrtText.wrap(font, text("company"), room));
        }
        return lines;
    }

    /** How many entries fit over a foot of {@code footLines} lines. */
    private int entriesAbove(int footLines) {
        int top = closeTop() - GAP - footLines * font.lineHeight;
        return Math.max(1, (top - GAP - listTop() + ENTRY_GAP) / entryPitch());
    }

    private static Optional<String> debtLine() {
        return AccountText.debtLine().map(Component::getString);
    }

    /** A crewmate's sale pays the debt down with no new view, so the foot is rebuilt when the line would differ. */
    @Override
    public void tick() {
        super.tick();
        if (!debtLine().equals(builtDebt)) {
            rebuildWidgets();
        }
    }

    private int closeTop() {
        return contentBottom(MARGIN) - BUTTON_HEIGHT;
    }

    private int footnoteTop() {
        return closeTop() - GAP - foot.size() * font.lineHeight;
    }

    private int entryPitch() {
        return ENTRY_LINES * font.lineHeight + ENTRY_GAP;
    }

    private int entriesShown() {
        return entriesAbove(foot.size());
    }

    /** The bottom of the last entry's row. */
    private int listBottom() {
        return listTop() + entriesShown() * entryPitch() - ENTRY_GAP;
    }

    /**
     * Whether every line of every entry fits beside the bar, the list clears the foot and the foot clears CLOSE, with
     * at least one entry on screen.
     */
    // test-seam: RecordsClientTest checks the board at each window size
    public boolean layoutFits() {
        int room = contentWidth(MARGIN) - CrtTuning.current().scrollBarWidth() - GAP;
        boolean wide = entries().stream()
                .flatMap(entry -> lines(entry).stream())
                .allMatch(line -> CrtText.width(font, line) <= room);
        return wide && listBottom() <= footnoteTop();
    }

    @Override
    protected void layout() {
        builtDebt = debtLine();
        foot = footnote();
        // The reader's own charter is on screen when the board opens.
        if (!opened) {
            opened = true;
            for (int i = 0; i < entries().size(); i++) {
                if (entries().get(i).own()) {
                    list.openAt(i);
                }
            }
        }
        list.beginLayout();
        list.placeBar(contentRight(MARGIN) - CrtTuning.current().scrollBarWidth(), listTop(), listBottom());
        addRenderableWidget(new CrtButton(
                contentLeft(MARGIN),
                closeTop(),
                CLOSE_WIDTH,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.terminal.close"),
                button -> onClose()));
    }

    /** The lines of the entries on screen, top to bottom, as they are drawn. */
    // test-seam: RecordsClientTest reads what the board shows
    public List<String> shownLines() {
        List<String> lines = new ArrayList<>();
        entries().stream().skip(list.first()).limit(entriesShown()).forEach(entry -> lines.addAll(lines(entry)));
        return lines;
    }

    /** The foot of the board, wrapped as drawn; empty when every count is whole. */
    // test-seam: RecordsClientTest reads what the board shows
    public List<String> footLines() {
        return foot;
    }

    private static List<String> lines(RecordsView.Entry entry) {
        String mark = entry.late() ? "*" : "";
        String upper = entry.name().toUpperCase(Locale.ROOT);
        String name = entry.own() ? text("own", upper) : upper;
        return List.of(
                entry.dormant() ? text("dormant", name) : name,
                text(
                        "depth_and_haul",
                        entry.deepest(),
                        figure(
                                entry.hauled()
                                        .map(dollars -> Component.translatable(
                                                        "screen.deepcharter.records.hauled", Money.format(dollars))
                                                .getString()),
                                mark)),
                text(
                        "counts",
                        figure(entry.salvaged(), mark),
                        figure(entry.orders(), ""),
                        figure(entry.outposts(), "")));
    }

    /** A count with its mark, or "--" for one the saved data cannot say. */
    private static String figure(Optional<?> count, String mark) {
        return count.map(value -> value + mark).orElseGet(() -> text("unknown"));
    }

    private static String text(String key, Object... args) {
        return Component.translatable("screen.deepcharter.records." + key, args).getString();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        CrtTuning tuning = CrtTuning.current();
        int left = contentLeft(MARGIN);
        CrtDraw.header(
                graphics,
                font,
                title.getString().toUpperCase(Locale.ROOT),
                left,
                contentTop(MARGIN),
                contentRight(MARGIN));
        int y = listTop();
        if (entries().isEmpty()) {
            CrtDraw.glowText(graphics, font, text("empty"), left, y, tuning.phosphorColor());
        }
        List<String> shown = shownLines();
        for (int line = 0; line < shown.size(); line++) {
            CrtDraw.glowText(
                    graphics,
                    font,
                    shown.get(line),
                    left,
                    y + line / ENTRY_LINES * entryPitch() + line % ENTRY_LINES * font.lineHeight,
                    tuning.phosphorColor());
        }
        list.drawBar(graphics);
        list.hint()
                .ifPresent(hint -> CrtDraw.glowText(
                        graphics,
                        font,
                        hint,
                        contentRight(MARGIN) - CrtText.width(font, hint),
                        closeTop() + (BUTTON_HEIGHT - font.lineHeight) / 2,
                        tuning.phosphorColor()));
        int footY = footnoteTop();
        for (String line : foot) {
            CrtDraw.glowText(graphics, font, line, left, footY, tuning.phosphorColor());
            footY += font.lineHeight;
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public Component getNarrationMessage() {
        List<String> said = new ArrayList<>(entries().isEmpty() ? List.of(text("empty")) : shownLines());
        said.addAll(foot);
        return list.narrate(
                Component.literal(super.getNarrationMessage().getString() + ". " + String.join(". ", said)));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        return list.mouseScrolled(scrollY) || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    protected Optional<ScrollList> scrolledList() {
        return Optional.of(list);
    }

    /** The entries are not buttons, so the arrows move the list itself. */
    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isUp() || event.isDown()) {
            list.scrollTo(list.first() + (event.isUp() ? -1 : 1));
            return true;
        }
        return list.keyPressed(event, this) || super.keyPressed(event);
    }
}
