package io.github.pkeppeler.deepcharter.client.ui;

import io.github.pkeppeler.deepcharter.client.charter.CharterSidebarHud;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.market.AccountHud;
import io.github.pkeppeler.deepcharter.client.pod.SonarMarkView;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.theme.MarkerLook;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.Vec3;

/**
 * A marker toward a place in the world (#2262), seen through everything: an icon of the caller's shape where the place
 * is in view, with its name, how far across and how far down or up beside it. It never covers what it is given to keep
 * clear of: the icon steps aside, and the label moves to the nearest free spot.
 * A place out of view has no marker here: {@link #place} is empty, and the caller says where it is in words. Which
 * places there are is the caller's business.
 */
public final class PlaceMarker {
    /** Within this many blocks of the viewer's own depth a place counts as level with them. */
    public static final int LEVEL_REACH = 2;

    /** The icon and the label each step aside this many times at most, one covering part after another. */
    private static final int STEPS = 4;

    /** Kept clear round the crosshair, on top of its own size. */
    private static final int CROSSHAIR_ROOM = 2;

    /** Half the width of the widest of vanilla's centred bottom lines at the narrowest GUI. */
    private static final int BOTTOM_HALF = 160;

    /** From the bottom of the GUI to the top of the action bar's backdrop. */
    private static final int BOTTOM_HEIGHT = 74;

    /** How far the label's backing stands out from its letters, on each side. */
    private static final int LABEL_PAD = 1;

    /** The rows the wedge adds to an icon, its outline and all. */
    private static final int WEDGE = 5;

    /** How far the brackets of the followed one stand out from its icon, on each side. */
    private static final int BRACKETS = 3;

    private static final Shape CORNERS = (dx, dy, half) ->
            Math.max(Math.abs(dx), Math.abs(dy)) == half && Math.min(Math.abs(dx), Math.abs(dy)) >= half - 2;

    private PlaceMarker() {}

    /** Which pixels an icon fills: ({@code dx}, {@code dy}) from its middle, out to {@code half} each way. */
    @FunctionalInterface
    public interface Shape {
        boolean fills(int dx, int dy, int half);
    }

    /**
     * A place to mark.
     *
     * @param name what it is
     * @param colour its icon's and name's colour, ARGB
     * @param shape its icon's shape
     * @param at where it is, in the viewer's own level's coordinates
     * @param across blocks over the ground from the viewer
     * @param rise blocks it lies above the viewer; negative below
     */
    public record Target(Component name, int colour, Shape shape, Vec3 at, int across, int rise) {
        public boolean level() {
            return Math.abs(rise) <= LEVEL_REACH;
        }

        /** How far across, then how far down or up: "40 m across, 157 m down". */
        public Component distance() {
            if (level()) {
                return Component.translatable("hud.deepcharter.marker.across", across);
            }
            return Component.translatable(
                    rise > 0 ? "hud.deepcharter.marker.up" : "hud.deepcharter.marker.down", across, Math.abs(rise));
        }
    }

    /**
     * The place {@code x}, {@code depth} blocks below sea level, {@code z}, as the local player stands to it now; empty
     * with no player, or in a level outside the layer chain.
     */
    public static Optional<Target> toward(
            Minecraft client, Component name, int colour, Shape shape, int x, int depth, int z) {
        LocalPlayer player = client.player;
        ClientLevel level = client.level;
        if (player == null
                || level == null
                || !(LayerChain.isCampaign(level)
                        || LayerChain.bandAt(level, player.getBlockY()).isPresent())) {
            return Optional.empty();
        }
        int rise = Depth.of(level, player.getBlockY()) - depth;
        double across = Math.hypot(x + 0.5 - player.getX(), z + 0.5 - player.getZ());
        Vec3 at = new Vec3(x + 0.5, player.getBlockY() + rise + 0.5, z + 0.5);
        return Optional.of(new Target(name, colour, shape, at, (int) Math.round(across), rise));
    }

    /**
     * Everything a marker steps round: {@code gauges}, from {@link #gauges}, and the bottom of the screen, where
     * vanilla draws the hotbar, the held item's name and the action bar.
     */
    public static List<HudKeepClear.Rect> avoid(List<HudKeepClear.Rect> gauges, int guiWidth, int guiHeight) {
        List<HudKeepClear.Rect> avoid = new ArrayList<>(gauges);
        avoid.add(new HudKeepClear.Rect(
                "bottom lines", guiWidth / 2 - BOTTOM_HALF, guiHeight - BOTTOM_HEIGHT, 2 * BOTTOM_HALF, BOTTOM_HEIGHT));
        return avoid;
    }

    /**
     * What nothing of a marker may lie on or under: the mod's HUD as {@code self} places by it, the objective line, the
     * charter sidebar, the account line and the crosshair.
     */
    public static List<HudKeepClear.Rect> gauges(
            Minecraft client, int guiWidth, int guiHeight, HudKeepClear.Source self) {
        // Not rects(): the parts that step aside for a placing part are asked here by name, so none asks back.
        List<HudKeepClear.Rect> avoid = HudKeepClear.rectsToPlaceBy(self, client, guiWidth, guiHeight);
        ObjectiveHud.place(client, guiWidth, guiHeight).ifPresent(line -> avoid.add(line.box()));
        CharterSidebarHud.box(client, guiWidth, guiHeight).ifPresent(avoid::add);
        AccountHud.placed(client, guiWidth, guiHeight).ifPresent(line -> avoid.add(line.box()));
        avoid.add(AccountHud.crosshair(guiWidth, guiHeight).grow(CROSSHAIR_ROOM));
        return avoid;
    }

    /**
     * A marker laid out on the GUI.
     *
     * @param icon the icon, its wedge up or down and its brackets
     * @param label the name over the distance, with their backing; empty when no free spot is near the icon
     * @param aside true when the icon stepped beside the place; it keeps its shape, by which it is told from others
     * @param target the place
     * @param tracked whether it has the brackets of the one the player follows
     * @param lines the label's lines
     * @param alpha how opaque it draws, 0 to 255
     */
    public record Placed(
            HudKeepClear.Rect icon,
            Optional<HudKeepClear.Rect> label,
            boolean aside,
            Target target,
            boolean tracked,
            List<Component> lines,
            int alpha) {}

    /** Where {@code target} is on a GUI {@code guiWidth} x {@code guiHeight} as {@code camera} sees it. */
    public static SonarMarkView.Spot project(Camera camera, Target target, int guiWidth, int guiHeight) {
        return SonarMarkView.project(
                camera.position(), camera.yRot(), camera.xRot(), target.at(), camera.getFov(), guiWidth, guiHeight, 0);
    }

    /**
     * Lays {@code target} out on a GUI {@code guiWidth} x {@code guiHeight} as {@code camera} sees it, clear of every
     * rect of {@code avoid}; empty when it is out of view or its icon has no free place, which the caller must then say
     * another way.
     *
     * @param tracked whether it gets the brackets of the one the player follows
     * @param lines the label's lines, the name first; none for an icon alone
     * @param alpha how opaque it draws, 0 to 255
     */
    public static Optional<Placed> place(
            Font font,
            Camera camera,
            Target target,
            boolean tracked,
            int guiWidth,
            int guiHeight,
            List<HudKeepClear.Rect> avoid,
            List<Component> lines,
            int alpha) {
        MarkerLook look = MarkerLook.current();
        SonarMarkView.Spot spot = project(camera, target, guiWidth, guiHeight);
        if (!spot.onScreen()) {
            return Optional.empty();
        }
        HudKeepClear.Rect screen = new HudKeepClear.Rect("screen", 0, 0, guiWidth, guiHeight);
        HudKeepClear.Rect wanted = iconAt(spot, target, tracked, guiWidth, guiHeight);
        Optional<HudKeepClear.Rect> free = clearest(wanted, screen, avoid);
        if (free.isEmpty()) {
            return Optional.empty();
        }
        HudKeepClear.Rect icon = free.get();
        boolean moved = !icon.equals(wanted);
        if (lines.isEmpty()) {
            return Optional.of(new Placed(icon, Optional.empty(), moved, target, tracked, lines, alpha));
        }
        int width = lines.stream().mapToInt(font::width).max().orElse(0) + 2 * LABEL_PAD;
        int height = lines.size() * font.lineHeight + 2 * LABEL_PAD;
        // Under the icon, else over it, else beside it, else the nearest free place to under it.
        List<HudKeepClear.Rect> round = new ArrayList<>(avoid);
        round.add(icon);
        HudKeepClear.Rect under = inside(
                screen,
                new HudKeepClear.Rect(
                        "marker label",
                        icon.x() + icon.width() / 2 - width / 2,
                        icon.bottom() + look.gap(),
                        width,
                        height));
        HudKeepClear.Rect over = inside(screen, at(under, under.x(), icon.y() - look.gap() - height));
        int middle = icon.y() + icon.height() / 2 - height / 2;
        HudKeepClear.Rect right = inside(screen, at(under, icon.right() + look.gap(), middle));
        HudKeepClear.Rect left = inside(screen, at(under, icon.x() - look.gap() - width, middle));
        Optional<HudKeepClear.Rect> label = Stream.of(under, over, right, left)
                .filter(side -> round.stream().noneMatch(side::overlaps))
                .findFirst()
                .or(() -> clearest(under, screen, round));
        return Optional.of(new Placed(icon, label, moved, target, tracked, lines, alpha));
    }

    /**
     * The icon of {@code target}, seen at {@code spot}, before it steps aside for anything: its shape in the middle,
     * the wedge over it for a place above the player or under it for one below, and the brackets round it when it is
     * {@code tracked}.
     */
    public static HudKeepClear.Rect iconAt(
            SonarMarkView.Spot spot, Target target, boolean tracked, int guiWidth, int guiHeight) {
        int size = MarkerLook.current().iconPixels() + 2 * ring(tracked);
        return inside(
                new HudKeepClear.Rect("screen", 0, 0, guiWidth, guiHeight),
                new HudKeepClear.Rect(
                        "marker",
                        spot.x() - size / 2,
                        spot.y() - size / 2 - (isAbove(target) ? WEDGE : 0),
                        size,
                        size + (target.level() ? 0 : WEDGE)));
    }

    private static boolean isAbove(Target target) {
        return !target.level() && target.rise() > 0;
    }

    private static int ring(boolean tracked) {
        return tracked ? BRACKETS : 0;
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
        Target target = placed.target();
        int half = look.iconPixels() / 2;
        int reach = half + ring(placed.tracked());
        int cx = placed.icon().x() + reach;
        int cy = placed.icon().y() + reach + (isAbove(target) ? WEDGE : 0);
        int fill = faded(target.colour(), placed.alpha());
        int frame = faded(look.frameColor(), placed.alpha());
        icon(graphics, target.shape(), cx, cy, half - 1, fill, frame);
        if (placed.tracked()) {
            icon(graphics, CORNERS, cx, cy, reach - 1, fill, frame);
        }
        if (!target.level()) {
            int way = isAbove(target) ? -1 : 1;
            icon(graphics, wedge(way), cx, cy + way * (reach + 3), 2, fill, frame);
        }
        placed.label().ifPresent(box -> {
            graphics.fill(
                    box.x(),
                    box.y(),
                    box.right(),
                    box.bottom(),
                    faded(HudLook.current().objectiveBackColor(), placed.alpha()));
            int y = box.y() + LABEL_PAD;
            int colour = fill;
            for (Component line : placed.lines()) {
                graphics.text(font, line, box.x() + (box.width() - font.width(line)) / 2, y, colour, true);
                y += font.lineHeight;
                colour = faded(look.textColor(), placed.alpha());
            }
        });
    }

    /**
     * Draws {@code shape} round ({@code cx}, {@code cy}), {@code half} pixels each way, in {@code fill} with a line of
     * {@code frame} round it. A run of pixels alike is one rectangle, as many icons can show at once.
     */
    public static void icon(GuiGraphicsExtractor graphics, Shape shape, int cx, int cy, int half, int fill, int frame) {
        for (int dy = -half - 1; dy <= half + 1; dy++) {
            int from = -half - 1;
            int colour = 0;
            for (int dx = -half - 1; dx <= half + 2; dx++) {
                int here = dx > half + 1 ? 0 : pixel(shape, dx, dy, half, fill, frame);
                if (here != colour) {
                    if (colour != 0) {
                        graphics.fill(cx + from, cy + dy, cx + dx, cy + dy + 1, colour);
                    }
                    from = dx;
                    colour = here;
                }
            }
        }
    }

    private static int pixel(Shape shape, int dx, int dy, int half, int fill, int frame) {
        if (shape.fills(dx, dy, half)) {
            return fill;
        }
        return beside(shape, dx, dy, half) ? frame : 0;
    }

    private static boolean beside(Shape shape, int dx, int dy, int half) {
        return shape.fills(dx - 1, dy, half)
                || shape.fills(dx + 1, dy, half)
                || shape.fills(dx, dy - 1, half)
                || shape.fills(dx, dy + 1, half);
    }

    /** The outline of {@code shape} alone: a place that is not where the view is. */
    public static Shape hollow(Shape shape) {
        return (dx, dy, half) -> shape.fills(dx, dy, half)
                && !(shape.fills(dx - 1, dy, half)
                        && shape.fills(dx + 1, dy, half)
                        && shape.fills(dx, dy - 1, half)
                        && shape.fills(dx, dy + 1, half));
    }

    /** A solid triangle five pixels wide and three high that points up ({@code way} -1) or down (1). */
    private static Shape wedge(int way) {
        return (dx, dy, half) -> Math.abs(dy) <= 1 && Math.abs(dx) <= 1 - way * dy;
    }

    /** {@code colour} at {@code alpha} of 255. */
    public static int faded(int colour, int alpha) {
        return ARGB.multiplyAlpha(colour, alpha / 255f);
    }
}
