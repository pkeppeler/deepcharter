package io.github.pkeppeler.deepcharter.client.transmission;

import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.ScrollList;
import io.github.pkeppeler.deepcharter.client.ui.TextFit;
import io.github.pkeppeler.deepcharter.transmission.Transmission;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.transmission.TransmissionLogPayload;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * The comms log (#1615): every transmission the charter has sent this player, oldest first, each row saying when it
 * came. The chosen one's header and text read below the list, the wheel scrolling a long text, and REPLAY closes the
 * log and types it out again with its sounds, as it came. The rows are in the transmissions channel and nowhere else
 * (SPEC section 5): the log only shows what the server says has reached the player, so it spoils nothing, and a garbled
 * text is the same text it was.
 */
public final class TransmissionLogScreen extends CrtScreen {
    private static final int MARGIN = 24;
    private static final int ROW_HEIGHT = 14;
    private static final int ROW_GAP = 2;
    private static final int GAP = 8;
    private static final int BUTTON_WIDTH = 70;
    private static final int BUTTON_HEIGHT = 16;
    /** At most this many rows of the list are shown, so the chosen text keeps most of the screen. */
    private static final int MAX_ROWS = 5;
    /** The lines of the chosen text that stay in view under a header of two lines, on any screen. */
    private static final int MIN_TEXT_ROWS = 5;

    private final TransmissionLogPayload log;
    private final List<Transmission> entries;
    private final ScrollList scroll = new ScrollList(
            "screen.deepcharter.transmission_log.rows", this::rowCount, this::visibleRows, this::relayout);
    /** False until the first layout, which scrolls the chosen row into view: before it the screen has no size. */
    private boolean laidOut;

    private int chosen;
    /** The first line of the chosen text drawn, which the wheel over the text moves. */
    private int textLine;

    public TransmissionLogScreen(TransmissionLogPayload log) {
        super(
                log.charter().isEmpty()
                        ? Component.translatable("screen.deepcharter.transmission_log.title")
                        : Component.translatable("screen.deepcharter.transmission_log.title_charter", log.charter()));
        this.log = log;
        // The client's catalog may lack an id a newer server sends: such a row is left out, never a throw.
        this.entries = log.received().stream()
                .map(TransmissionCatalog::find)
                .flatMap(Optional::stream)
                .toList();
        this.chosen = Math.max(0, entries.size() - 1);
    }

    /** The transmissions listed, oldest first. */
    // test-seam: the comms log test checks which rows are listed and in what order, which the rows' labels do not say
    public List<Transmission> entries() {
        return entries;
    }

    /** The transmission whose text is shown, if the log has any. */
    public Optional<Transmission> chosen() {
        return entries.isEmpty() ? Optional.empty() : Optional.of(entries.get(chosen));
    }

    /** When {@code transmission} came, as its row and the text's heading say it. */
    public static String when(Transmission transmission) {
        return Component.translatable(transmission.whenKey(), transmission.whenLayer())
                .getString();
    }

    /** The lines of the chosen text as wrapped to the screen, with the framing's closing line. */
    public List<String> chosenLines() {
        return chosen().map(this::linesOf).orElse(List.of());
    }

    private List<String> linesOf(Transmission transmission) {
        List<String> lines = new ArrayList<>(textLines(transmission));
        TransmissionOverlay.bonusLine(transmission, 0)
                .ifPresent(bonus -> lines.addAll(CrtText.wrap(font, bonus, contentWidth(MARGIN))));
        return lines;
    }

    private List<String> textLines(Transmission transmission) {
        String text = TransmissionOverlay.body(log.entry(transmission.id()));
        return CrtText.wrap(font, text, contentWidth(MARGIN));
    }

    /** What the row of {@code transmission} says after its number: when it came, and from whom. */
    private static String rowText(Transmission transmission) {
        return when(transmission) + " · "
                + Component.translatable(transmission.shortSenderKey()).getString();
    }

    /** How the row of {@code transmission} fits its button on this screen, once laid out, with a scroll bar beside. */
    // test-seam: the lang-fit test measures each row the way this screen lays it out
    // lang-fit: log_row
    public TextFit rowFit(Transmission transmission) {
        int width = contentWidth(MARGIN) - CrtTuning.current().scrollBarWidth() - ROW_GAP;
        String label = String.format(Locale.ROOT, "%02d  %s", 0, rowText(transmission));
        return new TextFit(CrtText.width(font, label) - (width - 2 * ROW_GAP), "a row " + width + " px wide");
    }

    private int rowCount() {
        return entries.size();
    }

    private int visibleRows() {
        // What the text's rows, the two header lines, the when line and the buttons leave: fewer on a low screen.
        int lowestListBottom = buttonY() - GAP - font.lineHeight - (MIN_TEXT_ROWS - 1) * step() - 3 * step() - GAP;
        int room = Math.floorDiv(lowestListBottom - listTop(), ROW_HEIGHT + ROW_GAP);
        return Mth.clamp(Math.min(entries.size(), room), 1, MAX_ROWS);
    }

    private int listTop() {
        return contentTop(MARGIN) + font.lineHeight + GAP + CrtTuning.current().headerRuleGap();
    }

    private int listBottom() {
        return listTop() + visibleRows() * (ROW_HEIGHT + ROW_GAP);
    }

    private int buttonY() {
        return contentBottom(MARGIN) - BUTTON_HEIGHT;
    }

    private int step() {
        return font.lineHeight + CrtTuning.current().lineSpacing();
    }

    /** The header of the chosen transmission, wrapped: an echo (#2752) is a line of its own. */
    private List<String> headerLines() {
        return chosen().map(transmission ->
                        CrtText.wrap(font, TransmissionOverlay.header(transmission), contentWidth(MARGIN)))
                .orElse(List.of());
    }

    /** The y the text's first line is drawn at, under the header's lines and the when line. */
    private int textTop() {
        return listBottom() + GAP + (Math.max(1, headerLines().size()) + 1) * step();
    }

    /** How many lines of the text fit between its top and the buttons, at least one. */
    // test-seam: the client test checks that the low screen keeps its rows of text, which a picture alone would show
    public int textRows() {
        // The last line needs only the font's height, not a whole step.
        return Math.max(1, (buttonY() - GAP - textTop() - font.lineHeight) / step() + 1);
    }

    private void choose(int index) {
        chosen = index;
        textLine = 0;
        rebuildWidgets();
    }

    private void relayout() {
        if (laidOut) {
            rebuildWidgets();
        }
    }

    @Override
    protected void layout() {
        if (!laidOut) {
            // Before laidOut is set, so the scroll does not lay the screen out again from inside this layout.
            scroll.scrollTo(chosen);
            laidOut = true;
        }
        scroll.beginLayout();
        int first = scroll.first();
        // A list that scrolls keeps the room for its bar at the right of the rows (#1616).
        int barWidth = CrtTuning.current().scrollBarWidth();
        int width = contentWidth(MARGIN) - (scroll.scrolls() ? barWidth + ROW_GAP : 0);
        int shownRows = Math.min(entries.size() - first, visibleRows());
        scroll.placeBar(
                contentRight(MARGIN) - barWidth, listTop(), listTop() + shownRows * (ROW_HEIGHT + ROW_GAP) - ROW_GAP);
        for (int i = first; i < first + shownRows; i++) {
            int index = i;
            Transmission transmission = entries.get(i);
            String label = String.format(Locale.ROOT, "%02d  %s", i + 1, rowText(transmission));
            CrtButton row = new CrtButton(
                            contentLeft(MARGIN),
                            listTop() + (i - first) * (ROW_HEIGHT + ROW_GAP),
                            width,
                            ROW_HEIGHT,
                            Component.literal(label),
                            pressed -> choose(index))
                    .marked(i == chosen);
            addRenderableWidget(scroll.shown(row));
        }
        CrtButton replay = new CrtButton(
                contentLeft(MARGIN),
                buttonY(),
                BUTTON_WIDTH,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.transmission_log.replay"),
                pressed -> chosen().ifPresent(transmission -> {
                    onClose();
                    TransmissionOverlay.replay(log.entry(transmission.id()));
                }));
        replay.active = chosen().isPresent();
        addRenderableWidget(replay);
        addRenderableWidget(new CrtButton(
                contentLeft(MARGIN) + BUTTON_WIDTH + GAP,
                buttonY(),
                BUTTON_WIDTH,
                BUTTON_HEIGHT,
                Component.translatable("screen.deepcharter.terminal.close"),
                pressed -> onClose()));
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
        Optional<Transmission> shown = chosen();
        if (shown.isEmpty()) {
            String empty = Component.translatable(
                            log.charter().isEmpty()
                                    ? "screen.deepcharter.transmission_log.no_charter"
                                    : "screen.deepcharter.transmission_log.empty")
                    .getString();
            int y = listTop();
            for (String line : CrtText.wrap(font, empty, contentWidth(MARGIN))) {
                CrtDraw.glowText(graphics, font, line, left, y, tuning.phosphorColor());
                y += step();
            }
        } else {
            Transmission transmission = shown.get();
            int y = listBottom() + GAP;
            for (String line : headerLines()) {
                CrtDraw.glowText(
                        graphics, font, line, left, y, TransmissionOverlay.headerColor(transmission.framing()));
                y += step();
            }
            CrtDraw.glowText(graphics, font, when(transmission), left, y, tuning.phosphorColor());
            List<String> lines = chosenLines();
            int rows = textRows();
            textLine = Mth.clamp(textLine, 0, Math.max(0, lines.size() - rows));
            int lineY = textTop();
            // A song is slanted, all but its closing line.
            int slanted = transmission.italic() ? textLines(transmission).size() - 1 : 0;
            for (int i = textLine; i < Math.min(lines.size(), textLine + rows); i++) {
                Component line = CrtText.of(lines.get(i));
                if (i < slanted) {
                    line = line.copy().withStyle(ChatFormatting.ITALIC);
                }
                CrtDraw.glowText(graphics, font, line, left, lineY, tuning.phosphorColor());
                lineY += step();
            }
            if (lines.size() > rows) {
                // Right of the when line, which is short: the header above it can be as wide as the screen.
                String more = Component.translatable(
                                "screen.deepcharter.transmission_log.more",
                                textLine + 1,
                                Math.min(lines.size(), textLine + rows),
                                lines.size())
                        .getString();
                CrtDraw.glowText(
                        graphics,
                        font,
                        more,
                        contentRight(MARGIN) - CrtText.width(font, more),
                        y,
                        tuning.phosphorColor());
            }
        }
        scroll.hint()
                .ifPresent(hint -> CrtDraw.glowText(
                        graphics,
                        font,
                        hint,
                        left + 2 * (BUTTON_WIDTH + GAP),
                        buttonY() + (BUTTON_HEIGHT - font.lineHeight) / 2,
                        tuning.phosphorColor()));
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public Component getNarrationMessage() {
        Component narration = scroll.narrate(super.getNarrationMessage());
        return chosen().<Component>map(transmission -> Component.literal(narration.getString() + ". "
                        + TransmissionOverlay.header(transmission) + ". " + when(transmission) + ". "
                        + String.join(" ", chosenLines())))
                .orElse(narration);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseY >= listBottom()) {
            if (scrollY == 0) {
                return false;
            }
            textLine -= (int) Math.signum(scrollY);
            return true;
        }
        return scroll.mouseScrolled(scrollY) || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    protected Optional<ScrollList> scrolledList() {
        return Optional.of(scroll);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        return scroll.keyPressed(event, this) || super.keyPressed(event);
    }
}
