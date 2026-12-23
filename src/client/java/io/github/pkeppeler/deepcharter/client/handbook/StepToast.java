package io.github.pkeppeler.deepcharter.client.handbook;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.client.theme.Colors;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionDismissKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.TextFit;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.NextStep;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/**
 * The popup of a finished step: a slip of handbook paper with a red head rule, "Directive complete" and the step's own line. The line
 * wraps to the slip's width and the slip is as tall as its lines. It slides in from the left edge and out again, and is the only trace
 * on screen; nothing stays pinned. The slip of a new spec sheet ({@link #specSlip}) is the same paper under another
 * head, so it is placed and kept clear of the HUD, the vanilla toasts and the other slips the same way.
 *
 * <p>It never covers the HUD (#1030). It sits in the left column, at the highest place where it is clear of every
 * rectangle that {@link HudKeepClear} lists and of the slips above it; it moves down when a part of the HUD grows under
 * it. Where the left column has no such place (a long step beside the navigator's sonar scope) it takes the right
 * column, where vanilla's toasts are, and slides in from the right edge there (#1075). On a GUI with no such place in
 * either column it draws nothing and its time does not run, until there is one or {@link
 * QuestMapTuning#toastWaitMillis} are up. While a transmission or the scanner's full view (#1507) is on screen it waits
 * too, without a limit, so the step founding a charter completes shows after the Company's welcome, not under it
 * (#1585), and a step done with the full view open shows once it closes. The toast manager still queues it, times it
 * and clears it. The transmission's dismiss key also clears every one on screen ({@link #dismissShown}, #1949), and
 * the head names that key where it fits.
 */
public final class StepToast implements Toast {
    private static final List<StepToast> PLACED = new ArrayList<>();

    private final List<String> lines;
    private final Component head;
    private final int width;
    private final int minHeight;
    private final int millis;
    private Visibility visibility = Visibility.HIDE;
    /** Where the slip was put when {@link #placedAtMillis} says; null when it found no clear place. */
    private HudKeepClear.@Nullable Rect placement;

    private boolean inRightColumn;

    private long placedAtMillis = Long.MIN_VALUE;
    private long lastUpdateMillis = -1;
    private long waitedMillis;
    /** How long it has waited behind a transmission, which never counts toward giving up. */
    private long heldMillis;

    private boolean gaveUp;
    /** Set by the dismiss key: the popup slides out at once. */
    private boolean dismissed;

    private StepToast(List<String> lines, Component head, int width, int minHeight, int millis) {
        this.lines = lines;
        this.head = head;
        this.width = width;
        this.minHeight = minHeight;
        this.millis = millis;
    }

    /** The popup of a step whose line is {@code text}. Client thread. */
    public static StepToast of(Component text) {
        return step(text, "deepcharter.handbook.quest.toast");
    }

    /** The popup of a finished step that names the next one, whose line is {@code text}. Client thread. */
    public static StepToast naming(Component text) {
        return step(text, "deepcharter.handbook.quest.toast.next");
    }

    private static StepToast step(Component text, String head) {
        QuestMapTuning q = QuestMapTuning.current();
        return new StepToast(
                wrap(text, q.toastWidth()),
                Component.translatable(head),
                q.toastWidth(),
                q.toastHeight(),
                q.toastMillis());
    }

    /**
     * The slip of a spec sheet just offered: the same paper, placement and clearing as a step popup, smaller and
     * shorter-lived, with the item's name and the key that opens its sheet. Client thread.
     */
    public static StepToast specSlip(Component item, Component key) {
        QuestMapTuning q = QuestMapTuning.current();
        return new StepToast(
                wrap(Component.translatable("deepcharter.handbook.spec_slip.line", item, key), q.slipWidth()),
                Component.translatable("deepcharter.handbook.spec_slip.head"),
                q.slipWidth(),
                q.slipHeight(),
                q.slipMillis());
    }

    // lang-fit: step_popup
    private static List<String> wrap(Component text, int width) {
        Font font = Minecraft.getInstance().font;
        return font
                .getSplitter()
                .splitLines(Component.literal(text.getString()), lineWidth(width), Style.EMPTY)
                .stream()
                .map(FormattedText::getString)
                .toList();
    }

    private static int textLeft() {
        return HandbookScreenTuning.current().bindingWidth() / 2
                + QuestMapTuning.current().toastInset();
    }

    private static int lineWidth(int width) {
        return width - textLeft() - QuestMapTuning.current().toastInset();
    }

    private static int textTop() {
        return QuestMapTuning.current().cardHeadRule() + 3;
    }

    /**
     * Shows a popup for the steps just finished: each names the next open step ({@link NextStep}), or itself when
     * none is left to name, and steps that name the same one share a popup. Steps the client's chapters do not list
     * get none.
     */
    static void show(Minecraft client, List<Identifier> finished, Set<Identifier> completed) {
        if (client.getConnection() == null) {
            return;
        }
        List<List<HandbookChapter.Entry>> chapters =
                HandbookChapters.all(client.getConnection().registryAccess()).stream()
                        .map(chapter -> chapter.value().directives())
                        .toList();
        List<List<Identifier>> ids = chapters.stream()
                .map(chapter -> chapter.stream().map(HandbookChapter.Entry::id).toList())
                .toList();
        Map<Identifier, Component> texts = new HashMap<>();
        chapters.forEach(chapter -> chapter.forEach(entry -> texts.put(entry.id(), entry.text())));
        Set<Identifier> named = new HashSet<>();
        for (Identifier done : finished) {
            if (!texts.containsKey(done)) {
                continue;
            }
            Optional<Identifier> next = NextStep.after(ids, completed, done);
            if (next.isEmpty()) {
                client.gui.toastManager().addToast(of(texts.get(done)));
            } else if (named.add(next.get())) {
                client.gui
                        .toastManager()
                        .addToast(naming(Objects.requireNonNull(texts.get(next.get()), "a step of these chapters")));
            }
        }
    }

    /** Where a slip is and which column it is in; the column is not worked out from the rectangle, which two columns can share. */
    public record Placement(HudKeepClear.Rect slip, boolean right) {}

    /**
     * The top left of a {@code width} x {@code height} slip on a GUI {@code guiWidth} x {@code guiHeight}: against the left margin, at
     * the highest place that is clear of every rectangle of {@code avoid} by the tuned gap and inside the bottom margin; failing
     * that, the same against the right margin; empty when neither column has one.
     */
    public static Optional<Placement> place(
            int guiWidth, int guiHeight, int width, int height, List<HudKeepClear.Rect> avoid) {
        QuestMapTuning q = QuestMapTuning.current();
        if (width > guiWidth - 2 * q.toastMargin()) {
            return Optional.empty();
        }
        return inColumn(q.toastMargin(), guiHeight, width, height, avoid)
                .map(slip -> new Placement(slip, false))
                .or(() -> inColumn(guiWidth - q.toastMargin() - width, guiHeight, width, height, avoid)
                        .map(slip -> new Placement(slip, true)));
    }

    /** How the popup of {@code text} fits a GUI {@code guiWidth} x {@code guiHeight} with nothing else on it. */
    // test-seam: the lang-fit gate (#1559) measures every directive against the popup that shows it when done
    public static TextFit fit(Component text, int guiWidth, int guiHeight) {
        StepToast toast = of(text);
        int margin = QuestMapTuning.current().toastMargin();
        int over = Math.max(toast.width() - (guiWidth - 2 * margin), toast.height() - (guiHeight - 2 * margin));
        boolean placed = place(guiWidth, guiHeight, toast.width(), toast.height(), List.of())
                .isPresent();
        return new TextFit(
                placed ? Math.min(over, 0) : Math.max(over, 1),
                "a " + toast.width() + " x " + toast.height() + " popup inside the margins of a " + guiWidth + " x "
                        + guiHeight + " GUI");
    }

    private static Optional<HudKeepClear.Rect> inColumn(
            int left, int guiHeight, int width, int height, List<HudKeepClear.Rect> avoid) {
        QuestMapTuning q = QuestMapTuning.current();
        TreeSet<Integer> tops = new TreeSet<>(List.of(q.toastMargin()));
        for (HudKeepClear.Rect rect : avoid) {
            tops.add(rect.bottom() + q.toastGap());
        }
        for (int top : tops) {
            if (top + height > guiHeight - q.toastMargin()) {
                break;
            }
            HudKeepClear.Rect slip = new HudKeepClear.Rect("step popup", left, top, width, height);
            if (avoid.stream().noneMatch(rect -> rect.grow(q.toastGap()).overlaps(slip))) {
                return Optional.of(slip);
            }
        }
        return Optional.empty();
    }

    /**
     * Where the slip is, or empty when it found no clear place at its last frame or has not been placed for {@code toastStaleMillis}
     * (it was cleared or its time is up): a slip is placed again in every frame it is on screen.
     */
    public Optional<HudKeepClear.Rect> placement() {
        return Util.getMillis() - placedAtMillis <= QuestMapTuning.current().toastStaleMillis()
                ? Optional.ofNullable(placement)
                : Optional.empty();
    }

    /**
     * Whether the slip waits, without a limit: while a transmission is on screen (not a line of Hal's on the radio,
     * whose small panel it is placed clear of), and while the scanner's full view
     * covers the screen (#1507), so it shows once that closes.
     */
    private static boolean held() {
        return TransmissionOverlay.transmission().isPresent()
                || Minecraft.getInstance().gui.screen() instanceof ScannerViewScreen;
    }

    /**
     * Clears every popup on screen now (#1949): each slides out as if its time were up. One still waiting for a place
     * or behind a transmission is not on screen and shows later as usual. Client thread.
     */
    public static void dismissShown() {
        for (StepToast slip : List.copyOf(PLACED)) {
            if (slip.placement().isPresent()) {
                slip.dismissed = true;
                slip.visibility = Visibility.HIDE;
            }
        }
    }

    @Override
    public Visibility getWantedVisibility() {
        return visibility;
    }

    @Override
    public void update(ToastManager manager, long fullyVisibleForMs) {
        QuestMapTuning q = QuestMapTuning.current();
        long now = Util.getMillis();
        if (lastUpdateMillis >= 0 && held()) {
            heldMillis += now - lastUpdateMillis;
        } else if (lastUpdateMillis >= 0 && placement == null) {
            waitedMillis += now - lastUpdateMillis;
        }
        lastUpdateMillis = now;
        if (waitedMillis >= q.toastWaitMillis() && !gaveUp) {
            gaveUp = true;
            DeepCharter.LOGGER.info(
                    "A step popup found no place clear of the HUD in {} ms and was dropped: {}",
                    waitedMillis,
                    String.join(" ", lines));
        }
        visibility = !dismissed
                        && fullyVisibleForMs - waitedMillis - heldMillis
                                < millis * manager.getNotificationDisplayTimeMultiplier()
                        && waitedMillis < q.toastWaitMillis()
                ? Visibility.SHOW
                : Visibility.HIDE;
    }

    /** Slides in from the left edge in the left column, from the right edge in the right. Settles first: the manager asks for x before y. */
    @Override
    public float xPos(int guiWidth, float visiblePortion) {
        int margin = QuestMapTuning.current().toastMargin();
        if (settle() != null && inRightColumn) {
            return guiWidth - (width() + margin) * visiblePortion;
        }
        return margin - width() * (1 - visiblePortion);
    }

    /** Puts the slip where it is clear of the HUD and of the slips already put this frame, and says so in {@link #placement()}. */
    @Override
    public float yPos(int firstSlotIndex) {
        HudKeepClear.Rect slip = settle();
        return slip == null ? 0 : slip.y();
    }

    /** Works out {@link #placement} for this frame and records it; null when there is no place, in which case nothing is drawn. */
    private HudKeepClear.@Nullable Rect settle() {
        Minecraft client = Minecraft.getInstance();
        int guiWidth = client.getWindow().getGuiScaledWidth();
        int guiHeight = client.getWindow().getGuiScaledHeight();
        List<HudKeepClear.Rect> avoid = HudKeepClear.rects(client, guiWidth, guiHeight);
        PLACED.removeIf(other -> other == this || other.placement().isEmpty());
        PLACED.forEach(other -> other.placement().ifPresent(avoid::add));
        Optional<Placement> placed = held() ? Optional.empty() : place(guiWidth, guiHeight, width(), height(), avoid);
        placement = placed.map(Placement::slip).orElse(null);
        inRightColumn = placed.map(Placement::right).orElse(false);
        placedAtMillis = Util.getMillis();
        if (placement != null) {
            PLACED.add(this);
        }
        return placement;
    }

    @Override
    public int width() {
        return width;
    }

    /** At least the tuned height; taller when the lines and the space under them need it. */
    @Override
    public int height() {
        QuestMapTuning q = QuestMapTuning.current();
        int lineHeight = Minecraft.getInstance().font.lineHeight + 1;
        return Math.max(minHeight, textTop() + lines.size() * lineHeight - 1 + q.cardBottomPad());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, Font font, long fullyVisibleForMs) {
        if (placement != null) {
            draw(graphics, font);
        }
    }

    /** The slip at the origin of {@code graphics}, which the toast manager has moved to where {@link #yPos} and {@link #xPos} put it. */
    public void draw(GuiGraphicsExtractor graphics, Font font) {
        HandbookScreenTuning t = HandbookScreenTuning.current();
        QuestMapTuning q = QuestMapTuning.current();
        int w = width();
        int h = height();
        graphics.fill(0, 0, w, h, t.paperColor());
        PaperDraw.ruledLines(graphics, 0, w, q.cardRuleTop(), h - q.cardRuleBottom());
        graphics.fill(0, 0, t.bindingWidth() / 2, h, t.bindingColor());
        PaperDraw.border(graphics, 0, 0, w, h, Colors.opaque(t.paperEdgeColor()));
        int left = textLeft();
        graphics.text(
                font,
                PaperDraw.ink(head, t.faintInkColor()),
                left,
                q.cardHeadTop(),
                Colors.opaque(t.faintInkColor()),
                false);
        // The key that clears it (#1949), at the right of the head, in the player's binding; left out when a long
        // binding would run into the head.
        Component cue = Component.translatable(
                "deepcharter.handbook.toast.dismiss", TransmissionDismissKeys.DISMISS.getTranslatedKeyMessage());
        int cueX = w - q.toastInset() - font.width(cue);
        if (cueX >= left + font.width(head) + font.width(" ")) {
            graphics.text(
                    font,
                    PaperDraw.ink(cue, t.faintInkColor()),
                    cueX,
                    q.cardHeadTop(),
                    Colors.opaque(t.faintInkColor()),
                    false);
        }
        graphics.fill(1, q.cardHeadRule(), w - 1, q.cardHeadRule() + 1, t.stampColor());
        int y = textTop();
        for (String line : lines) {
            graphics.text(
                    font,
                    PaperDraw.ink(Component.literal(line), t.inkColor()),
                    left,
                    y,
                    Colors.opaque(t.inkColor()),
                    false);
            y += font.lineHeight + 1;
        }
    }
}
