package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.pod.mixin.HudOverlayAccess;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.PlaceMarker;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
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

/**
 * Vanilla's line above the item bar, moved while the pod's readout is where it would be drawn (#2557, ADR 0284): the
 * cockpit's plate, or the plain readout without a cockpit. The readout has nowhere to go and the line is up for three
 * seconds, so the line steps aside: up, to the nearest place clear of the HUD, wrapped where it is too wide for it.
 * Everywhere else vanilla draws it.
 */
public final class ActionBarStepsAside {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "action_bar_aside");
    /** Where vanilla draws the text's top, up from the bottom of the GUI. */
    private static final int TEXT_ABOVE = 72;
    /** What the text's backdrop reaches past it, on every side. */
    private static final int BACKDROP = 2;
    /** The least width the line is wrapped to: narrower and it is a column of single words. */
    private static final int LEAST_WIDTH = 80;
    /** Asks {@link PlaceMarker#gauges} for all of the HUD: the line registers no part of its own. */
    private static final HudKeepClear.Source NONE = (client, guiWidth, guiHeight, into) -> {};

    private ActionBarStepsAside() {}

    /** Where the moved line is drawn: its wrapped rows and the box of their backdrops. */
    private record Placed(List<Component> rows, HudKeepClear.Rect box) {}

    static void init() {
        // hud-top-ok: the line places itself clear of the rest, HudTop's margin strip included
        // keep-clear-ok: nothing asks where the line is; it places itself after the rest and is gone in three seconds
        HudElementRegistry.replaceElement(VanillaHudElements.OVERLAY_MESSAGE, ActionBarStepsAside::inPlace);
        // Chat is drawn after vanilla's line and can fill the whole column, so the moved line is drawn after chat.
        // keep-clear-ok: the same line as above, where it has moved to
        HudElementRegistry.attachElementAfter(VanillaHudElements.CHAT, ID, ActionBarStepsAside::moved);
    }

    /** The line where vanilla draws it: left to vanilla unless it has moved. */
    private static HudElement inPlace(HudElement vanilla) {
        return (graphics, deltaTracker) -> {
            if (placed(Minecraft.getInstance(), graphics.guiWidth(), graphics.guiHeight())
                    .isEmpty()) {
                vanilla.extractRenderState(graphics, deltaTracker);
            }
        };
    }

    private static void moved(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        Optional<Placed> placed = placed(client, graphics.guiWidth(), graphics.guiHeight());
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
        graphics.fill(box.x(), box.y(), box.right(), box.bottom(), ARGB.multiplyAlpha(back, alpha / 255f));
        int y = box.y() + BACKDROP;
        for (Component row : placed.get().rows()) {
            int width = client.font.width(row);
            graphics.text(client.font, row, box.x() + (box.width() - width) / 2, y, color);
            y += rowPitch(client.font);
        }
    }

    /** Where the line vanilla holds now is moved to; empty while it holds none, or vanilla's place is clear. */
    private static Optional<Placed> placed(Minecraft client, int guiWidth, int guiHeight) {
        HudOverlayAccess hud = (HudOverlayAccess) client.gui.hud;
        Component line = hud.deepcharter$overlayMessage();
        return line == null || hud.deepcharter$overlayMessageTime() <= 0
                ? Optional.empty()
                : placed(client, guiWidth, guiHeight, line);
    }

    private static int rowPitch(Font font) {
        return font.lineHeight + 2 * BACKDROP;
    }

    /**
     * Where {@code line} goes on a GUI {@code guiWidth} x {@code guiHeight}; empty where vanilla's place is clear
     * of the readout, or nowhere else is.
     */
    private static Optional<Placed> placed(Minecraft client, int guiWidth, int guiHeight, Component line) {
        int textWidth = client.font.width(line);
        HudKeepClear.Rect own = new HudKeepClear.Rect(
                "action bar",
                (guiWidth - textWidth) / 2 - BACKDROP,
                guiHeight - TEXT_ABOVE - BACKDROP,
                textWidth + 2 * BACKDROP,
                rowPitch(client.font));
        boolean covered = CockpitHud.plate(client, guiWidth, guiHeight)
                .or(() -> PodStatusHud.box(client, guiWidth, guiHeight))
                .filter(own::overlaps)
                .isPresent();
        if (!covered) {
            return Optional.empty();
        }
        List<HudKeepClear.Rect> avoid = PlaceMarker.gauges(client, guiWidth, guiHeight, NONE);
        Set<Integer> widths = new TreeSet<>(Comparator.reverseOrder());
        widths.add(textWidth);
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
            List<Component> rows = rows(client.font, line, width);
            if (best != null && rows.size() > best.rows().size()) {
                break;
            }
            Optional<HudKeepClear.Rect> box = lowestClear(client.font, rows, avoid, guiWidth, own.bottom());
            if (box.isPresent() && (best == null || box.get().y() > best.box().y())) {
                best = new Placed(rows, box.get());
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
