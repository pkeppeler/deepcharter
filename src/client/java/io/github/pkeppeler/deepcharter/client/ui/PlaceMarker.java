package io.github.pkeppeler.deepcharter.client.ui;

import io.github.pkeppeler.deepcharter.client.charter.CharterSidebarHud;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.market.AccountHud;
import io.github.pkeppeler.deepcharter.client.pod.SonarMarkView;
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
 * clear of: the icon steps aside and becomes a pointer back at the place, and the label moves to the nearest free spot.
 * A place out of view has no marker here: {@link #inView} says so, and the caller says where it is in words. Which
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
     * Everything a marker steps round: the mod's HUD as {@code self} places by it, the objective line, the charter
     * sidebar, the crosshair, and the bottom of the screen, where vanilla draws the hotbar, the held item's name and
     * the action bar.
     */
    public static List<HudKeepClear.Rect> avoid(
            Minecraft client, int guiWidth, int guiHeight, HudKeepClear.Source self) {
        // Not rects(): the parts that step aside for a placing part are asked here by name, so none asks back.
        List<HudKeepClear.Rect> avoid = HudKeepClear.rectsToPlaceBy(self, client, guiWidth, guiHeight);
        ObjectiveHud.place(client, guiWidth, guiHeight).ifPresent(line -> avoid.add(line.box()));
        CharterSidebarHud.box(client, guiWidth, guiHeight).ifPresent(avoid::add);
        avoid.add(AccountHud.crosshair(guiWidth, guiHeight).grow(CROSSHAIR_ROOM));
        avoid.add(new HudKeepClear.Rect(
                "bottom lines", guiWidth / 2 - BOTTOM_HALF, guiHeight - BOTTOM_HEIGHT, 2 * BOTTOM_HALF, BOTTOM_HEIGHT));
        return avoid;
    }

    /**
     * A marker laid out on the GUI.
     *
     * @param icon the icon
     * @param label the name over the distance; empty when no free spot is near the icon
     * @param pointer true when the icon stepped beside the place, which it then points at
     * @param angle the way the pointer points, radians clockwise from up
     * @param shape the icon's shape while it is on the place
     * @param lines the label's lines
     * @param alpha how opaque it draws, 0 to 255
     * @param colour the icon's and the name's colour
     */
    public record Placed(
            HudKeepClear.Rect icon,
            Optional<HudKeepClear.Rect> label,
            boolean pointer,
            double angle,
            Shape shape,
            List<Component> lines,
            int alpha,
            int colour) {}

    private static SonarMarkView.Spot project(Camera camera, Target target, int guiWidth, int guiHeight) {
        return SonarMarkView.project(
                camera.position(), camera.yRot(), camera.xRot(), target.at(), camera.getFov(), guiWidth, guiHeight, 0);
    }

    /** Whether {@code camera} has the place on a GUI {@code guiWidth} x {@code guiHeight}. */
    public static boolean inView(Camera camera, Target target, int guiWidth, int guiHeight) {
        return project(camera, target, guiWidth, guiHeight).onScreen();
    }

    /**
     * Lays {@code target} out on a GUI {@code guiWidth} x {@code guiHeight} as {@code camera} sees it, clear of every
     * rect of {@code avoid}; empty when it is out of view or its icon has no free place, which the caller must then say
     * another way.
     */
    public static Optional<Placed> place(
            Font font, Camera camera, Target target, int guiWidth, int guiHeight, List<HudKeepClear.Rect> avoid) {
        MarkerLook look = MarkerLook.current();
        SonarMarkView.Spot spot = project(camera, target, guiWidth, guiHeight);
        if (!spot.onScreen()) {
            return Optional.empty();
        }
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
        double angle = Math.atan2(spot.x() - (icon.x() + size / 2), (icon.y() + size / 2) - spot.y());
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
        int middle = icon.y() + size / 2 - height / 2;
        HudKeepClear.Rect right = inside(screen, at(under, icon.right() + look.gap(), middle));
        HudKeepClear.Rect left = inside(screen, at(under, icon.x() - look.gap() - width, middle));
        Optional<HudKeepClear.Rect> label = Stream.of(under, over, right, left)
                .filter(side -> round.stream().noneMatch(side::overlaps))
                .findFirst()
                .or(() -> clearest(under, screen, round));
        double blocks = Math.hypot(target.across(), target.rise());
        return Optional.of(
                new Placed(icon, label, moved, angle, target.shape(), lines, look.alpha(blocks), target.colour()));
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
                if (inShape(dx, dy, half - 1, placed)) {
                    graphics.fill(cx + dx, cy + dy, cx + dx + 1, cy + dy + 1, fill);
                } else if (inShape(dx - 1, dy, half - 1, placed)
                        || inShape(dx + 1, dy, half - 1, placed)
                        || inShape(dx, dy - 1, half - 1, placed)
                        || inShape(dx, dy + 1, half - 1, placed)) {
                    graphics.fill(cx + dx, cy + dy, cx + dx + 1, cy + dy + 1, frame);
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

    /** Whether the pixel ({@code dx}, {@code dy}) from the icon's middle is part of its shape or its arrowhead. */
    private static boolean inShape(int dx, int dy, int half, Placed placed) {
        if (!placed.pointer()) {
            return placed.shape().fills(dx, dy, half);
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
