package io.github.pkeppeler.deepcharter.client.handbook;

import io.github.pkeppeler.deepcharter.client.theme.Colors;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.HandbookVisibility;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * The quest map of one chapter: its directives as a flowchart of ink-outlined boxes on the paper, the chapters after it
 * as black redaction bars while they are still classified, and the index card of the step the player picked. This class
 * lays out and draws; the screen owns the state. Layout is in map pixels from the flowchart's top left corner. Every
 * colour and length is in {@link HandbookScreenTuning} and {@link QuestMapTuning}.
 */
final class QuestMap {
    private QuestMap() {}

    /** A box in map pixels. */
    record Rect(int x, int y, int w, int h) {
        int right() {
            return x + w;
        }

        int bottom() {
            return y + h;
        }

        int centerX() {
            return x + w / 2;
        }

        int centerY() {
            return y + h / 2;
        }

        boolean contains(double px, double py) {
            return px >= x && px < right() && py >= y && py < bottom();
        }
    }

    /**
     * What a chapter's map shows: the chapter, and whether redaction bars close the map, because a chapter after this
     * one is still classified.
     */
    record Model(HandbookPage.Chapter main, boolean bars) {}

    /** Where everything of a {@link Model} sits, in map pixels: the stamp by its centre, if there are bars for it. */
    record Layout(int columns, int boxWidth, List<Rect> main, List<Rect> bars, int stampX, int stampY, int height) {
        /** The index of the main step under map point ({@code x}, {@code y}), or -1. */
        int stepAt(double x, double y) {
            for (int i = 0; i < main.size(); i++) {
                if (main.get(i).contains(x, y)) {
                    return i;
                }
            }
            return -1;
        }
    }

    /** The map of chapter {@code number}, which must have a chapter page. */
    static Model model(Map<Integer, HandbookPage.Chapter> chapters, int number) {
        HandbookPage.Chapter main = chapters.get(number);
        if (main == null) {
            throw new IllegalArgumentException("chapter " + number + " has no chapter page");
        }
        HandbookPage.Chapter next = chapters.get(number + 1);
        HandbookPage.Chapter after = chapters.get(number + 2);
        boolean bars = (next != null && next.visibility() == HandbookVisibility.CLASSIFIED)
                || (after != null && after.visibility() == HandbookVisibility.CLASSIFIED);
        return new Model(main, bars);
    }

    /** The first directive of {@code chapter} not yet done, which the player circles: the step they are on. Null when all are done. */
    static HandbookChapter.@Nullable Entry current(HandbookPage.Chapter chapter) {
        return chapter.chapter().directives().stream()
                .filter(entry -> !chapter.completed().contains(entry.id()))
                .findFirst()
                .orElse(null);
    }

    /** The step whose card shows: the one the player picked, else the current step, else the first. */
    static HandbookChapter.Entry shown(HandbookPage.Chapter chapter, @Nullable Identifier picked) {
        List<HandbookChapter.Entry> steps = chapter.chapter().directives();
        if (picked != null) {
            for (HandbookChapter.Entry entry : steps) {
                if (entry.id().equals(picked)) {
                    return entry;
                }
            }
        }
        HandbookChapter.Entry current = current(chapter);
        return current != null ? current : steps.getFirst();
    }

    /**
     * Lays {@code model} out in a map {@code mapWidth} wide: the steps in rows of as many as show every label whole,
     * open or done, and the redaction bars, in the room beside the last row or, when it is full, below it. Nothing is
     * scaled. Of the rows that stay within {@code availableHeight}, with room for stamped bars whether or not there are
     * any, those that cut the labels least are taken; when none does, those with the most steps.
     */
    static Layout layout(Font font, int mapWidth, int availableHeight, Model model) {
        QuestMapTuning q = QuestMapTuning.current();
        int barsRoom = q.aheadGap() + font.lineHeight / 2 + q.stampYOffset() + q.stampReach();
        int most = mostColumns(mapWidth);
        Layout best = layout(font, mapWidth, model, most);
        int leastCut = Integer.MAX_VALUE;
        for (int columns = most; columns > 0 && leastCut > 0; columns--) {
            Layout layout = layout(font, mapWidth, model, columns);
            int cut = model.main().chapter().directives().stream()
                    .mapToInt(step -> cutHeight(font, step.text(), layout.boxWidth()))
                    .sum();
            if (layout.main().getLast().bottom() + barsRoom <= availableHeight && cut < leastCut) {
                best = layout;
                leastCut = cut;
            }
        }
        return best;
    }

    private static Layout layout(Font font, int mapWidth, Model model, int columns) {
        QuestMapTuning q = QuestMapTuning.current();
        int boxWidth = (mapWidth - q.stepGap() * (columns - 1)) / columns;
        List<Rect> main = grid(model.main().chapter().directives().size(), columns, boxWidth);
        Rect last = main.getLast();
        if (!model.bars()) {
            return new Layout(columns, boxWidth, main, List.of(), 0, 0, last.bottom());
        }
        int taken = main.size() % columns;
        int left = taken * (boxWidth + q.stepGap());
        int barsY = taken > 0 ? last.centerY() - font.lineHeight / 2 : last.bottom() + q.aheadGap();
        int[] percents = {q.redactionBarPercent1(), q.redactionBarPercent2(), q.redactionBarPercent3()};
        List<Rect> bars = new ArrayList<>();
        for (int i = 0; i < Math.min(columns - taken, percents.length); i++) {
            bars.add(new Rect(
                    left + i * (boxWidth + q.stepGap()), barsY, boxWidth * percents[i] / 100, font.lineHeight));
        }
        int stampX = taken > 0 ? (left + mapWidth) / 2 : boxWidth * q.stampXPercent() / 100;
        int stampY = bars.getFirst().centerY() + (taken > 0 ? 0 : q.stampYOffset());
        return new Layout(
                columns,
                boxWidth,
                main,
                List.copyOf(bars),
                stampX,
                stampY,
                Math.max(
                        last.bottom(),
                        isStamped(model)
                                ? stampY + q.stampReach()
                                : bars.getFirst().bottom()));
    }

    /**
     * How many steps at most a map {@code mapWidth} wide puts in a row: fewer than the tuned most on a narrow sheet.
     */
    private static int mostColumns(int mapWidth) {
        QuestMapTuning q = QuestMapTuning.current();
        return Math.max(1, Math.min(q.stepColumns(), (mapWidth + q.stepGap()) / (q.stepMinWidth() + q.stepGap())));
    }

    /** How many pixels of {@code directive} a clickable box {@code boxWidth} wide cuts, open or done. */
    private static int cutHeight(Font font, Component directive, int boxWidth) {
        return Math.max(
                0,
                Math.max(
                        stepOverflow(font, stepText(directive, false), boxWidth),
                        stepOverflow(font, stepText(directive, true), boxWidth)));
    }

    /** How wide a line of step text is in a box {@code boxWidth} wide; a {@code clickable} box leaves the cue room. */
    static int stepTextWidth(int boxWidth, boolean clickable) {
        return boxWidth - 2 * QuestMapTuning.current().stepTextInset() - (clickable ? ClickCue.width() : 0);
    }

    private static List<Rect> grid(int count, int columns, int boxWidth) {
        QuestMapTuning q = QuestMapTuning.current();
        List<Rect> boxes = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            boxes.add(new Rect(
                    i % columns * (boxWidth + q.stepGap()), i / columns * q.stepPitch(), boxWidth, q.stepHeight()));
        }
        return List.copyOf(boxes);
    }

    /**
     * Draws the flowchart with its origin at ({@code originX}, {@code originY}), clipped to {@code clip}, in screen
     * pixels. When {@code clickable}, a click picks a step, so each carries the {@link ClickCue}; step {@code hovered}
     * (-1 for none) is the one under the mouse.
     */
    static void drawChart(
            GuiGraphicsExtractor graphics,
            Font font,
            Model model,
            Layout layout,
            int originX,
            int originY,
            Rect clip,
            Component classified,
            boolean clickable,
            int hovered) {
        HandbookScreenTuning t = HandbookScreenTuning.current();
        QuestMapTuning q = QuestMapTuning.current();
        graphics.enableScissor(clip.x(), clip.y(), clip.right(), clip.bottom());
        graphics.pose().pushMatrix();
        graphics.pose().translate(originX, originY);
        boolean full = model.main().visibility() == HandbookVisibility.FULL;
        int ink = full ? t.inkColor() : t.faintInkColor();
        List<HandbookChapter.Entry> steps = model.main().chapter().directives();
        for (int i = 0; i < steps.size(); i++) {
            HandbookChapter.Entry step = steps.get(i);
            String text = full
                    ? stepText(step.text(), model.main().completed().contains(step.id()))
                    : step.text().getString();
            stepBox(graphics, font, layout.main().get(i), text, ink, clickable, i == hovered);
        }
        connect(graphics, layout.main(), layout.columns(), ink);
        HandbookChapter.Entry current = full ? current(model.main()) : null;
        if (current != null) {
            Rect box = layout.main().get(steps.indexOf(current));
            PaperDraw.loop(
                    graphics,
                    box.x() - q.loopPadLeft(),
                    box.y() - q.loopPadTop(),
                    box.right() + q.loopPadRight(),
                    box.bottom() + q.loopPadBottom(),
                    q.loopRadius(),
                    Colors.opaque(t.inkColor()));
        }
        drawBars(graphics, font, layout, isStamped(model) ? classified : null);
        graphics.pose().popMatrix();
        graphics.disableScissor();
    }

    /** Whether the bars carry the stamp: not over a text, which it would draw the eye from. */
    private static boolean isStamped(Model model) {
        return model.main().parts().isEmpty();
    }

    private static void drawBars(GuiGraphicsExtractor graphics, Font font, Layout layout, @Nullable Component stamp) {
        if (layout.bars().isEmpty()) {
            return;
        }
        HandbookScreenTuning t = HandbookScreenTuning.current();
        QuestMapTuning q = QuestMapTuning.current();
        List<Rect> bars = layout.bars();
        for (Rect bar : bars) {
            graphics.fill(bar.x(), bar.y(), bar.right(), bar.bottom(), t.redactionColor());
        }
        for (int i = 1; i < bars.size(); i++) {
            Rect a = bars.get(i - 1);
            Rect b = bars.get(i);
            graphics.fill(a.right(), a.centerY(), b.x(), a.centerY() + 1, t.redactionColor());
        }
        Rect last = layout.main().getLast();
        if (bars.getFirst().x() >= last.right()) {
            graphics.fill(last.right(), last.centerY(), bars.getFirst().x(), last.centerY() + 1, t.redactionColor());
        } else {
            int dropX = last.x() + layout.boxWidth() * q.dropLinkPercent() / 100;
            graphics.fill(dropX, last.bottom(), dropX + 1, bars.getFirst().y(), t.redactionColor());
        }
        if (stamp != null) {
            PaperDraw.stamp(
                    graphics,
                    font,
                    stamp,
                    layout.stampX(),
                    layout.stampY(),
                    q.classifiedStampDegrees(),
                    t.stampColor());
        }
    }

    /**
     * A step: a one-pixel box in {@code color} with its text, cut with dots after {@link
     * QuestMapTuning#stepMaxLines()} lines. A {@code clickable} step carries the {@link ClickCue}, lit when {@code
     * hovered}, and its text leaves the cue room.
     */
    private static void stepBox(
            GuiGraphicsExtractor graphics,
            Font font,
            Rect box,
            String text,
            int color,
            boolean clickable,
            boolean hovered) {
        QuestMapTuning q = QuestMapTuning.current();
        if (clickable) {
            ClickCue.draw(graphics, box.x(), box.y(), box.right(), box.bottom(), hovered);
        }
        PaperDraw.border(graphics, box.x(), box.y(), box.right(), box.bottom(), Colors.opaque(color));
        int y = box.y() + 2;
        // lang-fit: quest_step
        for (String line : clip(font, text, stepTextWidth(box.w(), clickable), q.stepMaxLines())) {
            graphics.text(
                    font,
                    PaperDraw.ink(Component.literal(line), color),
                    box.x() + q.stepTextInset(),
                    y,
                    Colors.opaque(color),
                    false);
            y += linePitch(font);
        }
    }

    /** A step's text on a chart a player can read: the directive after its done or open box. */
    static String stepText(Component directive, boolean done) {
        return Component.translatable(
                        done
                                ? "deepcharter.handbook.chapter.directive.done"
                                : "deepcharter.handbook.chapter.directive.open",
                        directive)
                .getString();
    }

    /** How many pixels {@code text} runs past the lines a clickable step box {@code boxWidth} wide shows of it. */
    static int stepOverflow(Font font, String text, int boxWidth) {
        int lines = wrap(font, text, stepTextWidth(boxWidth, true)).size();
        return (lines - QuestMapTuning.current().stepMaxLines()) * linePitch(font);
    }

    private static int linePitch(Font font) {
        return font.lineHeight + 1;
    }

    private static List<String> wrap(Font font, String text, int width) {
        List<String> lines = new ArrayList<>();
        for (FormattedText line : font.getSplitter().splitLines(Component.literal(text), width, Style.EMPTY)) {
            lines.add(line.getString());
        }
        return lines;
    }

    /** {@code text} wrapped to {@code width}, in at most {@code maxLines} lines, the last ending in dots when cut. */
    static List<String> clip(Font font, String text, int width, int maxLines) {
        List<String> lines = wrap(font, text, width);
        if (lines.size() <= maxLines) {
            return lines;
        }
        String rest = String.join(" ", lines.subList(maxLines - 1, lines.size()));
        List<String> clipped = new ArrayList<>(lines.subList(0, maxLines - 1));
        clipped.add(font.plainSubstrByWidth(rest, width - font.width("...")).stripTrailing() + "...");
        return clipped;
    }

    /**
     * An arrow from each step to the one after it: along a row, and from the last box of a row, by an elbow between the
     * rows, to the first box of the next.
     */
    private static void connect(GuiGraphicsExtractor graphics, List<Rect> boxes, int columns, int color) {
        QuestMapTuning q = QuestMapTuning.current();
        int ink = Colors.opaque(color);
        for (int i = 0; i + 1 < boxes.size(); i++) {
            Rect from = boxes.get(i);
            Rect to = boxes.get(i + 1);
            if (from.y() == to.y()) {
                PaperDraw.arrow(
                        graphics,
                        new int[][] {{from.right(), from.centerY()}, {to.x() - 1, from.centerY()}},
                        ink,
                        q.arrowHeadSize(),
                        0,
                        0);
            }
        }
        for (int rowEnd = columns - 1; rowEnd + 1 < boxes.size(); rowEnd += columns) {
            Rect from = boxes.get(rowEnd);
            Rect to = boxes.get(rowEnd + 1);
            // High enough that the head stands clear below the level line, with a pixel of shaft between them.
            int level = Math.max(from.bottom(), to.y() - q.arrowHeadSize() - 3);
            int[][] path = from.centerX() == to.centerX()
                    ? new int[][] {{from.centerX(), from.bottom()}, {to.centerX(), to.y() - 1}}
                    : new int[][] {
                        {from.centerX(), from.bottom()},
                        {from.centerX(), level},
                        {to.centerX(), level},
                        {to.centerX(), to.y() - 1}
                    };
            PaperDraw.arrow(graphics, path, ink, q.arrowHeadSize(), 0, 0);
        }
    }

    /**
     * One slot on the card: where its icon sits, how many the step asks for and what the player holds. A slot of
     * several {@code items} is an any-of: its icon shows each in turn ({@link #shown}) and its count is shared. Its
     * {@code hit} box, which a click and the mouse both answer to, runs from the icon past the count to the end of the
     * {@link ClickCue}.
     */
    record CardItem(List<Item> items, Rect box, Rect hit, int have, int need) {
        /** The item the icon shows {@code ticks} ticks into the screen's life: the alternatives, one per cycle. */
        Item shown(int ticks) {
            return items.get(ticks / Math.max(1, QuestMapTuning.current().cycleTicks()) % items.size());
        }

        boolean any() {
            return items.size() > 1;
        }
    }

    /**
     * The index card of a step, in screen pixels: its box, the link to its text, if it has one, and each target item.
     */
    record Card(Rect box, int stepNumber, @Nullable Rect link, List<CardItem> items) {
        /** The item whose hit box holds screen point ({@code x}, {@code y}), or null. */
        @Nullable
        CardItem itemAt(double x, double y) {
            for (CardItem item : items) {
                if (item.hit().contains(x, y)) {
                    return item;
                }
            }
            return null;
        }
    }

    /** The left edge of the index card on a sheet that ends at {@code paperRight}. */
    static int cardLeft(int paperRight) {
        QuestMapTuning q = QuestMapTuning.current();
        return paperRight - q.cardRightInset() - q.cardWidth();
    }

    /**
     * Lays out the card of {@code step}, the {@code number}th of its chapter, hanging off the top right corner of a sheet at
     * ({@code paperRight}, {@code paperTop}). {@code have} counts what the player holds of an item; a step that is {@code done}
     * shows every target as met, whatever the player holds now.
     */
    static Card card(
            Font font,
            HandbookChapter.Entry step,
            int number,
            int paperRight,
            int paperTop,
            @Nullable String link,
            boolean done,
            java.util.function.ToIntFunction<Item> have) {
        QuestMapTuning q = QuestMapTuning.current();
        int w = q.cardWidth();
        int x = cardLeft(paperRight);
        int y = Math.max(q.cardMinY(), paperTop + q.cardTop());
        int textWidth = w - 2 * q.cardInset() - 2;
        int lines = font.split(PaperDraw.ink(step.text(), 0), textWidth).size();
        List<CardItem> items = new ArrayList<>();
        int itemsTop = y + q.cardTextTop() + lines * (font.lineHeight + 1) + q.cardItemsGap();
        int rowStart = x + q.cardItemInset();
        int rowEnd = x + w - q.cardItemInset();
        int itemX = rowStart;
        int rows = 0;
        for (HandbookChapter.TargetSlot target : step.targets()) {
            List<Item> slotItems = target.items();
            if (slotItems.isEmpty()) {
                continue;
            }
            int held = done ? target.count() : slotItems.stream().mapToInt(have).sum();
            int line = q.itemCountGap() + font.width(countLabel(held, target.count(), 0));
            if (slotItems.size() > 1) {
                line += q.anyCueGap() + font.width(anyLabel(0));
            }
            int hitWidth = q.itemIconSize() + line + q.itemCountGap() + ClickCue.width();
            // Items run left to right by their hit boxes, and wrap before one would pass the card's edge.
            if (rows == 0 || (itemX > rowStart && itemX + hitWidth > rowEnd)) {
                itemX = rowStart;
                rows++;
            }
            int itemY = itemsTop + (rows - 1) * q.cardItemRow();
            items.add(new CardItem(
                    slotItems,
                    new Rect(itemX, itemY, q.itemIconSize(), q.itemIconSize()),
                    new Rect(itemX, itemY, hitWidth, q.itemIconSize()),
                    held,
                    target.count()));
            itemX += hitWidth + q.cardItemGap();
        }
        int h = q.cardTextTop() + lines * (font.lineHeight + 1) + rows * q.cardItemRow() + q.cardBottomPad();
        Rect linkBox = null;
        if (link != null) {
            int linkWidth = font.width(PaperDraw.ink(Component.literal(link), 0));
            linkBox = new Rect(
                    x + w - q.cardInset() - 2 - linkWidth, y + q.cardHeadTop(), linkWidth, font.lineHeight + 2);
        }
        return new Card(new Rect(x, y, w, h), number, linkBox, List.copyOf(items));
    }

    /** An item's count on a card, what the player has of what the step needs, in {@code color}. */
    private static Component countLabel(int have, int need, int color) {
        return PaperDraw.ink(Component.literal(have + "/" + need), color);
    }

    /** The cue after the count of an item any one of several satisfies, in {@code color}. */
    private static Component anyLabel(int color) {
        return PaperDraw.ink(Component.translatable("deepcharter.handbook.quest.any"), color);
    }

    /**
     * Draws {@code card}. Each item carries the {@link ClickCue} over its hit box: live when {@code opens}, since a
     * click then opens its recipe, and lit on item {@code hovered}, null when the mouse is on none; disabled otherwise.
     */
    static void drawCard(
            GuiGraphicsExtractor graphics,
            Font font,
            Card card,
            HandbookChapter.Entry step,
            Component stepLabel,
            @Nullable String link,
            int ticks,
            boolean opens,
            @Nullable CardItem hovered) {
        HandbookScreenTuning t = HandbookScreenTuning.current();
        QuestMapTuning q = QuestMapTuning.current();
        Rect box = card.box();
        int shadow = t.shadowOffset();
        graphics.fill(box.x() + shadow, box.y() + shadow, box.right() + shadow, box.bottom() + shadow, t.shadowColor());
        graphics.fill(box.x(), box.y(), box.right(), box.bottom(), t.paperColor());
        PaperDraw.ruledLines(
                graphics, box.x(), box.right(), box.y() + q.cardRuleTop(), box.bottom() - q.cardRuleBottom());
        PaperDraw.border(graphics, box.x(), box.y(), box.right(), box.bottom(), Colors.opaque(t.paperEdgeColor()));
        graphics.text(
                font,
                PaperDraw.ink(stepLabel, t.faintInkColor()),
                box.x() + q.cardInset(),
                box.y() + q.cardHeadTop(),
                Colors.opaque(t.faintInkColor()),
                false);
        Rect linkBox = card.link();
        if (link != null && linkBox != null) {
            graphics.text(
                    font,
                    PaperDraw.ink(Component.literal(link), t.inkColor()),
                    linkBox.x(),
                    linkBox.y(),
                    Colors.opaque(t.inkColor()),
                    false);
            graphics.fill(
                    linkBox.x(),
                    linkBox.y() + font.lineHeight,
                    linkBox.right(),
                    linkBox.y() + font.lineHeight + 1,
                    t.inkColor());
        }
        graphics.fill(
                box.x() + 1,
                box.y() + q.cardHeadRule(),
                box.right() - 1,
                box.y() + q.cardHeadRule() + 1,
                t.stampColor());
        PaperDraw.wrapped(
                graphics,
                font,
                step.text(),
                box.x() + q.cardInset(),
                box.y() + q.cardTextTop(),
                box.w() - 2 * q.cardInset() - 2,
                t.inkColor());
        for (CardItem item : card.items()) {
            Rect icon = item.box();
            Rect hit = item.hit();
            if (opens) {
                ClickCue.draw(graphics, hit.x(), hit.y(), hit.right(), hit.bottom(), item.equals(hovered));
            } else {
                ClickCue.drawDisabled(graphics, hit.right(), hit.y(), hit.bottom());
            }
            graphics.fakeItem(new ItemStack(item.shown(ticks)), icon.x(), icon.y());
            boolean met = item.have() >= item.need();
            int color = met ? t.faintInkColor() : t.inkColor();
            Component count = countLabel(item.have(), item.need(), color);
            int textX = icon.right() + q.itemCountGap();
            graphics.text(font, count, textX, icon.y() + q.itemCountTop(), Colors.opaque(color), false);
            if (item.any()) {
                graphics.text(
                        font,
                        anyLabel(t.faintInkColor()),
                        textX + font.width(count) + q.anyCueGap(),
                        icon.y() + q.itemCountTop(),
                        Colors.opaque(t.faintInkColor()),
                        false);
            }
            if (met) {
                int strikeY = icon.y() + q.itemCountTop() + font.lineHeight / 2 - q.strikeLift();
                graphics.fill(icon.right() + 1, strikeY, textX + font.width(count), strikeY + 1, Colors.opaque(color));
            }
        }
    }
}
