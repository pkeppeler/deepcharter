package io.github.pkeppeler.deepcharter.client.ui;

import io.github.pkeppeler.deepcharter.client.pod.SonarMarkView;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.client.Camera;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.phys.Vec3;

/**
 * The column over or under a marked place (#2289), seen through everything: from the viewer's own depth to the place
 * and no farther. Its near end is where to start digging, its length is how deep the place lies, and a place level with
 * the viewer has none. A column the height of the world, as map mods draw, would say only the first.
 */
public final class PlaceColumn {
    /** Nothing nearer the camera than this many blocks is drawn, so an end beside or behind it is cut off. */
    private static final double NEAR = 0.5;

    private PlaceColumn() {}

    /** A straight piece of a column on the GUI. */
    public record Line(double x0, double y0, double x1, double y1) {
        private Line part(double from, double to) {
            return new Line(x0 + (x1 - x0) * from, y0 + (y1 - y0) * from, x0 + (x1 - x0) * to, y0 + (y1 - y0) * to);
        }

        private double length() {
            return Math.hypot(x1 - x0, y1 - y0);
        }
    }

    /** The end of {@code target}'s column at the viewer's own depth. */
    public static Vec3 end(PlaceMarker.Target target) {
        return target.at().subtract(0, target.rise(), 0);
    }

    /**
     * What shows of {@code target}'s column on a GUI {@code guiWidth} x {@code guiHeight} as {@code camera} sees it, in
     * the pieces that {@code holes}, the crosshair and the gauges, leave of it.
     */
    public static List<Line> lines(
            Camera camera, PlaceMarker.Target target, int guiWidth, int guiHeight, List<HudKeepClear.Rect> holes) {
        if (target.level()) {
            return List.of();
        }
        Vec3 from = SonarMarkView.seen(camera.position(), camera.yRot(), camera.xRot(), end(target));
        Vec3 to = SonarMarkView.seen(camera.position(), camera.yRot(), camera.xRot(), target.at());
        if (from.z() < NEAR && to.z() < NEAR) {
            return List.of();
        }
        if (from.z() < NEAR) {
            from = from.lerp(to, (NEAR - from.z()) / (to.z() - from.z()));
        } else if (to.z() < NEAR) {
            to = to.lerp(from, (NEAR - to.z()) / (from.z() - to.z()));
        }
        // The same scale both ways: the view is as many times wider than high as the GUI is.
        double scale = guiHeight / 2.0 / Math.tan(Math.toRadians(camera.getFov()) / 2);
        Line whole = new Line(
                guiWidth / 2.0 + from.x() / from.z() * scale,
                guiHeight / 2.0 - from.y() / from.z() * scale,
                guiWidth / 2.0 + to.x() / to.z() * scale,
                guiHeight / 2.0 - to.y() / to.z() * scale);
        Optional<double[]> onScreen = within(whole, new HudKeepClear.Rect("screen", 0, 0, guiWidth, guiHeight));
        if (onScreen.isEmpty()) {
            return List.of();
        }
        Line line = whole.part(onScreen.get()[0], onScreen.get()[1]);
        List<Line> pieces = List.of(line);
        for (HudKeepClear.Rect hole : holes) {
            pieces = pieces.stream()
                    .flatMap(piece -> within(piece, hole)
                            .map(hidden -> Stream.of(piece.part(0, hidden[0]), piece.part(hidden[1], 1)))
                            .orElseGet(() -> Stream.of(piece)))
                    .filter(piece -> piece.length() >= 1)
                    .toList();
        }
        return pieces;
    }

    /** The share of {@code line} at which it enters and leaves {@code box}; empty when it misses it. */
    private static Optional<double[]> within(Line line, HudKeepClear.Rect box) {
        double enters = 0;
        double leaves = 1;
        double[][] sides = {
            {line.x0(), line.x1() - line.x0(), box.x(), box.right()},
            {line.y0(), line.y1() - line.y0(), box.y(), box.bottom()}
        };
        for (double[] side : sides) {
            if (Math.abs(side[1]) < 1e-9) {
                if (side[0] < side[2] || side[0] > side[3]) {
                    return Optional.empty();
                }
                continue;
            }
            double a = (side[2] - side[0]) / side[1];
            double b = (side[3] - side[0]) / side[1];
            enters = Math.max(enters, Math.min(a, b));
            leaves = Math.min(leaves, Math.max(a, b));
        }
        return enters < leaves ? Optional.of(new double[] {enters, leaves}) : Optional.empty();
    }

    /** Draws a piece in {@code colour}, a pixel wide, between two lines of {@code edge}. */
    public static void draw(GuiGraphicsExtractor graphics, Line line, int colour, int edge) {
        int length = (int) Math.ceil(line.length());
        graphics.pose().pushMatrix();
        graphics.pose().translate((float) line.x0(), (float) line.y0());
        graphics.pose().rotate((float) Math.atan2(line.y1() - line.y0(), line.x1() - line.x0()));
        graphics.pose().translate(0, -0.5f);
        graphics.fill(0, -1, length, 0, edge);
        graphics.fill(0, 0, length, 1, colour);
        graphics.fill(0, 1, length, 2, edge);
        graphics.pose().popMatrix();
    }
}
