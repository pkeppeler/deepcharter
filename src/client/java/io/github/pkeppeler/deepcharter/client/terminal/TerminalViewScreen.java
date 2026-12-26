package io.github.pkeppeler.deepcharter.client.terminal;

import io.github.pkeppeler.deepcharter.client.charter.AccountText;
import io.github.pkeppeler.deepcharter.client.ui.AboutTip;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.TextFit;
import io.github.pkeppeler.deepcharter.client.ui.Typewriter;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * A terminal's page. It takes a newer view of its terminal without being replaced, so a text field or a scroll
 * position in it survives the server's answer to an action.
 *
 * <p>It draws what the server says of a press, since the page covers the action bar: why it was refused
 * ({@link TerminalView#refusal}, #2431) in the refusal colour, or what it did ({@link TerminalView#said}, #2534) in
 * the page's own. The line stands on up to {@link #REFUSAL_ROWS} rows right under the header, in place of the greeting,
 * so that nothing moves, until the next answer or until the page turns ({@link #turnPage}). Every page keeps that room:
 * what it draws under the greeting starts at {@link #refusalBottom} or lower, and what it draws itself in the
 * greeting's place gives way while {@link #saying}.
 */
public abstract class TerminalViewScreen extends CrtScreen {
    /** The rows a refusal may take. */
    public static final int REFUSAL_ROWS = 2;
    /** From the header's text to the first row: clear of the header's rule. */
    private static final int BELOW_HEADER = 8;

    private static final int BELOW_NOTICES = 4;

    protected TerminalView view;
    private final int margin;
    private Optional<Component> refusal = Optional.empty();
    private Optional<TerminalView.Said> done = Optional.empty();
    /** The row that was pressed, while the pointer stays on it: its tip keeps off the refusal. */
    private Optional<AboutTip.Rect> pressed = Optional.empty();
    /** True until the first frame after an answer, which notes the row under the pointer as the pressed one. */
    private boolean answered;

    private boolean closedByServer;

    /** {@code margin} is the page's own, without the machine panel ({@link CrtScreen#contentLeft}). */
    protected TerminalViewScreen(Component title, TerminalView view, int margin) {
        super(title);
        this.view = view;
        this.margin = margin;
    }

    // test-seam: tests read what the server sent, and answer a page with it
    public final TerminalView view() {
        return view;
    }

    /** True when this page can show {@code other} in place: the same terminal. */
    public final boolean accepts(TerminalView other) {
        return isAt(other.pos()) && view.type().equals(other.type());
    }

    final boolean isAt(BlockPos pos) {
        return view.pos().equals(pos);
    }

    /** Closes the page, which the server has nothing more to show on. */
    final void closeForServer() {
        closedByServer = true;
        // Not onClose, which a page opened from another uses to go back.
        minecraft.gui.setScreen(null);
    }

    /** Whether the server has closed this page: a request it sends as it goes would be refused. */
    protected final boolean closedByServer() {
        return closedByServer;
    }

    /** Shows {@code newer}, the server's answer. Only called after {@link #accepts} returned true. */
    public final void take(TerminalView newer) {
        refusal = newer.refusal();
        done = newer.said();
        answered = true;
        update(newer);
    }

    /** Puts {@code newer} in {@link #view} and on the page. */
    protected void update(TerminalView newer) {
        view = newer;
        rebuildWidgets();
    }

    /** The typewriter of the screen's text. A client test waits for it to finish before it reads the screen. */
    public abstract Typewriter typewriter();

    /** Shows another sheet or entry of this page: what was said on the last one is left behind. */
    protected final void turnPage() {
        refusal = Optional.empty();
        done = Optional.empty();
        rebuildWidgets();
    }

    /** Why the last press was refused, while the page says it. */
    // test-seam: ContractTerminalClientTest reads which refusal stands without drawing a frame
    public final Optional<Component> refusal() {
        return refusal;
    }

    /** Whether a line of the server's stands in the greeting's place. */
    protected final boolean saying() {
        return line().isPresent();
    }

    /** The line that stands, if one does: a refusal, or what a press did, in the longest form that fits the rows. */
    // test-seam: the client tests read which line a page says without drawing a frame
    public final Optional<Component> line() {
        return refusal.or(() -> done.map(said -> Stream.of(said.page(), said.shortPage())
                .filter(form -> refusalFit(form).over() <= 0)
                .findFirst()
                .orElse(said.bar())));
    }

    /**
     * What the greeting says that a press needs: it stays on the second row while the refusal takes only the first. A
     * greeting that says what the charter owes is kept whole; a page adds its own, such as a price.
     */
    protected Optional<Component> keptOfGreeting() {
        return AccountText.debtLine()
                .filter(debt -> debt.getString().equals(typewriter().text()));
    }

    /** The room the lines under the header take on the sheet shown now ({@link TerminalNoticeLine}). */
    protected int noticeHeight() {
        return 0;
    }

    private int refusalTop() {
        int notices = noticeHeight();
        // Air under a notice, which can be of the refusal's colour: the two are not one warning.
        return contentTop(margin) + font.lineHeight + BELOW_HEADER + (notices > 0 ? notices + BELOW_NOTICES : 0);
    }

    /** The y under the refusal's room. */
    protected final int refusalBottom() {
        return refusalTop() + REFUSAL_ROWS * font.lineHeight;
    }

    /** The refusal's room with the halo of its rows, whether or not one stands in it. */
    // test-seam: the layout test holds every page's text and buttons clear of it
    public final AboutTip.Rect refusalRoom() {
        return new AboutTip.Rect(
                contentLeft(margin) - CrtDraw.GLOW_REACH,
                refusalTop() - CrtDraw.GLOW_REACH,
                contentWidth(margin) + 2 * CrtDraw.GLOW_REACH,
                refusalBottom() - refusalTop() + 2 * CrtDraw.GLOW_REACH);
    }

    private List<String> refusalRows(Component line) {
        return CrtText.wrap(font, line.getString(), contentWidth(margin));
    }

    /** How {@code line} fits the refusal's rows, at this page's size. */
    // test-seam: the action bar's fit test holds every line of the bar to this room too
    public final TextFit refusalFit(Component line) {
        int rows = refusalRows(line).size();
        return new TextFit(
                Math.max(0, rows - REFUSAL_ROWS) * font.lineHeight,
                "a terminal's refusal of " + REFUSAL_ROWS + " rows of " + contentWidth(margin) + " px");
    }

    /** The greeting, unless a refusal stands in its place: the text under it stays where it is. */
    @Override
    protected int drawTypewriter(GuiGraphicsExtractor graphics, Typewriter writer, int x, int y, int wrapWidth) {
        return saying()
                ? typewriterBottom(writer, y, wrapWidth)
                : super.drawTypewriter(graphics, writer, x, y, wrapWidth);
    }

    @Override
    protected final Optional<AboutTip.Rect> saidRoom() {
        return line().map(line -> refusalRoom());
    }

    /** The row just pressed keeps its tip off the refusal; a row the player points at next may cover it. */
    @Override
    protected final boolean tipYields() {
        return pressed.isPresent();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        Optional<AboutTip.Rect> pointed = AboutTip.pointed(this, mouseX, mouseY).map(AboutTip.Rect::of);
        if (answered || !pressed.equals(pointed)) {
            pressed = answered ? pointed : Optional.empty();
            answered = false;
        }
        int colour = refusal.isPresent()
                ? CrtTuning.current().refusalColor()
                : CrtTuning.current().phosphorColor();
        line().ifPresent(line -> {
            List<String> rows = refusalRows(line);
            Optional<Component> kept = rows.size() == 1 ? keptOfGreeting() : Optional.empty();
            // One row alone stands in the middle of the room, about where the greeting does.
            int y = refusalTop()
                    + (rows.size() == 1 && kept.isEmpty() ? (refusalBottom() - refusalTop() - font.lineHeight) / 2 : 0);
            for (String row : rows) {
                CrtDraw.glowText(graphics, font, row, contentLeft(margin), y, colour);
                y += font.lineHeight;
            }
            int below = y;
            kept.ifPresent(text -> CrtDraw.glowText(
                    graphics,
                    font,
                    text.getString(),
                    contentLeft(margin),
                    below,
                    CrtTuning.current().phosphorColor()));
        });
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }
}
