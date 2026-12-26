package io.github.pkeppeler.deepcharter.client.creature.undertow;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.leave.ClientDisconnect;
import io.github.pkeppeler.deepcharter.client.theme.UndertowLook;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns.Part;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.SonarTuning;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The Undertow on the navigator's scope (#922): the outline of the body the last ping found, filled with a weave, over
 * the faint outline of the ping before it, so that two pings tell which way it goes; and, where it lay still, brackets
 * that beat round its mouth, which is where a charge should go. All of its drawing is here.
 *
 * <p>The body is one small texture, drawn again only when the pod has moved a pixel, turned or pinged: a fill for each
 * of its few hundred pixels was measured at 1 to 2 ms a frame.
 */
public final class UndertowScope {
    private static final int BEAT_TICKS = 20;
    /** Pixels from the mouth to its brackets, clear of the frame of a mark on it, and how long an arm of one is. */
    private static final int BRACKET = 6;

    private static final int ARM = 3;

    /** The last drawing. Render thread only. */
    private static @Nullable Drawing drawn;

    private static final Identifier PICTURE = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "undertow_scope");

    /** What a drawing was worked out for: it holds until the pod has moved a pixel, turned or pinged. */
    private record Key(int pod, long at, Direction facing, int x, int z, int radius, UndertowLook look) {}

    private record Drawing(Key key, DynamicTexture texture) {}

    private UndertowScope() {}

    public static void init() {
        ClientDisconnect.onLeave("undertow scope", () -> {
            if (drawn != null) {
                Minecraft.getInstance().getTextureManager().release(PICTURE);
                drawn = null;
            }
        });
    }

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
        draw(pod, picture, key(pod, picture, radius, look));
        int side = 2 * radius + 1;
        graphics.blit(
                RenderPipelines.GUI_TEXTURED,
                PICTURE,
                cx - radius,
                cy - radius,
                0f,
                0f,
                side,
                side,
                side,
                side,
                ARGB.white(0.35f + 0.65f * strength));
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

    /** Whether {@code at} lies on the body as the last ping of {@code pod} showed it: a mark there is a mark of it. */
    public static boolean isOnBody(PodEntity pod, Vec3 at) {
        return UndertowSigns.picture(pod).body().stream()
                .anyMatch(part -> part.at().distanceTo(at) <= part.girth() + 1);
    }

    /** Scope pixels to a block. */
    private static double scale(int radius) {
        return (double) radius / SonarTuning.DEFAULT.rangeBlocks();
    }

    private static Vec3 onScope(PodEntity pod, Vec3 at, int radius) {
        Direction facing = pod.getDirection();
        double dx = at.x - pod.getX();
        double dz = at.z - pod.getZ();
        double ahead = dx * facing.getStepX() + dz * facing.getStepZ();
        double right = dx * -facing.getStepZ() + dz * facing.getStepX();
        return new Vec3(right * scale(radius), -ahead * scale(radius), 0);
    }

    private static List<Spot> spots(PodEntity pod, List<Part> parts, int radius) {
        double scale = scale(radius);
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

    /** Draws {@code body} inside the scope's circle: its edge, and every other pixel in it if {@code weave} is set. */
    private static void trace(NativeImage image, List<Spot> body, int radius, int edge, int weave) {
        if (body.isEmpty()) {
            return;
        }
        for (int y = -radius; y <= radius; y++) {
            for (int x = -radius; x <= radius; x++) {
                if (x * x + y * y > radius * radius) {
                    continue;
                }
                double off = outside(body, x, y);
                if (off <= 0 && off > -1) {
                    image.setPixel(x + radius, y + radius, edge);
                } else if (off <= -1 && weave != 0 && (x + y & 1) == 0) {
                    image.setPixel(x + radius, y + radius, weave);
                }
            }
        }
    }

    private static Key key(PodEntity pod, UndertowSigns.Picture picture, int radius, UndertowLook look) {
        double scale = scale(radius);
        return new Key(
                pod.getId(),
                picture.at(),
                pod.getDirection(),
                Mth.floor(pod.getX() * scale),
                Mth.floor(pod.getZ() * scale),
                radius,
                look);
    }

    private static void draw(PodEntity pod, UndertowSigns.Picture picture, Key key) {
        if (drawn != null && drawn.key().equals(key)) {
            return;
        }
        int radius = key.radius();
        DynamicTexture texture;
        if (drawn != null && drawn.key().radius() == radius) {
            texture = drawn.texture();
        } else {
            // Registering under its name closes the one of another size.
            texture = new DynamicTexture(() -> "deepcharter undertow scope", 2 * radius + 1, 2 * radius + 1, true);
            Minecraft.getInstance().getTextureManager().register(PICTURE, texture);
        }
        NativeImage image = texture.getPixels();
        image.fillRect(0, 0, image.getWidth(), image.getHeight(), 0);
        trace(image, spots(pod, picture.before(), radius), radius, key.look().ghostColor(), 0);
        trace(
                image,
                spots(pod, picture.body(), radius),
                radius,
                key.look().edgeColor(),
                key.look().fillColor());
        texture.upload();
        drawn = new Drawing(key, texture);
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
