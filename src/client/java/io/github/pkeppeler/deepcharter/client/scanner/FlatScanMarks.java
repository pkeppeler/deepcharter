package io.github.pkeppeler.deepcharter.client.scanner;

import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice.Cell;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenPosition;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** Draws {@link ScanMarks} in a flat view of the scan, and finds the one under the pointer. */
final class FlatScanMarks {
    /**
     * A mark as a view drew it, for the pointer: where, and whether as an arrow.
     *
     * @param arrow the way it points where it is an arrow, as a unit step, else (0, 0)
     */
    record Drawn(ScreenRectangle box, ScanMarks.Point point, ScreenPosition arrow) {
        boolean isArrow() {
            return arrow.x() != 0 || arrow.y() != 0;
        }

        /**
         * What it reads as under the pointer: {@code there}, or past the scan no distance, or with its side unknown how
         * far ahead and down it is in {@code scanned} and no distance from the pod.
         */
        Component reads(ScanSlice scanned, Supplier<Component> there) {
            if (point.pastScan()) {
                return Component.translatable("screen.deepcharter.scanner.mark_past", point.name());
            }
            if (point.sideUnknown()) {
                return Component.translatable(
                        "screen.deepcharter.scanner.side_unknown",
                        point.name(),
                        ScannerViewScreen.where(
                                ScannerHud.ahead(scanned, point.pos()),
                                point.pos().getY() - scanned.origin().getY()));
            }
            return there.get();
        }
    }

    /** Half a mark's breadth: a mark covers 2 * HALF + 1 pixels each way. */
    private static final int HALF = 2;

    /** Half a hollow mark's breadth: wider than the pod's square on the map, so that one round it shows. */
    private static final int WIDE = 4;

    private FlatScanMarks() {}

    /**
     * Whether the pointer reads {@code cell} under {@code mark} and not the mark: lava, gas, ore, a find or its glint,
     * which a mark never hides. On the mark's own cell only a find's mark gives way, and only to the find or glint
     * there, as the cell names that find and what it pays (#1659). An arrow stands for no cell and keeps the pointer.
     *
     * @param own whether {@code cell} is the one the mark is on
     */
    static boolean yields(Drawn mark, Cell cell, boolean own) {
        boolean find = cell instanceof Cell.Find || cell instanceof Cell.FindGlint;
        boolean tells = switch (cell) {
            case Cell.Lava _, Cell.LavaNear _, Cell.Gas _, Cell.Ore _, Cell.Find _, Cell.FindGlint _ -> true;
            case Cell.Air _, Cell.Rock _ -> false;
        };
        return !mark.isArrow() && (own ? find && mark.point().kind() == ScanMarks.Kind.FIND : tells);
    }

    /** The mark of {@code drawn} under the GUI point ({@code x}, {@code y}), the one on top first. */
    static Optional<Drawn> at(List<Drawn> drawn, double x, double y) {
        return drawn.reversed().stream()
                .filter(mark -> mark.box().containsPoint(Mth.floor(x), Mth.floor(y)))
                .findFirst();
    }

    /** {@code extent} with a side that is only a line made as broad as a mark. */
    static ScreenRectangle widened(ScreenRectangle extent) {
        boolean thin = extent.width() == 1;
        boolean flat = extent.height() == 1;
        return new ScreenRectangle(
                extent.left() - (thin ? HALF : 0),
                extent.top() - (flat ? HALF : 0),
                thin ? 2 * HALF + 1 : extent.width(),
                flat ? 2 * HALF + 1 : extent.height());
    }

    /** The colour of the edges of {@code gap}: the cavity's warning one where it lands hard. */
    static int edge(ScanMarks.Gap gap) {
        ScannerLook.Cavity look = ScannerLook.current().cavity();
        return gap.landsHard() ? look.edgeColor() : look.softEdgeColor();
    }

    /**
     * A gap washed and edged down both sides, its floor edged, in a view that draws a block at {@code cellOf}: in the
     * cavity's warning colours where it lands hard, else in the neutral ones.
     */
    static void draw(GuiGraphicsExtractor graphics, ScanMarks.Gap gap, Function<BlockPos, ScreenRectangle> cellOf) {
        ScannerLook.Cavity look = ScannerLook.current().cavity();
        int tint = gap.landsHard() ? look.tintColor() : look.softTintColor();
        int edge = edge(gap);
        ScreenRectangle top = cellOf.apply(gap.top());
        int bottom = cellOf.apply(gap.bottom()).bottom();
        graphics.fill(top.left(), top.top(), top.right(), bottom, tint);
        graphics.fill(top.left() - 1, top.top(), top.left(), bottom, edge);
        graphics.fill(top.right(), top.top(), top.right() + 1, bottom, edge);
        if (gap.floored()) {
            graphics.fill(top.left() - 1, bottom, top.right() + 1, bottom + 1, edge);
        }
    }

    /**
     * {@code point} over the middle of {@code cell}, or where that lies outside {@code scan} or {@code bounds}, an
     * arrow at their edge that points to it, added to {@code drawn}. Nothing where the two do not meet, as there is no
     * place for it. A place whose side is unknown is a hollow diamond.
     *
     * @param scan the part of the view the scan is drawn in
     * @param bounds the part of the screen a mark stays inside
     * @param hollow whether it lies off what the view is cut through
     * @param drawn the marks the view has drawn so far; an arrow moves along its edge off one that points another way
     */
    static void draw(
            GuiGraphicsExtractor graphics,
            ScanMarks.Point point,
            ScreenRectangle cell,
            ScreenRectangle scan,
            ScreenRectangle bounds,
            boolean hollow,
            List<Drawn> drawn) {
        ScreenRectangle shown = scan.intersection(bounds);
        if (shown == null) {
            return;
        }
        int atX = cell.left() + cell.width() / 2;
        int atY = cell.top() + cell.height() / 2;
        // How far past what shows the place is, and which way.
        int pastX = atX < shown.left() ? atX - shown.left() : Math.max(0, atX - shown.right() + 1);
        int pastY = atY < shown.top() ? atY - shown.top() : Math.max(0, atY - shown.bottom() + 1);
        boolean isArrow = pastX != 0 || pastY != 0;
        boolean wide = !isArrow && (hollow || point.sideUnknown());
        int half = wide ? WIDE : HALF;
        int x = within(within(atX, shown.left(), shown.right(), half), bounds.left(), bounds.right(), half);
        int y = within(within(atY, shown.top(), shown.bottom(), half), bounds.top(), bounds.bottom(), half);
        int colour = ScanMarks.colour(point.kind());
        ScreenPosition way = new ScreenPosition(0, 0);
        if (isArrow) {
            boolean across = Math.abs(pastX) >= Math.abs(pastY);
            way = across ? new ScreenPosition(Integer.signum(pastX), 0) : new ScreenPosition(0, Integer.signum(pastY));
            // Two arrows that point two ways would read as a plus where they meet in a corner.
            int step = 2 * HALF + 2;
            for (int tries = 0; tries < 3 && meetsAnother(drawn, x, y, way); tries++) {
                if (across) {
                    y += y < shown.top() + shown.height() / 2 ? step : -step;
                } else {
                    x += x < shown.left() + shown.width() / 2 ? step : -step;
                }
            }
            arrow(graphics, x, y, way, colour);
        } else if (point.sideUnknown()) {
            for (int dx = -WIDE; dx <= WIDE; dx++) {
                int dy = WIDE - Math.abs(dx);
                graphics.fill(x + dx, y - dy, x + dx + 1, y - dy + 1, colour);
                graphics.fill(x + dx, y + dy, x + dx + 1, y + dy + 1, colour);
            }
        } else if (hollow) {
            graphics.outline(x - WIDE, y - WIDE, 2 * WIDE + 1, 2 * WIDE + 1, colour);
        } else {
            graphics.fill(x - 1, y - 2, x + 2, y + 3, colour);
            graphics.fill(x - 2, y - 1, x + 3, y + 2, colour);
        }
        ScreenRectangle box = new ScreenRectangle(x - half, y - half, 2 * half + 1, 2 * half + 1);
        drawn.add(new Drawn(box, point, way));
    }

    private static boolean meetsAnother(List<Drawn> drawn, int x, int y, ScreenPosition way) {
        ScreenRectangle room = new ScreenRectangle(x - HALF - 1, y - HALF - 1, 2 * HALF + 3, 2 * HALF + 3);
        return drawn.stream()
                .anyMatch(other -> other.isArrow()
                        && !other.arrow().equals(way)
                        && other.box().overlaps(room));
    }

    /** A triangle round ({@code x}, {@code y}) that points {@code way}. */
    private static void arrow(GuiGraphicsExtractor graphics, int x, int y, ScreenPosition way, int colour) {
        for (int step = 0; step <= HALF; step++) {
            // From the base, the widest, to the point.
            int along = (way.x() + way.y()) * (step - 1);
            int half = HALF - step;
            if (way.x() != 0) {
                graphics.fill(x + along, y - half, x + along + 1, y + half + 1, colour);
            } else {
                graphics.fill(x - half, y + along, x + half + 1, y + along + 1, colour);
            }
        }
    }

    /** {@code value} kept far enough inside {@code from} to {@code to} (exclusive) for a mark {@code half} broad. */
    private static int within(int value, int from, int to, int half) {
        return Math.clamp(value, from + half, Math.max(from + half, to - half - 1));
    }
}
