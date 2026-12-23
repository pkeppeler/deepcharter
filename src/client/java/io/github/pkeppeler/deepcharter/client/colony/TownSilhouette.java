package io.github.pkeppeler.deepcharter.client.colony;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pkeppeler.deepcharter.DeepCharter;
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
 * fog, the town is drawn as the dark shape of itself, standing where it stands. It is the drawing {@code
 * assets/deepcharter/horizon/town.json} (tools/colony/horizon.py projects it from the town's own blocks) on a plane a
 * short way off, scaled so that it covers somewhat more than the angle the town would, and hidden by any ground
 * nearer than that plane. Once the gate fuse is in, its lamps shine in it.
 */
final class TownSilhouette {
    private static final Identifier FILE = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "horizon/town.json");
    /** The blocks past {@code from} over which the drawing fades in, so it does not pop. */
    private static final double FADE = 40;
    /** A camera this far under the pad's ground is underground. */
    private static final int UNDERGROUND = 24;
    /** A lamp's square, in the drawing's own blocks. */
    private static final float LAMP = 0.7F;

    /** A rectangle in the drawing's blocks: {@code u} south of the pad's centre, {@code y} up from its ground. */
    private record Rect(float u0, float y0, float u1, float y1) {}

    private record Art(
            int color,
            int litColor,
            double scale,
            double full,
            double from,
            double drawAt,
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
        if (distance <= drawn.from() || camera.y < at.centre().getY() - UNDERGROUND) {
            return;
        }
        double reach = client.options.getEffectiveRenderDistance() * 16.0;
        double plane = Math.min(drawn.drawAt(), reach - 16);
        double shrink = plane / distance;
        // The unit vector to the town, and the one to its right, which the drawing's u runs along.
        double fx = east / distance;
        double fz = south / distance;
        double ground = (at.centre().getY() + 1 - camera.y) * shrink;
        double grown = Math.clamp((distance - drawn.from()) / (drawn.full() - drawn.from()), 0, 1);
        double unit = (1 + (drawn.scale() - 1) * grown) * shrink;
        float alpha = (float) Math.min(1, (distance - drawn.from()) / FADE);
        context.submitNodeCollector()
                .submitCustomGeometry(context.poseStack(), RenderTypes.debugQuads(), (pose, vertices) -> {
                    int color = faded(drawn.color(), alpha);
                    for (Rect rect : drawn.shape()) {
                        quad(vertices, pose, rect, plane, fx, fz, ground, unit, color);
                    }
                    if (at.powered()) {
                        int lit = faded(drawn.litColor(), alpha);
                        for (Rect lamp : drawn.lamps()) {
                            quad(vertices, pose, lamp, plane - 0.5, fx, fz, ground, unit, lit);
                        }
                    }
                });
    }

    private static void quad(
            VertexConsumer vertices,
            PoseStack.Pose pose,
            Rect rect,
            double plane,
            double fx,
            double fz,
            double ground,
            double unit,
            int color) {
        float low = (float) (ground + rect.y0() * unit);
        float high = (float) (ground + rect.y1() * unit);
        float x0 = (float) (fx * plane - fz * rect.u0() * unit);
        float z0 = (float) (fz * plane + fx * rect.u0() * unit);
        float x1 = (float) (fx * plane - fz * rect.u1() * unit);
        float z1 = (float) (fz * plane + fx * rect.u1() * unit);
        vertices.addVertex(pose, x0, low, z0).setColor(color);
        vertices.addVertex(pose, x1, low, z1).setColor(color);
        vertices.addVertex(pose, x1, high, z1).setColor(color);
        vertices.addVertex(pose, x0, high, z0).setColor(color);
    }

    private static int faded(int argb, float share) {
        int alpha = Math.round((argb >>> 24) * share);
        return alpha << 24 | (argb & 0xFFFFFF); // colour-ok: masks the alpha of a colour read from town.json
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
        List<Rect> lamps = new ArrayList<>();
        for (JsonElement entry : json.getAsJsonArray("lit")) {
            JsonArray at = entry.getAsJsonArray();
            float u = at.get(0).getAsFloat() + 0.5F;
            float y = at.get(1).getAsFloat() + 0.5F;
            lamps.add(new Rect(u - LAMP / 2, y - LAMP / 2, u + LAMP / 2, y + LAMP / 2));
        }
        return new Art(
                argb(json, "color"), // colour-ok: read from town.json
                argb(json, "litColor"), // colour-ok: read from town.json
                json.get("scale").getAsDouble(),
                json.get("full").getAsDouble(),
                json.get("from").getAsDouble(),
                json.get("drawAt").getAsDouble(),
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
