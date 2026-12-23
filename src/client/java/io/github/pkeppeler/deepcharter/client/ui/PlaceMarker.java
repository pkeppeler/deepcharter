package io.github.pkeppeler.deepcharter.client.ui;

import io.github.pkeppeler.deepcharter.client.pod.SonarMarkView;
import io.github.pkeppeler.deepcharter.client.theme.MarkerLook;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.client.Camera;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.Vec3;

/**
 * A marker toward a place in the world (#2262), seen through everything: a diamond where the place is in view, or a
 * pointer at the edge of the screen toward it, with its name, how far across and how far down or up beside it. It
 * never covers what it is given to keep clear of: the icon steps aside and points back at the place, and the label
 * moves to the nearest free spot. Which places there are is the caller's business.
 */
public final class PlaceMarker {
    /** Within this many blocks of the viewer's own depth a place counts as level with them. */
    private static final int LEVEL_REACH = 2;

    /** The icon and the label each step aside this many times at most, one covering part after another. */
    private static final int STEPS = 4;

    private PlaceMarker() {}

    /**
     * A place to mark.
     *
     * @param name what it is
     * @param colour its icon's and name's colour, ARGB
     * @param at where it is, in the viewer's own level's coordinates
     * @param across blocks over the ground from the viewer
     * @param rise blocks it lies above the viewer; negative below
     */
    public record Target(Component name, int colour, Vec3 at, int across, int rise) {
        /** How far down or up, then how far across: "40 m across, 157 m down". */
        public Component distance() {
            if (Math.abs(rise) <= LEVEL_REACH) {
                return Component.translatable("hud.deepcharter.marker.across", across);
            }
            return Component.translatable(
                    rise > 0 ? "hud.deepcharter.marker.up" : "hud.deepcharter.marker.down", across, Math.abs(rise));
        }
    }

    /**
     * A marker laid out on the GUI.
     *
     * @param icon the diamond or pointer
     * @param label the name over the distance; empty when no free spot is near the icon
     * @param pointer true when the icon is not on the place: it points at it from the screen's edge, or from beside
     *     what it must not cover
     * @param angle the way the pointer points, radians clockwise from up
     * @param lines the label's lines
     * @param alpha how opaque it draws, 0 to 255
     * @param colour the icon's and the name's colour
     */
    public record Placed(
            HudKeepClear.Rect icon,
            Optional<HudKeepClear.Rect> label,
            boolean pointer,
            double angle,
            List<Component> lines,
            int alpha,
            int colour) {}

    /**
     * Lays {@code target} out on a GUI {@code guiWidth} x {@code guiHeight} as {@code camera} sees it, clear of every
     * rect of {@code avoid}; empty when the icon has no free place.
     */
    public static Optional<Placed> place(
            Font font, Camera camera, Target target, int guiWidth, int guiHeight, List<HudKeepClear.Rect> avoid) {
        MarkerLook look = MarkerLook.current();
        Vec3 eye = camera.position();
        SonarMarkView.Spot spot = SonarMarkView.project(
                eye, camera.yRot(), camera.xRot(), target.at(), camera.getFov(), guiWidth, guiHeight, look.margin());
        int size = look.iconPixels();
        HudKeepClear.Rect screen = new HudKeepClear.Rect("screen", 0, 0, guiWidth, guiHeight);
        HudKeepClear.Rect wanted =
                inside(screen, new HudKeepClear.Rect("marker", spot.x() - size / 2, spot.y() - size / 2, size, size));
        Optional<HudKeepClear.Rect> free = clearest(wanted, screen, avoid);
        if (free.isEmpty()) {
            return Optional.empty();
        }
        HudKeepClear.Rect icon = free.get();
        boolean moved = !icon.equals(wanted);
        // Toward the place from where the icon stepped to, else outward from the middle of the screen.
        int fromX = moved ? icon.x() + size / 2 : guiWidth / 2;
        int fromY = moved ? icon.y() + size / 2 : guiHeight / 2;
        double angle = Math.atan2(spot.x() - fromX, fromY - spot.y());
        List<Component> lines = List.of(target.name(), target.distance());
        int width = lines.stream().mapToInt(font::width).max().orElse(0);
        int height = 2 * font.lineHeight;
        // Under the icon, else over it, else beside it, else the nearest free place to under it.
        List<HudKeepClear.Rect> round = new ArrayList<>(avoid);
        round.add(icon);
        HudKeepClear.Rect under = inside(
                screen,
                new HudKeepClear.Rect(
                        "marker label", icon.x() + size / 2 - width / 2, icon.bottom() + look.gap(), width, height));
        HudKeepClear.Rect over = inside(screen, at(under, under.x(), icon.y() - look.gap() - height));
        int level = icon.y() + size / 2 - height / 2;
        HudKeepClear.Rect right = inside(screen, at(under, icon.right() + look.gap(), level));
        HudKeepClear.Rect left = inside(screen, at(under, icon.x() - look.gap() - width, level));
        Optional<HudKeepClear.Rect> label = Stream.of(under, over, right, left)
                .filter(side -> round.stream().noneMatch(side::overlaps))
                .findFirst()
                .or(() -> clearest(under, screen, round));
        double blocks = Math.hypot(target.across(), target.rise());
        return Optional.of(
                new Placed(icon, label, moved || !spot.onScreen(), angle, lines, look.alpha(blocks), target.colour()));
    }

    private static HudKeepClear.Rect inside(HudKeepClear.Rect screen, HudKeepClear.Rect rect) {
        return new HudKeepClear.Rect(
                rect.what(),
                Math.clamp(rect.x(), 0, Math.max(0, screen.width() - rect.width())),
                Math.clamp(rect.y(), 0, Math.max(0, screen.height() - rect.height())),
                rect.width(),
                rect.height());
    }

    /** The free place nearest {@code wanted} among itself and the places just beside whatever covers it. */
    private static Optional<HudKeepClear.Rect> clearest(
            HudKeepClear.Rect wanted, HudKeepClear.Rect screen, List<HudKeepClear.Rect> avoid) {
        Set<HudKeepClear.Rect> seen = new HashSet<>();
        ArrayDeque<HudKeepClear.Rect> frontier = new ArrayDeque<>(List.of(wanted));
        List<HudKeepClear.Rect> free = new ArrayList<>();
        for (int step = 0; step <= STEPS && free.isEmpty(); step++) {
            ArrayDeque<HudKeepClear.Rect> next = new ArrayDeque<>();
            for (HudKeepClear.Rect candidate : frontier) {
                boolean covered = false;
                for (HudKeepClear.Rect part : avoid) {
                    if (!candidate.overlaps(part)) {
                        continue;
                    }
                    covered = true;
                    for (HudKeepClear.Rect beside : List.of(
                            at(candidate, part.x() - candidate.width() - 1, candidate.y()),
                            at(candidate, part.right() + 1, candidate.y()),
                            at(candidate, candidate.x(), part.y() - candidate.height() - 1),
                            at(candidate, candidate.x(), part.bottom() + 1))) {
                        HudKeepClear.Rect kept = inside(screen, beside);
                        if (seen.add(kept)) {
                            next.add(kept);
                        }
                    }
                }
                if (!covered) {
                    free.add(candidate);
                }
            }
            frontier = next;
        }
        return free.stream().min((a, b) -> Long.compare(distance(a, wanted), distance(b, wanted)));
    }

    private static HudKeepClear.Rect at(HudKeepClear.Rect rect, int x, int y) {
        return new HudKeepClear.Rect(rect.what(), x, y, rect.width(), rect.height());
    }

    private static long distance(HudKeepClear.Rect a, HudKeepClear.Rect b) {
        long dx = (long) a.x() - b.x();
        long dy = (long) a.y() - b.y();
        return dx * dx + dy * dy;
    }

    /** Draws a marker laid out by {@link #place}. */
    public static void draw(GuiGraphicsExtractor graphics, Font font, Placed placed) {
        MarkerLook look = MarkerLook.current();
        HudKeepClear.Rect icon = placed.icon();
        int half = icon.width() / 2;
        int cx = icon.x() + half;
        int cy = icon.y() + half;
        int fill = faded(placed.colour(), placed.alpha());
        int frame = faded(look.frameColor(), placed.alpha());
        for (int dy = -half; dy <= half; dy++) {
            for (int dx = -half; dx <= half; dx++) {
                if (inShape(dx, dy, half, placed)) {
                    boolean edge = !inShape(dx - 1, dy, half, placed)
                            || !inShape(dx + 1, dy, half, placed)
                            || !inShape(dx, dy - 1, half, placed)
                            || !inShape(dx, dy + 1, half, placed);
                    graphics.fill(cx + dx, cy + dy, cx + dx + 1, cy + dy + 1, edge ? frame : fill);
                }
            }
        }
        placed.label().ifPresent(box -> {
            int y = box.y();
            int colour = fill;
            for (Component line : placed.lines()) {
                graphics.text(font, line, box.x() + (box.width() - font.width(line)) / 2, y, colour, true);
                y += font.lineHeight;
                colour = faded(look.textColor(), placed.alpha());
            }
        });
    }

    /** Whether the pixel ({@code dx}, {@code dy}) from the icon's middle is part of its diamond or its arrowhead. */
    private static boolean inShape(int dx, int dy, int half, Placed placed) {
        if (!placed.pointer()) {
            return Math.abs(dx) + Math.abs(dy) <= half;
        }
        // In the arrow's own frame: ahead along the way it points, side across it. A triangle with its tip ahead.
        double ahead = dx * Math.sin(placed.angle()) - dy * Math.cos(placed.angle());
        double side = dx * Math.cos(placed.angle()) + dy * Math.sin(placed.angle());
        return ahead >= -half && ahead <= half && Math.abs(side) <= (half - ahead) * 0.6 + 0.5;
    }

    private static int faded(int colour, int alpha) {
        return ARGB.multiplyAlpha(colour, alpha / 255f);
    }
}
