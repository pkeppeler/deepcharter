package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.handbook.VanillaToasts;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.ui.CrtDraw;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.PlaceMarker;
import io.github.pkeppeler.deepcharter.client.ui.mixin.HudOverlayAccess;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import org.jspecify.annotations.Nullable;

/**
 * Vanilla's line above the item bar, moved while the pod's readout is where it would be drawn (#2557, ADR 0284): the
 * cockpit's plate, or the plain readout without a cockpit; or the navigator's sonar scope with its lines (#928), which
 * reaches the row on a small GUI; or chat (#2770), where {@link ChatKeepsClear} has moved it out of vanilla's place, or
 * in that place too aboard a pod, where it can reach the row. The line is up for three seconds, so the line steps
 * aside: up, to the nearest place clear of the HUD, wrapped where it is too wide for it. Where no place is clear of
 * chat it lies over chat, on a backing. Everywhere else vanilla draws it.
 */
public final class ActionBarStepsAside {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "action_bar_aside");
    /** Where vanilla draws the text's top, up from the bottom of the GUI. */
    private static final int TEXT_ABOVE = 72;
    /** What the text's backdrop reaches past it, on every side. */
    private static final int BACKDROP = 2;
    /** The room a moved line leaves the readout and the scope: with none it lies on the panel's edge (#2630). */
    private static final int GAP = 4;
    /** The least width the line is wrapped to: narrower and it is a column of single words. */
    private static final int LEAST_WIDTH = 80;
    /** Asks {@link PlaceMarker#gauges} for all of the HUD: the line registers no part of its own. */
    private static final HudKeepClear.Source NONE = (client, guiWidth, guiHeight, into) -> {};

    /** The place chosen for the line that is up, kept for as long as nothing covers it. */
    private static @Nullable Held held;

    /** The last search that found no place: it is not run again until something it looked at changes. */
    private static @Nullable Search nowhere;

    /** Where this frame puts the line, worked out once when vanilla's turn comes and drawn after chat. */
    private static Optional<Placed> frame = Optional.empty();

    private ActionBarStepsAside() {}

    /**
     * The place chosen for {@code line} on a GUI {@code guiWidth} x {@code guiHeight}, and what it lay over when
     * chosen, which is nothing but on a GUI with no clear place.
     */
    private record Held(Component line, int guiWidth, int guiHeight, Placed placed, Set<String> over) {}

    /** What a search for a place looks at. */
    private record Search(
            Component line,
            int guiWidth,
            int guiHeight,
            List<HudKeepClear.Rect> avoid,
            Optional<HudKeepClear.Rect> chat,
            List<HudKeepClear.Rect> covers) {}

    /** Where the moved line is drawn: its wrapped rows, the box of their backdrops, and what is filled behind. */
    private record Placed(List<Component> rows, HudKeepClear.Rect box, HudKeepClear.Rect backing) {}

    static void init() {
        // hud-top-ok: the line places itself clear of the rest, HudTop's margin strip included
        // keep-clear-ok: the line steps round the rest, popups among them, and is gone in three seconds; a popup that
        // comes after it moves it
        HudElementRegistry.replaceElement(VanillaHudElements.OVERLAY_MESSAGE, ActionBarStepsAside::inPlace);
        // Chat is drawn after vanilla's line and can fill the whole column, so the moved line is drawn after chat.
        // keep-clear-ok: the same line as above, where it has moved to
        HudElementRegistry.attachElementAfter(VanillaHudElements.CHAT, ID, ActionBarStepsAside::moved);
    }

    /** The line where vanilla draws it: left to vanilla unless it has moved. */
    private static HudElement inPlace(HudElement vanilla) {
        return (graphics, deltaTracker) -> {
            frame = placed(Minecraft.getInstance(), graphics.guiWidth(), graphics.guiHeight());
            if (frame.isEmpty()) {
                vanilla.extractRenderState(graphics, deltaTracker);
            }
        };
    }

    private static void moved(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        Optional<Placed> placed = frame;
        if (placed.isEmpty()) {
            return;
        }
        HudOverlayAccess hud = (HudOverlayAccess) client.gui.hud;
        // Vanilla's own fade and colour.
        float left = hud.deepcharter$overlayMessageTime() - deltaTracker.getGameTimeDeltaPartialTick(false);
        int alpha = Math.min(255, (int) (left * 255f / 20f));
        if (alpha <= 0) {
            return;
        }
        int color = hud.deepcharter$animatesOverlayColor()
                ? Mth.hsvToArgb(left / 50f, 0.7f, 0.6f, alpha)
                : ARGB.white(alpha);
        graphics.nextStratum();
        HudKeepClear.Rect box = placed.get().box();
        int back = HudLook.current().movedLineBackColor();
        // Opaque until vanilla's fade, so no letter of chat reads through it.
        HudKeepClear.Rect band = placed.get().backing();
        graphics.fill(band.x(), band.y(), band.right(), band.bottom(), ARGB.multiplyAlpha(back, alpha / 255f));
        int edge = ARGB.multiplyAlpha(HudLook.current().movedLineEdgeColor(), alpha / 255f);
        CrtDraw.border(graphics, band.x(), band.y(), band.right(), band.bottom(), edge);
        int y = box.y() + BACKDROP;
        for (Component row : placed.get().rows()) {
            int width = client.font.width(row);
            graphics.text(client.font, row, box.x() + (box.width() - width) / 2, y, color);
            y += rowPitch(client.font);
        }
    }

    /** Where the line vanilla holds now is moved to; empty while it holds none, or vanilla draws it. */
    private static Optional<Placed> placed(Minecraft client, int guiWidth, int guiHeight) {
        HudOverlayAccess hud = (HudOverlayAccess) client.gui.hud;
        Component line = hud.deepcharter$overlayMessage();
        if (line == null || hud.deepcharter$overlayMessageTime() <= 0) {
            held = null;
            return Optional.empty();
        }
        return placed(client, guiWidth, guiHeight, line);
    }

    private static int rowPitch(Font font) {
        return font.lineHeight + 2 * BACKDROP;
    }

    /**
     * Where {@code line} goes on a GUI {@code guiWidth} x {@code guiHeight}; empty where vanilla's place is clear of
     * the readout and the scope. A moved line stays where it was put while it is up, so it never jumps under the eye: a
     * place is chosen again only when something comes to cover it.
     */
    private static Optional<Placed> placed(Minecraft client, int guiWidth, int guiHeight, Component line) {
        // These first: with none of them, which is nearly every line on foot, there is nothing more to work out.
        // On foot, chat in vanilla's own place is not one: vanilla keeps it and the line apart. Aboard a pod it can
        // reach the line there too, on the smallest GUI.
        boolean chatInTheWay = ChatKeepsClear.shift() > 0
                || (client.player != null && client.player.getVehicle() instanceof PodEntity);
        Optional<HudKeepClear.Rect> besideChat =
                chatInTheWay ? ChatKeepsClear.showing(client, guiHeight) : Optional.empty();
        Optional<HudKeepClear.Rect> plate = CockpitHud.plate(client, guiWidth, guiHeight);
        Optional<HudKeepClear.Rect> readout = plate.or(() -> PodStatusHud.box(client, guiWidth, guiHeight));
        Optional<HudKeepClear.Rect> scope = SonarHud.box(client, guiHeight);
        List<HudKeepClear.Rect> covers =
                Stream.concat(readout.stream(), scope.stream()).toList();
        Held kept = held;
        boolean same = kept != null
                && kept.guiWidth() == guiWidth
                && kept.guiHeight() == guiHeight
                && kept.line().equals(line);
        // A line already moved is kept in its place when what it stepped aside from goes. The same words sent anew are
        // another line: vanilla holds another object then.
        boolean stillUp = kept != null && same && kept.line() == line;
        if (!stillUp && covers.isEmpty() && besideChat.isEmpty()) {
            held = null;
            return Optional.empty();
        }
        // Whether the line's place is taken goes by the whole readout: where it has given way, chat is there.
        Optional<HudKeepClear.Rect> taken = readout.isEmpty()
                ? readout
                : plate.or(() -> PodStatusHud.wholeBox(client, guiWidth, guiHeight))
                        .map(whole -> whole.grow(GAP));
        HudKeepClear.Rect own = new HudKeepClear.Rect(
                "action bar",
                (guiWidth - client.font.width(line)) / 2 - BACKDROP,
                guiHeight - TEXT_ABOVE - BACKDROP,
                client.font.width(line) + 2 * BACKDROP,
                rowPitch(client.font));
        boolean covered =
                Stream.of(taken, scope, besideChat).flatMap(Optional::stream).anyMatch(own::overlaps);
        if (!same && !covered) {
            held = null;
            return Optional.empty();
        }
        List<HudKeepClear.Rect> avoid = PlaceMarker.gauges(client, guiWidth, guiHeight, NONE);
        avoid.addAll(VanillaToasts.stepPopups(client));
        // Listed here too: with the chat open the scope keeps nothing clear of itself.
        avoid.addAll(covers);
        Optional<HudKeepClear.Rect> chat = ChatKeepsClear.showing(client, guiHeight);
        if (kept != null && same && kept.over().containsAll(over(kept.placed().box(), avoid))) {
            // The object vanilla holds now, so the place is still this line's when its cover goes.
            held = new Held(line, guiWidth, guiHeight, kept.placed(), kept.over());
            return Optional.of(backed(client, guiWidth, guiHeight, kept.placed(), chat, avoid));
        }
        held = null;
        if (!covered) {
            return Optional.empty();
        }
        Search search = new Search(line, guiWidth, guiHeight, List.copyOf(avoid), chat, covers);
        if (search.equals(nowhere)) {
            return Optional.empty();
        }
        Optional<Placed> found = chosen(client, line, avoid, chat, covers, guiWidth, guiHeight, own.bottom());
        nowhere = found.isEmpty() ? search : null;
        found.ifPresent(placed -> held = new Held(line, guiWidth, guiHeight, placed, over(placed.box(), avoid)));
        return found.map(placed -> backed(client, guiWidth, guiHeight, placed, chat, avoid));
    }

    /** The names of the parts of {@code avoid} that {@code box} lies over. */
    private static Set<String> over(HudKeepClear.Rect box, List<HudKeepClear.Rect> avoid) {
        return avoid.stream().filter(box::overlaps).map(HudKeepClear.Rect::what).collect(Collectors.toSet());
    }

    /**
     * The best place there is: clear of the HUD and chat; else clear of the HUD, over chat; else, on a small GUI full
     * of popups and panels, clear of what the pilot flies by alone, which the line may then lie over for its three
     * seconds. Never back over {@code covers}, what it stepped aside from.
     */
    private static Optional<Placed> chosen(
            Minecraft client,
            Component line,
            List<HudKeepClear.Rect> avoid,
            Optional<HudKeepClear.Rect> chat,
            List<HudKeepClear.Rect> covers,
            int guiWidth,
            int guiHeight,
            int lowest) {
        // Each panel with its gap, for placing alone: the backing fills up to the panel itself. A GUI with no clear
        // place that leaves the gap still has the line flush against a panel rather than over another part.
        List<HudKeepClear.Rect> apart = new ArrayList<>(avoid);
        covers.forEach(cover -> apart.add(cover.grow(GAP)));
        List<List<HudKeepClear.Rect>> gapFirst = List.of(apart, avoid);
        if (chat.isPresent()) {
            for (List<HudKeepClear.Rect> parts : gapFirst) {
                List<HudKeepClear.Rect> andChat = new ArrayList<>(parts);
                andChat.add(chat.get().grow(BACKDROP));
                Optional<Placed> clear = best(client.font, line, andChat, guiWidth, lowest);
                if (clear.isPresent()) {
                    return clear;
                }
            }
        }
        for (List<HudKeepClear.Rect> parts : gapFirst) {
            Optional<Placed> overChat = best(client.font, line, parts, guiWidth, lowest);
            if (overChat.isPresent()) {
                return overChat;
            }
        }
        List<HudKeepClear.Rect> flownBy = new ArrayList<>(CockpitHud.covers(client, guiWidth, guiHeight));
        flownBy.addAll(covers);
        return best(client.font, line, flownBy, guiWidth, lowest);
    }

    /**
     * {@code placed} with what is filled behind it: its own box, or, where chat reaches its rows, the whole column
     * from the screen's left edge to the HUD beside it, over whole rows of chat, so no piece of chat touches the line.
     * It stops short of the HUD above and below the line, where that cuts a row of chat.
     */
    private static Placed backed(
            Minecraft client,
            int guiWidth,
            int guiHeight,
            Placed placed,
            Optional<HudKeepClear.Rect> chat,
            List<HudKeepClear.Rect> avoid) {
        HudKeepClear.Rect box = placed.box();
        if (chat.isEmpty() || !box.grow(BACKDROP).overlaps(chat.get())) {
            return new Placed(placed.rows(), box, box);
        }
        double pitch = ChatKeepsClear.rowPitch(client);
        int bottom = ChatKeepsClear.bottom(guiHeight);
        int top = Math.min(box.y(), (int) Math.floor(bottom - Math.ceil((bottom - box.y()) / pitch) * pitch));
        int under =
                Math.max(box.bottom(), (int) Math.ceil(bottom - Math.floor((bottom - box.bottom()) / pitch) * pitch));
        int left = 0;
        int right = Integer.MAX_VALUE;
        for (HudKeepClear.Rect part : avoid) {
            if (part.y() >= under || top >= part.bottom()) {
                continue;
            }
            if (part.x() >= box.right()) {
                right = Math.min(right, part.x());
            } else if (part.right() <= box.x()) {
                left = Math.max(left, part.right());
            }
        }
        if (right == Integer.MAX_VALUE) {
            right = Math.max(box.right(), chat.get().right());
        }
        // A part over or under the line that the column has come to reach ends the fill at its edge.
        // The held item's name is not stepped round, the line being over it always, but the fill stops short of it.
        List<HudKeepClear.Rect> overAndUnder = new ArrayList<>(avoid);
        SeatedHotbar.drawnName(client, guiWidth, guiHeight).ifPresent(overAndUnder::add);
        for (HudKeepClear.Rect part : overAndUnder) {
            if (part.x() >= right || left >= part.right()) {
                continue;
            }
            if (part.y() >= box.bottom()) {
                under = Math.min(under, part.y());
            } else if (part.bottom() <= box.y()) {
                top = Math.max(top, part.bottom());
            }
        }
        return new Placed(
                placed.rows(), box, new HudKeepClear.Rect("action bar backing", left, top, right - left, under - top));
    }

    private static Optional<Placed> best(
            Font font, Component line, List<HudKeepClear.Rect> avoid, int guiWidth, int lowest) {
        int textWidth = font.width(line);
        Set<Integer> widths = new TreeSet<>(Comparator.reverseOrder());
        widths.add(textWidth);
        widths.add(Math.min(textWidth, LEAST_WIDTH));
        for (HudKeepClear.Rect rect : avoid) {
            for (int beside : new int[] {rect.x() - 2 * BACKDROP, guiWidth - rect.right() - 2 * BACKDROP}) {
                if (beside >= LEAST_WIDTH && beside < textWidth) {
                    widths.add(beside);
                }
            }
        }
        // Fewest rows first, then the lowest: the line stays one to read, as near its own place as it gets.
        Placed best = null;
        for (int width : widths) {
            List<Component> rows = rows(font, line, width);
            if (best != null && rows.size() > best.rows().size()) {
                break;
            }
            Optional<HudKeepClear.Rect> box = lowestClear(font, rows, avoid, guiWidth, lowest);
            if (box.isPresent() && (best == null || box.get().y() > best.box().y())) {
                best = new Placed(rows, box.get(), box.get());
            }
        }
        return Optional.ofNullable(best);
    }

    /** The lowest box for {@code rows} that covers nothing of {@code avoid}, the nearest the middle of those. */
    private static Optional<HudKeepClear.Rect> lowestClear(
            Font font, List<Component> rows, List<HudKeepClear.Rect> avoid, int guiWidth, int lowest) {
        int width = rows.stream().mapToInt(font::width).max().orElse(0) + 2 * BACKDROP;
        int height = rows.size() * rowPitch(font);
        int centred = (guiWidth - width) / 2;
        // The lowest clear place rests on the lowest allowed edge or on top of a part, and stands in the middle or
        // flush beside a part, so those are all the places worth trying.
        Set<Integer> bottoms = new TreeSet<>(Comparator.reverseOrder());
        bottoms.add(lowest);
        List<Integer> lefts = new ArrayList<>(List.of(centred));
        for (HudKeepClear.Rect rect : avoid) {
            bottoms.add(rect.y());
            lefts.add(rect.right());
            lefts.add(rect.x() - width);
        }
        lefts.sort(Comparator.comparingInt(left -> Math.abs(left - centred)));
        for (int bottom : bottoms) {
            if (bottom > lowest || bottom < height) {
                continue;
            }
            for (int left : lefts) {
                HudKeepClear.Rect box = new HudKeepClear.Rect("action bar", left, bottom - height, width, height);
                if (left >= 0 && box.right() <= guiWidth && avoid.stream().noneMatch(box::overlaps)) {
                    return Optional.of(box);
                }
            }
        }
        return Optional.empty();
    }

    /** {@code line} wrapped to {@code width}, each row keeping its styles. */
    private static List<Component> rows(Font font, Component line, int width) {
        List<Component> rows = new ArrayList<>();
        for (FormattedText part : font.getSplitter().splitLines(line, width, Style.EMPTY)) {
            MutableComponent row = Component.empty();
            part.visit(
                    (style, text) -> {
                        row.append(Component.literal(text).withStyle(style));
                        return Optional.empty();
                    },
                    Style.EMPTY);
            rows.add(row);
        }
        return rows;
    }
}
