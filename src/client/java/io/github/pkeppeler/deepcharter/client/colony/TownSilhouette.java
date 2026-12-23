package io.github.pkeppeler.deepcharter.client.colony;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.theme.Colors;
import io.github.pkeppeler.deepcharter.colony.TownSightPayload;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The town on the horizon (#2200): from far down the Haul Road, past the chunks the client holds and the reach of the
 * fog, the town is drawn as the dark shape of itself against a low rust glow, standing where it stands. It is the
 * drawing {@code assets/deepcharter/horizon/town.json} (tools/colony/horizon.py projects it from the town's own blocks)
 * on a plane at the far end of the client's reach, so that everything the client draws is in front of it, scaled to
 * cover the angle the town would, and more the farther off it is. Once the gate fuse is in, its lamps shine in it;
 * until then only the chapel's candle does.
 */
final class TownSilhouette {
    private static final Identifier FILE = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "horizon/town.json");
    /** The farthest the drawing is at life size: beyond it the real blocks are lost in the fog. */
    private static final double LIFE_SIZE_AT_MOST = 250;
    /** The nearest it is at life size, the distance the surface fog closes at. */
    private static final double LIFE_SIZE_AT_LEAST = 150;
    /** The glow is drawn as this many cells, fine enough that its slow falloff shows no band. */
    private static final int GLOW_CELLS_ACROSS = 64;

    private static final int GLOW_CELLS_UP = 32;
    /** A camera this far under the pad's ground is underground. */
    private static final int UNDERGROUND = 24;

    /** A rectangle in the drawing's blocks: {@code u} south of the pad's centre, {@code y} up from its ground. */
    private record Rect(float u0, float y0, float u1, float y1) {}

    /** A distance from the town and how many times life size the drawing is there. */
    private record Grow(double distance, double scale) {}

    /** The glow: brightest on the ground at {@code middle}, gone {@code wide} to each side and {@code high} up. */
    private record Glow(int color, float middle, float wide, float high, float depth) {}

    private record Candle(int color, float u, float y, double size) {}

    private record Art(
            int color,
            int litColor,
            List<Grow> grow,
            double near,
            double fade,
            Glow glow,
            Candle candle,
            List<Rect> shape,
            List<Rect> lamps) {}

    private static @Nullable Art art;
    private static @Nullable TownSightPayload town;

    private TownSilhouette() {}

    static void init() {
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(FILE, new Loader());
        ClientPlayNetworking.registerGlobalReceiver(TownSightPayload.TYPE, (payload, context) -> town = payload);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> town = null);
        LevelRenderEvents.COLLECT_SUBMITS.register(TownSilhouette::submit);
    }

    private static void submit(LevelRenderContext context) {
        Minecraft client = Minecraft.getInstance();
        ClientLevel level = client.level;
        Art drawn = art;
        TownSightPayload at = town;
        if (level == null || drawn == null || at == null || level.dimension() != Level.OVERWORLD) {
            return;
        }
        Vec3 camera = context.levelState().cameraRenderState.pos;
        double east = at.centre().getX() + 0.5 - camera.x;
        double south = at.centre().getZ() + 0.5 - camera.z;
        double distance = Math.hypot(east, south);
        // The layers are below the surface in the same level: nobody down there looks at the town.
        if (distance <= drawn.near() || camera.y < at.centre().getY() - UNDERGROUND) {
            return;
        }
        double reach = client.options.getEffectiveRenderDistance() * 16.0;
        double shrink = reach / distance;
        // The unit vector to the town; the drawing's u runs along the one to its right.
        double fx = east / distance;
        double fz = south / distance;
        double ground = (at.centre().getY() + 1 - camera.y) * shrink;
        double unit = scale(drawn.grow(), reach, distance) * shrink;
        float alpha = (float) Math.min(1, (distance - drawn.near()) / drawn.fade());
        context.submitNodeCollector()
                .submitCustomGeometry(context.poseStack(), RenderTypes.debugQuads(), (pose, vertices) -> {
                    Plane behind = new Plane(vertices, pose, reach + 1, fx, fz, ground, unit);
                    glow(behind, drawn.glow(), alpha);
                    Plane plane = new Plane(vertices, pose, reach, fx, fz, ground, unit);
                    int color = faded(drawn.color(), alpha);
                    drawn.shape().forEach(rect -> plane.fill(rect, color));
                    Plane front = new Plane(vertices, pose, reach - 0.5, fx, fz, ground, unit);
                    Candle candle = drawn.candle();
                    float half = (float) (candle.size() * reach / unit / 2);
                    front.fill(
                            new Rect(candle.u() - half, candle.y() - half, candle.u() + half, candle.y() + half),
                            faded(candle.color(), alpha));
                    if (at.powered()) {
                        int lit = faded(drawn.litColor(), alpha);
                        drawn.lamps().forEach(lamp -> front.fill(lamp, lit));
                    }
                });
    }

    /**
     * How many times life size the drawing is at {@code distance}: life size where the client's reach ends, and from
     * there through the points of {@code grow}, so it never shrinks as the camera comes on.
     */
    private static double scale(List<Grow> grow, double reach, double distance) {
        double from = Math.clamp(reach, LIFE_SIZE_AT_LEAST, LIFE_SIZE_AT_MOST);
        double lastDistance = from;
        double lastScale = 1;
        for (Grow point : grow) {
            if (distance <= point.distance()) {
                double share = Math.clamp((distance - lastDistance) / (point.distance() - lastDistance), 0, 1);
                return lastScale + (point.scale() - lastScale) * share;
            }
            lastDistance = point.distance();
            lastScale = point.scale();
        }
        return lastScale;
    }

    /** A grid round the town, each corner as bright as the falloff from the glow's middle leaves it. */
    private static void glow(Plane plane, Glow glow, float alpha) {
        float across = 2 * glow.wide() / GLOW_CELLS_ACROSS;
        float up = (glow.high() + glow.depth()) / GLOW_CELLS_UP;
        for (int i = 0; i < GLOW_CELLS_ACROSS; i++) {
            for (int j = 0; j < GLOW_CELLS_UP; j++) {
                float u0 = glow.middle() - glow.wide() + i * across;
                float y0 = -glow.depth() + j * up;
                glowVertex(plane, glow, u0, y0, alpha);
                glowVertex(plane, glow, u0 + across, y0, alpha);
                glowVertex(plane, glow, u0 + across, y0 + up, alpha);
                glowVertex(plane, glow, u0, y0 + up, alpha);
            }
        }
    }

    private static void glowVertex(Plane plane, Glow glow, float u, float y, float alpha) {
        float out = (float) Math.hypot((u - glow.middle()) / glow.wide(), Math.max(y, 0) / glow.high());
        plane.vertex(u, y, faded(glow.color(), alpha * ease(out)));
    }

    /** 1 at the middle and 0 a whole radius out, with no corner at either end. */
    private static float ease(float out) {
        float left = 1 - Math.clamp(out, 0, 1);
        return left * left * (3 - 2 * left);
    }

    /**
     * An upright plane facing the camera, {@code distance} along {@code fx}, {@code fz}, in the drawing's own blocks.
     */
    private record Plane(
            VertexConsumer vertices,
            PoseStack.Pose pose,
            double distance,
            double fx,
            double fz,
            double ground,
            double unit) {
        void vertex(float u, float y, int color) {
            vertices.addVertex(pose, (float) (fx * distance - fz * u * unit), (float) (ground + y * unit), (float)
                            (fz * distance + fx * u * unit))
                    .setColor(color);
        }

        void fill(Rect rect, int color) {
            vertex(rect.u0(), rect.y0(), color);
            vertex(rect.u1(), rect.y0(), color);
            vertex(rect.u1(), rect.y1(), color);
            vertex(rect.u0(), rect.y1(), color);
        }
    }

    private static int faded(int argb, float share) {
        return Colors.withAlpha(argb, Math.round((argb >>> 24) * share));
    }

    private static Art parse(JsonObject json) {
        List<Rect> shape = new ArrayList<>();
        for (JsonElement entry : json.getAsJsonArray("rects")) {
            JsonArray r = entry.getAsJsonArray();
            shape.add(new Rect(
                    r.get(0).getAsFloat(),
                    r.get(1).getAsFloat(),
                    r.get(2).getAsFloat(),
                    r.get(3).getAsFloat()));
        }
        float side = json.get("lamp").getAsFloat();
        List<Rect> lamps = new ArrayList<>();
        for (JsonElement entry : json.getAsJsonArray("lit")) {
            JsonArray at = entry.getAsJsonArray();
            float u = at.get(0).getAsFloat() + 0.5F;
            float y = at.get(1).getAsFloat() + 0.5F;
            lamps.add(new Rect(u - side / 2, y - side / 2, u + side / 2, y + side / 2));
        }
        List<Grow> grow = new ArrayList<>();
        for (JsonElement entry : json.getAsJsonArray("grow")) {
            JsonArray point = entry.getAsJsonArray();
            grow.add(new Grow(point.get(0).getAsDouble(), point.get(1).getAsDouble()));
        }
        JsonObject glow = json.getAsJsonObject("glow");
        JsonArray radii = glow.getAsJsonArray("radii");
        // The glow stands behind the middle of the shape as it is, wherever the town's buildings put that.
        float left = Float.MAX_VALUE;
        float right = -Float.MAX_VALUE;
        for (Rect rect : shape) {
            left = Math.min(left, rect.u0());
            right = Math.max(right, rect.u1());
        }
        JsonObject candle = json.getAsJsonObject("candle");
        JsonArray candleAt = candle.getAsJsonArray("at");
        return new Art(
                argb(json, "color"), // colour-ok: read from town.json
                argb(json, "litColor"), // colour-ok: read from town.json
                List.copyOf(grow),
                json.get("near").getAsDouble(),
                json.get("fade").getAsDouble(),
                new Glow(
                        argb(glow, "color"), // colour-ok: read from town.json
                        (left + right) / 2,
                        radii.get(0).getAsFloat(),
                        radii.get(1).getAsFloat(),
                        glow.get("depth").getAsFloat()),
                new Candle(
                        argb(candle, "color"), // colour-ok: read from town.json
                        candleAt.get(0).getAsFloat() + 0.5F,
                        candleAt.get(1).getAsFloat() + 0.5F,
                        candle.get("size").getAsDouble()),
                List.copyOf(shape),
                List.copyOf(lamps));
    }

    private static int argb(JsonObject json, String key) { // colour-ok: parses town.json, holds no colour
        return Integer.parseUnsignedInt(json.get(key).getAsString().substring(1), 16);
    }

    private static final class Loader extends SimplePreparableReloadListener<Art> {
        @Override
        protected Art prepare(ResourceManager manager, ProfilerFiller profiler) {
            try (Reader reader = manager.getResourceOrThrow(FILE).openAsReader()) {
                return parse(JsonParser.parseReader(reader).getAsJsonObject());
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot read " + FILE, e);
            }
        }

        @Override
        protected void apply(Art loaded, ResourceManager manager, ProfilerFiller profiler) {
            art = loaded;
        }
    }
}
