package io.github.pkeppeler.deepcharter.client.transmission;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.suit.SuitGaugeHud;
import io.github.pkeppeler.deepcharter.client.theme.TransmissionLook;
import io.github.pkeppeler.deepcharter.client.theme.UiTheme;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.HudTop;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * Draws {@link TransmissionOverlay} as a CRT panel over the whole HUD: a dark window with a border, the header in its framing's colour,
 * the text typed below it, and scanlines over the panel. It is registered once the client has started, with {@code addLast}, after the
 * breach fade of the layer feature, so the text is drawn over the black and not under it.
 */
public final class TransmissionHud {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "transmission");

    private static final HudKeepClear.Source SOURCE = TransmissionHud::keepClear;

    /** The tiers of what the panel may have to cover: the vital parts, the mod's other parts, vanilla's rows. */
    private static final int TIERS = 3;

    /** Half the width of vanilla's hotbar, which its status rows share. */
    private static final int HOTBAR_HALF = 91;

    private static final int HOTBAR_HEIGHT = 23;
    /** The top of the armour and air row, a row of 10 over the hearts and food, up from the bottom of the GUI. */
    private static final int STATUS_ABOVE = 49;

    private static final int STATUS_HEIGHT = STATUS_ABOVE - HOTBAR_HEIGHT;

    private TransmissionHud() {}

    static void init() {
        ClientLifecycleEvents.CLIENT_STARTED.register(
                client -> HudElementRegistry.addLast(ID, TransmissionHud::extract));
        HudKeepClear.register(SOURCE);
    }

    /** The panel while a transmission is on screen. */
    private static void keepClear(Minecraft client, int guiWidth, int guiHeight, List<HudKeepClear.Rect> into) {
        panel(client, guiWidth, guiHeight).ifPresent(into::add);
    }

    /**
     * Where the panel is on a GUI {@code guiWidth} x {@code guiHeight}, or empty when no transmission is on screen:
     * what a part that steps aside for it ({@link HudKeepClear#yields}) asks.
     */
    public static Optional<HudKeepClear.Rect> panel(Minecraft client, int guiWidth, int guiHeight) {
        if (!TransmissionOverlay.drawn()) {
            return Optional.empty();
        }
        return Optional.of(placed(client, guiWidth, guiHeight).box());
    }

    /** The panel's place ({@link #place}) and the text in it. */
    private record Panel(Wrapped text, int left, int top) {
        int width() {
            return text.width();
        }

        int height() {
            return text.height();
        }

        HudKeepClear.Rect box() {
            return new HudKeepClear.Rect("transmission", left, top, width(), height());
        }
    }

    /**
     * The text of a panel {@code width} wide, wrapped, and the height that holds it: the header, the lines of the whole
     * body, for which the panel is sized so the letters appear in one that does not grow, and the rows under it (the
     * catch-up note, the pay and the key hint).
     */
    private record Wrapped(int width, List<String> header, List<String> lines, List<List<Run>> footer, int height) {}

    /** A part of a footer row in one colour: the text's where {@code bright}, else dim. */
    private record Run(String text, boolean bright) {}

    /** A line of the panel and where its left and top are drawn. */
    private record Line(String text, int x, int y) {}

    /** Every line the panel draws, where {@link #extract} draws it. */
    private record Lines(List<Line> header, List<Line> body, List<FooterText> footer) {}

    private record FooterText(Line line, boolean bright) {}

    /**
     * What a placement on one GUI was worked out from but the rest of the HUD: the text, the key names, and the theme,
     * which a resource reload replaces whole (fonts included), so it is held by identity.
     */
    private record Asked(
            boolean radio, String header, String body, int filed, String bonus, String keys, UiTheme theme) {
        @Override
        public boolean equals(@Nullable Object other) {
            return other instanceof Asked asked
                    && radio == asked.radio
                    && header.equals(asked.header)
                    && body.equals(asked.body)
                    && filed == asked.filed
                    && bonus.equals(asked.bonus)
                    && keys.equals(asked.keys)
                    && theme == asked.theme;
        }

        @Override
        public int hashCode() {
            return Objects.hash(radio, header, body, filed, bonus, keys, System.identityHashCode(theme));
        }
    }

    /** One GUI size's placement and the rest of the HUD it was last checked against. */
    private record Held(Asked asked, Panel panel, List<HudKeepClear.Rect> avoid) {}

    /** The few GUI sizes asked lately: the window's, and in tests the sizes they check. */
    private static final int HELD_SIZES = 8;

    private static final Map<List<Integer>, Held> HELD = new LinkedHashMap<>(HELD_SIZES, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<List<Integer>, Held> eldest) {
            return size() > HELD_SIZES;
        }
    };

    /**
     * The panel on a GUI {@code guiWidth} x {@code guiHeight}. While the text is the same it stays where it is unless
     * another place covers fewer parts, so a part that comes up elsewhere on the HUD (a toast, the block readout)
     * neither moves nor rewraps it while it is read, also where it has to cover something.
     */
    private static Panel placed(Minecraft client, int guiWidth, int guiHeight) {
        List<HudKeepClear.Rect> avoid =
                new ArrayList<>(HudKeepClear.rectsToPlaceBy(SOURCE, client, guiWidth, guiHeight));
        List<HudKeepClear.Rect> vanilla = vanillaRows(client, guiWidth, guiHeight);
        avoid.addAll(vanilla);
        Asked asked = new Asked(
                TransmissionOverlay.radioShown().isPresent(),
                TransmissionOverlay.headerFull(),
                TransmissionOverlay.bodyFull(),
                TransmissionOverlay.filed(),
                TransmissionOverlay.bonusLine().orElse(""),
                TransmissionDismissKeys.DISMISS.getTranslatedKeyMessage().getString() + "\n"
                        + TransmissionLogKeys.OPEN.getTranslatedKeyMessage().getString(),
                UiTheme.current());
        List<Integer> size = List.of(guiWidth, guiHeight);
        Held held = HELD.get(size);
        boolean same = held != null && held.asked().equals(asked);
        if (held != null && same && held.avoid().equals(avoid)) {
            return held.panel();
        }
        List<List<HudKeepClear.Rect>> tiers = tiers(avoid, vital(client, guiWidth, guiHeight), vanilla);
        Panel panel = held != null && same ? held.panel() : null;
        if (panel == null || !Arrays.equals(cost(panel.box(), tiers), new long[TIERS * 2])) {
            Panel fresh = place(client.font, guiWidth, guiHeight, avoid, tiers);
            if (panel == null || coversFewer(fresh.box(), panel.box(), tiers)) {
                panel = fresh;
            }
        }
        HELD.put(size, new Held(asked, panel, avoid));
        return panel;
    }

    /**
     * Whether {@code fresh} covers fewer parts than {@code held}, a tier at a time. Less of the same parts is no reason
     * to move a text that is being read.
     */
    private static boolean coversFewer(
            HudKeepClear.Rect fresh, HudKeepClear.Rect held, List<List<HudKeepClear.Rect>> tiers) {
        long[] now = cost(fresh, tiers);
        long[] before = cost(held, tiers);
        for (int tier = 0; tier < TIERS; tier++) {
            if (now[tier * 2] != before[tier * 2]) {
                return now[tier * 2] < before[tier * 2];
            }
        }
        return false;
    }

    /** {@code avoid} in the tiers the panel gives up in turn, last first, each rectangle grown by the gap. */
    private static List<List<HudKeepClear.Rect>> tiers(
            List<HudKeepClear.Rect> avoid, Set<HudKeepClear.Rect> vital, List<HudKeepClear.Rect> vanilla) {
        List<HudKeepClear.Rect> overVital =
                avoid.stream().filter(vital::contains).toList();
        List<HudKeepClear.Rect> overRest = avoid.stream()
                .filter(rect -> !vital.contains(rect) && !vanilla.contains(rect))
                .toList();
        return List.of(grown(overVital), grown(overRest), grown(vanilla));
    }

    /** What a player lives by, which is given up last: the cockpit's parts, or on foot the suit gauge. */
    private static Set<HudKeepClear.Rect> vital(Minecraft client, int guiWidth, int guiHeight) {
        Set<HudKeepClear.Rect> vital = new HashSet<>(CockpitHud.covers(client, guiWidth, guiHeight));
        SuitGaugeHud.gauge(client).ifPresent(gauge -> vital.add(SuitGaugeHud.box(client.font, gauge)));
        return vital;
    }

    /**
     * Vanilla's hearts, armour, food and air, and the hotbar under them, while a player on foot has them: the panel is
     * placed clear of them as of the mod's own parts. A pod's cockpit hides the bars and registers its own hotbar.
     */
    private static List<HudKeepClear.Rect> vanillaRows(Minecraft client, int guiWidth, int guiHeight) {
        if (client.gameMode == null
                || !client.gameMode.canHurtPlayer()
                || CockpitHud.seated(client, guiWidth, guiHeight).isPresent()) {
            return List.of();
        }
        int left = guiWidth / 2 - HOTBAR_HALF;
        return List.of(
                new HudKeepClear.Rect("status rows", left, guiHeight - STATUS_ABOVE, 2 * HOTBAR_HALF, STATUS_HEIGHT),
                new HudKeepClear.Rect("hotbar", left, guiHeight - HOTBAR_HEIGHT, 2 * HOTBAR_HALF, HOTBAR_HEIGHT));
    }

    /** The rectangles of {@code avoid} with the look's {@code clearGap} round each. */
    private static List<HudKeepClear.Rect> grown(List<HudKeepClear.Rect> avoid) {
        int gap = TransmissionLook.current().clearGap();
        return avoid.stream().map(rect -> rect.grow(gap)).toList();
    }

    /**
     * The panel nearest its tuned place (centred, its middle at {@code centerY}) that is on the screen and
     * {@code clearGap} clear of every rectangle of {@code avoid}, at its full width where one fits, else as wide as
     * the space beside a part of the HUD allows (the scanner's bezel hangs at the right of the cockpit) down to
     * {@code minWidth}. Where nothing is clear (a long transmission on a short GUI) it is the one that covers the
     * fewest of the {@code vital} parts, which a player lives by, then the fewest of the mod's other parts, and only
     * then the fewest of {@code vanilla}'s rows ({@link #cost}), so it is always drawn whole.
     */
    private static Panel place(
            Font font,
            int guiWidth,
            int guiHeight,
            List<HudKeepClear.Rect> avoid,
            List<List<HudKeepClear.Rect>> tiers) {
        TransmissionLook look = TransmissionLook.current();
        int gap = look.clearGap();
        // A radio line is smaller and out of the way: a pilot goes on flying under it.
        boolean radio = TransmissionOverlay.radioShown().isPresent();
        int full = Math.min(radio ? look.radioMaxWidth() : look.maxWidth(), guiWidth - 2 * look.screenMargin());
        double centerY = radio ? look.radioCenterY() : look.centerY();
        Set<Integer> widths = new TreeSet<>(Comparator.reverseOrder());
        widths.add(full);
        for (HudKeepClear.Rect rect : avoid) {
            for (int beside : new int[] {rect.x() - gap, guiWidth - rect.right() - gap}) {
                if (beside >= look.minWidth() && beside < full) {
                    widths.add(beside);
                }
            }
        }
        Panel best = null;
        long[] bestCost = null;
        int bestOff = Integer.MAX_VALUE;
        for (int width : widths) {
            Wrapped wrapped = wrapped(font, width);
            int height = wrapped.height();
            if (width != full && height > guiHeight) {
                // Narrower wraps taller: one that leaves the screen would cover nothing only by being cut off.
                continue;
            }
            int centred = (guiWidth - width) / 2;
            // The top of the GUI is the HUD's top margin down, as far as the panel still fits under it.
            int highest = Math.min(HudTop.margin(Minecraft.getInstance()), Math.max(0, guiHeight - height));
            int wanted = Math.max(highest + look.screenMargin(), Math.round(guiHeight * (float) centerY - height / 2f));
            for (int left : edges(centred, 0, guiWidth - width, avoid, gap, width, true)) {
                for (int top : edges(wanted, highest, guiHeight - height, avoid, gap, height, false)) {
                    HudKeepClear.Rect panel = new HudKeepClear.Rect("transmission", left, top, width, height);
                    long[] cost = cost(panel, tiers);
                    // Widths come widest first, so a narrower panel wins only by covering less.
                    int off = Math.abs(left - centred) + Math.abs(top - wanted);
                    int better = bestCost == null ? -1 : Arrays.compare(cost, bestCost);
                    if (better < 0 || (better == 0 && best != null && width == best.width() && off < bestOff)) {
                        best = new Panel(wrapped, left, top);
                        bestCost = cost;
                        bestOff = off;
                    }
                }
            }
            if (Arrays.equals(bestCost, new long[TIERS * 2])) {
                // Clear at this width: a narrower one only wins by covering less, and nothing covers less.
                break;
            }
        }
        return Objects.requireNonNull(best, "the full width always gives a place");
    }

    /**
     * Where an edge of the panel may go along one axis: where it wants to be, both ends of the screen, and flush
     * {@code gap} past either side of each rectangle of {@code avoid}; each kept on the screen ({@code first} to
     * {@code last}), or {@code wanted} alone where the panel is longer than the screen.
     */
    private static Set<Integer> edges(
            int wanted, int first, int last, List<HudKeepClear.Rect> avoid, int gap, int length, boolean across) {
        Set<Integer> edges = new TreeSet<>();
        if (last < 0) {
            edges.add(wanted);
            return edges;
        }
        edges.add(Math.clamp(wanted, first, last));
        edges.add(first);
        edges.add(last);
        for (HudKeepClear.Rect rect : avoid) {
            int near = across ? rect.x() : rect.y();
            int far = across ? rect.right() : rect.bottom();
            for (int edge : new int[] {far + gap, near - gap - length}) {
                if (edge >= first && edge <= last) {
                    edges.add(edge);
                }
            }
        }
        return edges;
    }

    private static Wrapped wrapped(Font font, int width) {
        CrtTuning tuning = CrtTuning.current();
        TransmissionLook look = TransmissionLook.current();
        int padding = tuning.padding();
        int step = font.lineHeight + tuning.lineSpacing();
        int textWidth = width - 2 * padding;
        // The header may run into the right padding: it wraps only where it would reach the border.
        List<String> header = wrap(font, TransmissionOverlay.headerFull(), width - padding - 3);
        List<String> lines = wrap(font, TransmissionOverlay.bodyFull(), textWidth);
        if (TransmissionOverlay.radioShown().isPresent()) {
            // No key hint and no log: it is gone in a moment.
            int height = 2 * padding + look.headerGap() + (header.size() + lines.size()) * step;
            return new Wrapped(width, header, lines, List.of(), height);
        }
        List<List<Run>> footer = footer(font, textWidth);
        int height = 2 * padding + look.headerGap() + (header.size() + lines.size() + footer.size()) * step;
        return new Wrapped(width, header, lines, footer, height);
    }

    /** The rows under the text: what is read (the catch-up, the pay) in its colour, the keys dim. */
    private static List<List<Run>> footer(Font font, int width) {
        List<List<Run>> footer = new ArrayList<>();
        int filed = TransmissionOverlay.filed();
        Component dismiss = TransmissionDismissKeys.DISMISS.getTranslatedKeyMessage();
        Component log = TransmissionLogKeys.OPEN.getTranslatedKeyMessage();
        if (filed > 0) {
            // A member who joined later hears only the latest: say how many came before it and where they are (#1954).
            String note = Component.translatable("deepcharter.transmission.filed_hint", filed + 1, log)
                    .getString();
            wrap(font, note, width).forEach(line -> footer.add(List.of(new Run(line, true))));
        }
        // With the player's own bindings: how to dismiss it (#1949) and, unless the note above said so, how to read
        // it again (#1615).
        String hint = (filed > 0
                        ? Component.translatable("deepcharter.transmission.dismiss_hint", dismiss)
                        : Component.translatable("deepcharter.transmission.log_hint", dismiss, log))
                .getString();
        Optional<String> bonus = TransmissionOverlay.bonusLine();
        // One row for both where it fits: a row more and the panel reaches the HUD on a narrow GUI.
        if (bonus.isPresent() && font.width(bonus.get() + " · " + hint) <= width) {
            footer.add(List.of(new Run(bonus.get(), true), new Run(" · " + hint, false)));
        } else {
            bonus.ifPresent(line -> wrap(font, line, width).forEach(part -> footer.add(List.of(new Run(part, true)))));
            wrap(font, hint, width).forEach(line -> footer.add(List.of(new Run(line, false))));
        }
        return List.copyOf(footer);
    }

    /**
     * What {@code panel} covers, least first: for each tier of parts in turn how many it touches and how much of them,
     * each rectangle already grown by the gap. A part counts whole: a title half hidden is not read.
     */
    private static long[] cost(HudKeepClear.Rect panel, List<List<HudKeepClear.Rect>> tiers) {
        long[] cost = new long[TIERS * 2];
        for (int tier = 0; tier < tiers.size(); tier++) {
            add(cost, tier * 2, panel, tiers.get(tier));
        }
        return cost;
    }

    private static void add(long[] cost, int at, HudKeepClear.Rect panel, List<HudKeepClear.Rect> parts) {
        for (HudKeepClear.Rect part : parts) {
            long shared = sharedArea(panel, part);
            if (shared > 0) {
                cost[at]++;
                cost[at + 1] += shared;
            }
        }
    }

    private static long sharedArea(HudKeepClear.Rect a, HudKeepClear.Rect b) {
        long width = Math.max(0, Math.min(a.right(), b.right()) - Math.max(a.x(), b.x()));
        long height = Math.max(0, Math.min(a.bottom(), b.bottom()) - Math.max(a.y(), b.y()));
        return width * height;
    }

    /** Where each line of {@code panel} goes: header and body down from its top, the footer up from its bottom. */
    private static Lines lines(Font font, Panel panel) {
        CrtTuning tuning = CrtTuning.current();
        int padding = tuning.padding();
        int step = font.lineHeight + tuning.lineSpacing();
        int x = panel.left() + padding;
        List<Line> header = new ArrayList<>();
        int y = panel.top() + padding;
        for (String line : panel.text().header()) {
            header.add(new Line(line, x, y));
            y += step;
        }
        y += TransmissionLook.current().headerGap();
        List<Line> body = new ArrayList<>();
        for (String line : panel.text().lines()) {
            body.add(new Line(line, x, y));
            y += step;
        }
        List<FooterText> footer = new ArrayList<>();
        int footerY = panel.top()
                + panel.height()
                - padding
                - font.lineHeight
                - (panel.text().footer().size() - 1) * step;
        for (List<Run> row : panel.text().footer()) {
            int runX = x;
            for (Run run : row) {
                footer.add(new FooterText(new Line(run.text(), runX, footerY), run.bright()));
                runX += font.width(run.text());
            }
            footerY += step;
        }
        return new Lines(header, body, footer);
    }

    /** The box of every line the panel draws on a GUI {@code guiWidth} x {@code guiHeight}, fully typed. */
    // test-seam: the client test checks each line lies inside the panel, on GUI sizes the window does not have
    public static List<HudKeepClear.Rect> lineBoxes(Minecraft client, int guiWidth, int guiHeight) {
        if (!TransmissionOverlay.drawn()) {
            return List.of();
        }
        Font font = client.font;
        Lines lines = lines(font, placed(client, guiWidth, guiHeight));
        List<HudKeepClear.Rect> boxes = new ArrayList<>();
        Map<String, List<Line>> drawn = new LinkedHashMap<>();
        drawn.put("header", lines.header());
        drawn.put("body", lines.body());
        for (FooterText text : lines.footer()) {
            drawn.computeIfAbsent(text.bright() ? "footer bright" : "footer dim", key -> new ArrayList<>())
                    .add(text.line());
        }
        drawn.forEach((what, of) -> of.forEach(line -> boxes.add(new HudKeepClear.Rect(
                what + " line \"" + line.text() + "\"",
                line.x(),
                line.y(),
                font.width(line.text()),
                font.lineHeight))));
        return boxes;
    }

    public static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        if (!TransmissionOverlay.drawn()) {
            return;
        }
        CrtTuning tuning = CrtTuning.current();
        TransmissionLook look = TransmissionLook.current();
        Font font = Minecraft.getInstance().font;

        Panel panel = placed(Minecraft.getInstance(), graphics.guiWidth(), graphics.guiHeight());
        int left = panel.left();
        int top = panel.top();
        int right = left + panel.width();
        int bottom = top + panel.height();

        graphics.fill(left, top, right, bottom, look.panelFillColor());
        CrtDraw.border(graphics, left, top, right, bottom, tuning.dimColor());

        Lines lines = lines(font, panel);
        int headerColor = TransmissionOverlay.headerColor(TransmissionOverlay.framing());
        typedLines(
                graphics,
                font,
                lines.header(),
                TransmissionOverlay.headerFull(),
                TransmissionOverlay.headerShown().length(),
                0,
                headerColor);
        // The panel is sized for the whole text, and the letters appear in it, so the lines never re-wrap as they type.
        Line last = typedLines(
                graphics,
                font,
                lines.body(),
                TransmissionOverlay.bodyFull(),
                TransmissionOverlay.bodyShown().length(),
                TransmissionOverlay.italicLength(),
                look.textColor());
        if (!TransmissionOverlay.typed()) {
            int x = last.x() + font.width(last.text());
            graphics.fill(x + 1, last.y(), x + font.width("W"), last.y() + font.lineHeight - 1, look.textColor());
        }
        for (FooterText text : lines.footer()) {
            Line line = text.line();
            int colour = text.bright() ? look.textColor() : tuning.dimColor();
            CrtDraw.glowText(graphics, font, line.text(), line.x(), line.y(), colour);
        }

        graphics.enableScissor(left, top, right, bottom);
        CrtDraw.scanlines(graphics, graphics.guiWidth(), graphics.guiHeight());
        graphics.disableScissor();
    }

    /**
     * Draws the first {@code typed} letters of {@code full} on its wrapped {@code lines}. Each line is found in the
     * whole text to know how much of it is typed: the wrap drops the line breaks and the spaces it breaks at. A line
     * that starts in the first {@code italic} letters is slanted, which takes no more room.
     *
     * @return the last line as far as it is drawn, or the first line empty while none is
     */
    private static Line typedLines(
            GuiGraphicsExtractor graphics,
            Font font,
            List<Line> lines,
            String full,
            int typed,
            int italic,
            int colour) {
        Line last = new Line("", lines.getFirst().x(), lines.getFirst().y());
        int from = 0;
        for (Line line : lines) {
            int start = full.indexOf(line.text(), from);
            if (start < 0 || start >= typed) {
                break;
            }
            from = start + line.text().length();
            String shown = line.text().substring(0, Math.min(line.text().length(), typed - start));
            Component styled = CrtText.of(shown);
            if (start < italic) {
                styled = styled.copy().withStyle(ChatFormatting.ITALIC);
            }
            CrtDraw.glowText(graphics, font, styled, line.x(), line.y(), colour);
            last = new Line(shown, line.x(), line.y());
        }
        return last;
    }

    /** The lines of {@code text}, and one empty line for an empty text, which the splitter gives none. */
    private static List<String> wrap(Font font, String text, int width) {
        List<String> lines = font.getSplitter().splitLines(FormattedText.of(text), width, Style.EMPTY).stream()
                .map(FormattedText::getString)
                .toList();
        return lines.isEmpty() ? List.of("") : lines;
    }
}
