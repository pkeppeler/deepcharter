package io.github.pkeppeler.deepcharter.client.creature.undertow;

import io.github.pkeppeler.deepcharter.client.theme.Colors;
import io.github.pkeppeler.deepcharter.client.theme.UndertowLook;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns.Part;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.SonarTuning;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The Undertow on the navigator's scope (#922): the outline of the body the last ping found, filled with a weave, over
 * the faint outline of the ping before it, so that two pings tell which way it goes; and, where it lay still, brackets
 * that beat round its mouth, which is where a charge should go. All of its drawing is here.
 */
public final class UndertowScope {
    private static final int BEAT_TICKS = 20;
    /** Pixels from the mouth to its brackets, and how long an arm of one is. */
    private static final int BRACKET = 4;

    private static final int ARM = 3;

    /** The last drawing. Render thread only. */
    private static @Nullable Drawing drawn;

    private record Key(int pod, long at, Direction facing, int x, int z, int radius) {}

    private record Dot(int x, int y) {}

    private record Drawing(Key key, List<Dot> ghost, List<Dot> edge, List<Dot> weave) {}

    private UndertowScope() {}

    /** One part of the body in the scope's pixels, right of and below its middle. */
    private record Spot(double x, double y, double girth, boolean joined) {}

    /**
     * Draws what the pings of {@code pod} have shown on a scope whose middle is ({@code cx}, {@code cy}) and whose edge
     * is {@code radius} pixels off, {@code strength} of the ping's life left.
     */
    public static void extract(
            GuiGraphicsExtractor graphics, PodEntity pod, long now, int cx, int cy, int radius, float strength) {
        UndertowSigns.Picture picture = UndertowSigns.picture(pod);
        if (strength <= 0 || now - picture.at() >= SonarTuning.DEFAULT.lifetimeTicks()) {
            return;
        }
        UndertowLook look = UndertowLook.current();
        Drawing drawing = drawing(pod, picture, radius);
        fill(graphics, drawing.ghost(), cx, cy, faded(look.ghostColor(), strength));
        fill(graphics, drawing.weave(), cx, cy, faded(look.fillColor(), strength));
        fill(graphics, drawing.edge(), cx, cy, faded(look.edgeColor(), strength));
        picture.mouth().ifPresent(mouth -> {
            Vec3 at = onScope(pod, mouth, radius);
            if (Math.hypot(at.x, at.y) <= radius) {
                boolean wide = now / (BEAT_TICKS / 2) % 2 == 0;
                brackets(
                        graphics,
                        cx + (int) Math.round(at.x),
                        cy + (int) Math.round(at.y),
                        wide ? BRACKET + 1 : BRACKET,
                        look.mouthColor());
            }
        });
    }

    private static int faded(int colour, float strength) {
        return Colors.withAlpha(colour, Math.round((colour >>> 24) * (0.35f + 0.65f * strength)));
    }

    private static Vec3 onScope(PodEntity pod, Vec3 at, int radius) {
        Direction facing = pod.getDirection();
        double dx = at.x - pod.getX();
        double dz = at.z - pod.getZ();
        double ahead = dx * facing.getStepX() + dz * facing.getStepZ();
        double right = dx * -facing.getStepZ() + dz * facing.getStepX();
        double scale = (double) radius / SonarTuning.DEFAULT.rangeBlocks();
        return new Vec3(right * scale, -ahead * scale, 0);
    }

    private static List<Spot> spots(PodEntity pod, List<Part> parts, int radius) {
        double scale = (double) radius / SonarTuning.DEFAULT.rangeBlocks();
        List<Spot> spots = new ArrayList<>();
        for (Part part : parts) {
            Vec3 at = onScope(pod, part.at(), radius);
            spots.add(new Spot(at.x, at.y, Math.max(1, part.girth() * scale), part.joined()));
        }
        return spots;
    }

    /** Pixels that ({@code x}, {@code y}) lies outside the body, negative inside it. */
    private static double outside(List<Spot> body, double x, double y) {
        double nearest = Double.MAX_VALUE;
        for (int i = 0; i < body.size(); i++) {
            Spot to = body.get(i);
            Spot from = to.joined() && i > 0 ? body.get(i - 1) : to;
            double dx = to.x() - from.x();
            double dy = to.y() - from.y();
            double length = dx * dx + dy * dy;
            double along = length == 0 ? 0 : Math.clamp(((x - from.x()) * dx + (y - from.y()) * dy) / length, 0, 1);
            double girth = from.girth() + (to.girth() - from.girth()) * along;
            nearest = Math.min(nearest, Math.hypot(x - from.x() - along * dx, y - from.y() - along * dy) - girth);
        }
        return nearest;
    }

    /** The pixels of {@code body} inside the scope's circle: its edge, and every other one within it. */
    private static void trace(List<Spot> body, int radius, List<Dot> edge, List<Dot> weave) {
        if (body.isEmpty()) {
            return;
        }
        for (int y = -radius; y <= radius; y++) {
            for (int x = -radius; x <= radius; x++) {
                if (x * x + y * y > radius * radius) {
                    continue;
                }
                double off = outside(body, x, y);
                if (off <= -1 && (x + y & 1) == 0) {
                    weave.add(new Dot(x, y));
                } else if (off <= 0 && off > -1) {
                    edge.add(new Dot(x, y));
                }
            }
        }
    }

    private static void fill(GuiGraphicsExtractor graphics, List<Dot> dots, int cx, int cy, int colour) {
        for (Dot dot : dots) {
            graphics.fill(cx + dot.x(), cy + dot.y(), cx + dot.x() + 1, cy + dot.y() + 1, colour);
        }
    }

    /** What {@link #drawn} was worked out for: it holds until the pod has moved a pixel, turned or pinged. */
    private static Key key(PodEntity pod, UndertowSigns.Picture picture, int radius) {
        double scale = (double) radius / SonarTuning.DEFAULT.rangeBlocks();
        return new Key(
                pod.getId(),
                picture.at(),
                pod.getDirection(),
                Mth.floor(pod.getX() * scale),
                Mth.floor(pod.getZ() * scale),
                radius);
    }

    private static Drawing drawing(PodEntity pod, UndertowSigns.Picture picture, int radius) {
        Key key = key(pod, picture, radius);
        if (drawn == null || !drawn.key().equals(key)) {
            List<Dot> ghost = new ArrayList<>();
            List<Dot> edge = new ArrayList<>();
            List<Dot> weave = new ArrayList<>();
            trace(spots(pod, picture.before(), radius), radius, ghost, new ArrayList<>());
            trace(spots(pod, picture.body(), radius), radius, edge, weave);
            drawn = new Drawing(key, ghost, edge, weave);
        }
        return drawn;
    }

    private static void brackets(GuiGraphicsExtractor graphics, int x, int y, int reach, int colour) {
        for (int sx : new int[] {-1, 1}) {
            for (int sy : new int[] {-1, 1}) {
                int cornerX = x + sx * reach;
                int cornerY = y + sy * reach;
                int armX = Math.min(cornerX, cornerX - sx * (ARM - 1));
                int armY = Math.min(cornerY, cornerY - sy * (ARM - 1));
                graphics.fill(armX, cornerY, armX + ARM, cornerY + 1, colour);
                graphics.fill(cornerX, armY, cornerX + 1, armY + ARM, colour);
            }
        }
    }
}
