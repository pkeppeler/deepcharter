package io.github.pkeppeler.deepcharter.client.scanner;

import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** Draws {@link ScanMarks} in a flat view of the scan, and finds the one under the pointer. */
final class FlatScanMarks {
    /** A mark as a view drew it, for the pointer: where, and whether it is an arrow to a place past the scan. */
    record Drawn(ScreenRectangle box, ScanMarks.Point point, boolean pastScan) {
        /** What it reads as under the pointer: {@code there}, or past the scan no distance. */
        Component reads(Supplier<Component> there) {
            return pastScan
                    ? Component.translatable("screen.deepcharter.scanner.mark_past", point.name())
                    : there.get();
        }
    }

    /** Half a mark's breadth: a mark covers 2 * HALF + 1 pixels each way. */
    private static final int HALF = 2;

    private FlatScanMarks() {}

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

    /**
     * A gap washed and edged down both sides, its floor edged, in a view that draws a block at {@code cellOf}: in the
     * cavity's warning colours where it lands hard, else in the neutral ones.
     */
    static void draw(GuiGraphicsExtractor graphics, ScanMarks.Gap gap, Function<BlockPos, ScreenRectangle> cellOf) {
        ScannerLook.Cavity look = ScannerLook.current().cavity();
        int tint = gap.landsHard() ? look.tintColor() : look.softTintColor();
        int edge = gap.landsHard() ? look.edgeColor() : look.softEdgeColor();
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
     * arrow at their edge that points to it. Empty where the two do not meet, so there is no place for it.
     *
     * @param scan the part of the view the scan is drawn in
     * @param bounds the part of the screen a mark stays inside
     * @param hollow whether it lies off what the view is cut through
     */
    static Optional<Drawn> draw(
            GuiGraphicsExtractor graphics,
            ScanMarks.Point point,
            ScreenRectangle cell,
            ScreenRectangle scan,
            ScreenRectangle bounds,
            boolean hollow) {
        ScreenRectangle shown = scan.intersection(bounds);
        if (shown == null) {
            return Optional.empty();
        }
        int atX = cell.left() + cell.width() / 2;
        int atY = cell.top() + cell.height() / 2;
        // How far past what shows the place is, and which way.
        int pastX = atX < shown.left() ? atX - shown.left() : Math.max(0, atX - shown.right() + 1);
        int pastY = atY < shown.top() ? atY - shown.top() : Math.max(0, atY - shown.bottom() + 1);
        int x = within(within(atX, shown.left(), shown.right()), bounds.left(), bounds.right());
        int y = within(within(atY, shown.top(), shown.bottom()), bounds.top(), bounds.bottom());
        int colour = ScanMarks.colour(point.kind());
        if (pastX != 0 || pastY != 0) {
            arrow(graphics, x, y, pastX, pastY, colour);
        } else if (hollow) {
            graphics.outline(x - HALF, y - HALF, 2 * HALF + 1, 2 * HALF + 1, colour);
        } else {
            graphics.fill(x - 1, y - 2, x + 2, y + 3, colour);
            graphics.fill(x - 2, y - 1, x + 3, y + 2, colour);
        }
        boolean pastScan = atX < scan.left() || atX >= scan.right() || atY < scan.top() || atY >= scan.bottom();
        return Optional.of(
                new Drawn(new ScreenRectangle(x - HALF, y - HALF, 2 * HALF + 1, 2 * HALF + 1), point, pastScan));
    }

    /** A triangle round ({@code x}, {@code y}) that points the way it is farther {@code pastX} or {@code pastY}. */
    private static void arrow(GuiGraphicsExtractor graphics, int x, int y, int pastX, int pastY, int colour) {
        boolean across = Math.abs(pastX) >= Math.abs(pastY);
        int way = Integer.signum(across ? pastX : pastY);
        for (int step = 0; step <= HALF; step++) {
            // From the base, the widest, to the point.
            int along = way * (step - 1);
            int half = HALF - step;
            if (across) {
                graphics.fill(x + along, y - half, x + along + 1, y + half + 1, colour);
            } else {
                graphics.fill(x - half, y + along, x + half + 1, y + along + 1, colour);
            }
        }
    }

    /** {@code value} kept far enough inside {@code from} to {@code to} (exclusive) for a whole mark. */
    private static int within(int value, int from, int to) {
        return Math.clamp(value, from + HALF, Math.max(from + HALF, to - HALF - 1));
    }
}
