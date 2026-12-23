package io.github.pkeppeler.deepcharter.client.transmission;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.theme.TransmissionLook;
import io.github.pkeppeler.deepcharter.client.theme.UiTheme;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.HudTop;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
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
        if (!TransmissionOverlay.active()) {
            return Optional.empty();
        }
        Panel panel = placed(client, guiWidth, guiHeight);
        return Optional.of(
                new HudKeepClear.Rect("transmission", panel.left(), panel.top(), panel.width(), panel.height()));
    }

    /**
     * The panel's place ({@link #place}), the lines of the whole text in it, which is sized for all of it so the
     * letters appear in a panel that does not grow, and the dim lines under the text: the joiner's note and the key
     * hint, each wrapped so a long binding stays inside the panel.
     */
    private record Panel(List<String> lines, List<String> footer, int left, int top, int width, int height) {}

    /** The text of a panel {@code width} wide, wrapped, and the height that holds it. */
    private record Wrapped(int width, List<String> lines, List<String> footer, int height) {}

    /**
     * What a placement on one GUI was worked out from but the rest of the HUD: the text, the key names, and the theme,
     * which a resource reload replaces whole (fonts included), so it is held by identity.
     */
    private record Asked(boolean radio, String body, int filed, String keys, UiTheme theme) {
        @Override
        public boolean equals(@Nullable Object other) {
            return other instanceof Asked asked
                    && radio == asked.radio
                    && body.equals(asked.body)
                    && filed == asked.filed
                    && keys.equals(asked.keys)
                    && theme == asked.theme;
        }

        @Override
        public int hashCode() {
            return Objects.hash(radio, body, filed, keys, System.identityHashCode(theme));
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
     * The panel on a GUI {@code guiWidth} x {@code guiHeight}. It stays where it is while the text is the same and its
     * place still covers nothing, so a part that comes up elsewhere on the HUD (a toast, the block readout) neither
     * moves nor rewraps it while it is read; it is placed again when the text changes or a part comes up under it.
     */
    private static Panel placed(Minecraft client, int guiWidth, int guiHeight) {
        List<HudKeepClear.Rect> avoid = HudKeepClear.rectsToPlaceBy(SOURCE, client, guiWidth, guiHeight);
        Asked asked = new Asked(
                TransmissionOverlay.radioShown().isPresent(),
                TransmissionOverlay.bodyFull(),
                TransmissionOverlay.filed(),
                TransmissionDismissKeys.DISMISS.getTranslatedKeyMessage().getString() + "\n"
                        + TransmissionLogKeys.OPEN.getTranslatedKeyMessage().getString(),
                UiTheme.current());
        List<Integer> size = List.of(guiWidth, guiHeight);
        Held held = HELD.get(size);
        if (held != null && held.asked().equals(asked)) {
            if (held.avoid().equals(avoid)) {
                return held.panel();
            }
            Panel panel = held.panel();
            HudKeepClear.Rect at =
                    new HudKeepClear.Rect("transmission", panel.left(), panel.top(), panel.width(), panel.height());
            if (Arrays.equals(cost(at, List.of(), grown(avoid)), new long[4])) {
                HELD.put(size, new Held(asked, panel, avoid));
                return panel;
            }
        }
        Panel panel = place(
                client.font, guiWidth, guiHeight, avoid, Set.copyOf(CockpitHud.covers(client, guiWidth, guiHeight)));
        HELD.put(size, new Held(asked, panel, avoid));
        return panel;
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
     * fewest parts of the {@code cockpit}, which a pilot flies by, and then the fewest of the rest ({@link #cost}), so
     * it is always drawn whole.
     */
    private static Panel place(
            Font font, int guiWidth, int guiHeight, List<HudKeepClear.Rect> avoid, Set<HudKeepClear.Rect> cockpit) {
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
        List<HudKeepClear.Rect> overCockpit =
                grown(avoid.stream().filter(cockpit::contains).toList());
        List<HudKeepClear.Rect> overRest =
                grown(avoid.stream().filter(rect -> !cockpit.contains(rect)).toList());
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
            int highest = Math.clamp(HudTop.margin(Minecraft.getInstance()), 0, Math.max(0, guiHeight - height));
            int wanted = Math.max(highest + look.screenMargin(), Math.round(guiHeight * (float) centerY - height / 2f));
            for (int left : edges(centred, 0, guiWidth - width, avoid, gap, width, true)) {
                for (int top : edges(wanted, highest, guiHeight - height, avoid, gap, height, false)) {
                    HudKeepClear.Rect panel = new HudKeepClear.Rect("transmission", left, top, width, height);
                    long[] cost = cost(panel, overCockpit, overRest);
                    // Widths come widest first, so a narrower panel wins only by covering less.
                    int off = Math.abs(left - centred) + Math.abs(top - wanted);
                    int better = bestCost == null ? -1 : Arrays.compare(cost, bestCost);
                    if (better < 0 || (better == 0 && best != null && width == best.width() && off < bestOff)) {
                        best = new Panel(wrapped.lines(), wrapped.footer(), left, top, width, height);
                        bestCost = cost;
                        bestOff = off;
                    }
                }
            }
            if (Arrays.equals(bestCost, new long[4])) {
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
        List<String> lines = wrap(font, TransmissionOverlay.bodyFull(), textWidth);
        List<String> footer = new ArrayList<>();
        int filed = TransmissionOverlay.filed();
        if (filed > 0) {
            // A member who joined later hears only the latest: say how many came before it and where they are (#1954).
            footer.addAll(wrap(
                    font,
                    Component.translatable(
                                    "deepcharter.transmission.filed_hint",
                                    filed + 1,
                                    TransmissionLogKeys.OPEN.getTranslatedKeyMessage())
                            .getString(),
                    textWidth));
        }
        if (TransmissionOverlay.radioShown().isPresent()) {
            // No key hint and no log: it is gone in a moment.
            return new Wrapped(width, lines, List.of(), 2 * padding + step + look.headerGap() + lines.size() * step);
        }
        // With the player's own bindings: how to dismiss it (#1949) and how to read it again (#1615).
        footer.addAll(wrap(
                font,
                Component.translatable(
                                "deepcharter.transmission.log_hint",
                                TransmissionDismissKeys.DISMISS.getTranslatedKeyMessage(),
                                TransmissionLogKeys.OPEN.getTranslatedKeyMessage())
                        .getString(),
                textWidth));
        int height = 2 * padding + step + look.headerGap() + (lines.size() + footer.size()) * step;
        return new Wrapped(width, lines, List.copyOf(footer), height);
    }

    /**
     * What {@code panel} covers, least first: how many of the {@code cockpit}'s parts it touches, how much of them,
     * then how many of the {@code rest} and how much, each rectangle already grown by the gap. A part counts whole: a
     * title half hidden is not read.
     */
    private static long[] cost(HudKeepClear.Rect panel, List<HudKeepClear.Rect> cockpit, List<HudKeepClear.Rect> rest) {
        long[] cost = new long[4];
        add(cost, 0, panel, cockpit);
        add(cost, 2, panel, rest);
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

    public static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        if (!TransmissionOverlay.active()) {
            return;
        }
        CrtTuning tuning = CrtTuning.current();
        TransmissionLook look = TransmissionLook.current();
        Font font = Minecraft.getInstance().font;
        int padding = tuning.padding();
        int step = font.lineHeight + tuning.lineSpacing();

        Panel panel = placed(Minecraft.getInstance(), graphics.guiWidth(), graphics.guiHeight());
        List<String> lines = panel.lines();
        int left = panel.left();
        int top = panel.top();
        int right = left + panel.width();
        int bottom = top + panel.height();

        graphics.fill(left, top, right, bottom, look.panelFillColor());
        CrtDraw.border(graphics, left, top, right, bottom, tuning.dimColor());

        int x = left + padding;
        int y = top + padding;
        int headerColor = TransmissionOverlay.headerColor(TransmissionOverlay.framing());
        CrtDraw.glowText(graphics, font, TransmissionOverlay.headerShown(), x, y, headerColor);
        y += step + look.headerGap();

        // The panel is sized for the whole text, and the letters appear in it, so the lines never re-wrap as they type.
        // Each line is found in the whole text to know how much of it is typed: the wrap drops the line breaks and the
        // spaces it breaks at.
        String full = TransmissionOverlay.bodyFull();
        int typed = TransmissionOverlay.bodyShown().length();
        int from = 0;
        int lastX = x;
        int lastY = y;
        for (String line : lines) {
            int start = full.indexOf(line, from);
            if (start < 0 || start >= typed) {
                break;
            }
            from = start + line.length();
            String shown = line.substring(0, Math.min(line.length(), typed - start));
            CrtDraw.glowText(graphics, font, shown, x, y, look.textColor());
            lastX = x + font.width(shown);
            lastY = y;
            y += step;
        }
        if (!TransmissionOverlay.typed()) {
            graphics.fill(lastX + 1, lastY, lastX + font.width("W"), lastY + font.lineHeight - 1, look.textColor());
        }
        int footerY = bottom - padding - font.lineHeight - (panel.footer().size() - 1) * step;
        for (String line : panel.footer()) {
            CrtDraw.glowText(graphics, font, line, x, footerY, tuning.dimColor());
            footerY += step;
        }

        graphics.enableScissor(left, top, right, bottom);
        CrtDraw.scanlines(graphics, graphics.guiWidth(), graphics.guiHeight());
        graphics.disableScissor();
    }

    private static List<String> wrap(Font font, String text, int width) {
        return font.getSplitter().splitLines(FormattedText.of(text), width, Style.EMPTY).stream()
                .map(FormattedText::getString)
                .toList();
    }
}
