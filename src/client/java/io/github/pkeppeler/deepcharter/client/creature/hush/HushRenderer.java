package io.github.pkeppeler.deepcharter.client.creature.hush;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.theme.HushLook;
import io.github.pkeppeler.deepcharter.creature.hush.HushShape;
import io.github.pkeppeler.deepcharter.creature.hush.HushTuning;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector.CustomGeometryRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Draws the Hush's membrane (#920): the skin of {@link HushShape} over the Quiet as one smooth sheet round the camera,
 * as far as the zone's fog lets anything be seen, and its veins again at full bright.
 */
public final class HushRenderer {
    /** Blocks between two corners of the sheet. */
    private static final double STEP = 1.5;
    /** Corners from the camera to the sheet's edge: past the Quiet's fog, which ends at 48 blocks. */
    private static final int REACH = 34;

    private static final int SIDE = 2 * REACH + 1;
    /** Blocks one repeat of the texture covers. */
    private static final double TILE = 16;

    // test-seam: the concept stills of #920 pick one of three looks; the fight's state replaces it once one is chosen
    public static int look;

    /** Blocks a ripple's crest runs across the skin each tick. */
    private static final double RIPPLE_SPEED = 1.0;
    /** Blocks either side of a crest past which it is too faint to work out. */
    private static final double CREST = 7;

    /** What the veins of a lowered lobe gain for each block it is down, and at most: it burns as it comes. */
    private static final double GLOW_PER_BLOCK = 0.03;

    private static final double LOWERED_GLOW = 0.55;

    private static final String[] LOOKS = {"caul", "shroud", "drum"};

    /** Blocks over and under its mean height that the resting skin and its crests stay within. */
    private static final double SKIN_UP = 20;

    private static final double SKIN_DOWN = 5;

    private static final double[] SAG = new double[SIDE * SIDE];
    private static final long[] SAG_KEY = new long[SIDE * SIDE];
    private static final float[] Y = new float[SIDE * SIDE];
    private static final float[] GLOW = new float[SIDE * SIDE];

    private HushRenderer() {}

    public static void init() {
        Arrays.fill(SAG_KEY, Long.MIN_VALUE);
        LevelRenderEvents.COLLECT_SUBMITS.register(HushRenderer::submit);
        ClientHush.init();
    }

    private static Identifier texture(String suffix) {
        return Identifier.fromNamespaceAndPath(
                DeepCharter.MOD_ID, "textures/entity/hush_" + LOOKS[look] + suffix + ".png");
    }

    private static void submit(LevelRenderContext context) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        Vec3 camera = context.levelState().cameraRenderState.pos;
        if (!HushShape.inQuiet(level, Mth.floor(camera.y))) {
            return;
        }
        Optional<LayerChain.Band> band = LayerChain.layerAt(level, Mth.floor(camera.y));
        double rest = HushShape.restHeight(band.orElseThrow());
        float partial = context.levelState().worldPartialTicks;
        RenderType skinType = RenderTypes.entityTranslucentEmissive(texture(""));
        if (isInView(context.levelState().cameraRenderState.cullFrustum, camera, rest, ClientHush.lobes(partial))) {
            List<Sheet> sheets = sheets(level, camera, rest, partial);
            RenderType glowType = RenderTypes.entityTranslucentEmissive(texture("_glowmask"));
            context.submitNodeCollector().submitCustomGeometry(context.poseStack(), skinType, sheets.getFirst());
            context.submitNodeCollector()
                    .order(1)
                    .submitCustomGeometry(context.poseStack(), glowType, sheets.getLast());
        }
        HushTendons.submit(context, level, camera, rest, partial, skinType);
    }

    /** Whether any of the sheet round {@code camera}, or of a lobe drawn down out of it, is in {@code view}. */
    // test-seam: HushClientTest asks it of a view, which no draw call hands back
    public static boolean isInView(Frustum view, Vec3 camera, double rest, List<HushShape.Lobe> lobes) {
        double half = REACH * STEP;
        if (view.isVisible(new AABB(
                camera.x - half,
                rest - SKIN_DOWN,
                camera.z - half,
                camera.x + half,
                rest + SKIN_UP,
                camera.z + half))) {
            return true;
        }
        for (HushShape.Lobe lobe : lobes) {
            double down = lobe.depth() + SKIN_DOWN;
            // The throat flares into the sheet: within its own depth of the tip it is up at the skin.
            double wide = HushTuning.DEFAULT.tipRadius() + lobe.depth();
            if (lobe.depth() > 0
                    && view.isVisible(new AABB(
                            lobe.x() - wide, rest - down, lobe.z() - wide, lobe.x() + wide, rest, lobe.z() + wide))) {
                return true;
            }
        }
        return false;
    }

    /** The skin round {@code camera} and its veins, worked out for this frame. */
    private static List<Sheet> sheets(ClientLevel level, Vec3 camera, double rest, float partial) {
        List<HushShape.Lobe> lobes = ClientHush.lobes(partial);
        List<ClientHush.Ripple> ripples = ClientHush.ripples();
        int cx = (int) Math.round(camera.x / STEP);
        int cz = (int) Math.round(camera.z / STEP);
        for (int i = 0; i < SIDE; i++) {
            for (int j = 0; j < SIDE; j++) {
                int gx = cx + i - REACH;
                int gz = cz + j - REACH;
                double x = gx * STEP;
                double z = gz * STEP;
                double down = 0;
                for (HushShape.Lobe lobe : lobes) {
                    down = Math.max(down, HushShape.drawnDown(lobe, x, z));
                }
                double lit = Math.min(LOWERED_GLOW, down * GLOW_PER_BLOCK);
                double wave = wave(ripples, x, z, partial);
                Y[i * SIDE + j] = (float) (rest + sag(gx, gz) - down - 0.9 * wave - camera.y);
                GLOW[i * SIDE + j] = (float) (lit + wave);
            }
        }
        return List.of(new Sheet(level, camera, cx, cz, false), new Sheet(level, camera, cx, cz, true));
    }

    /** Works out and writes a frame's sheets round {@code camera} into {@code out}. */
    // test-seam: HushClientTest counts and times what a frame writes, which no draw call hands back
    public static void write(ClientLevel level, Vec3 camera, double rest, VertexConsumer out) {
        for (Sheet sheet : sheets(level, camera, rest, 1f)) {
            sheet.render(new PoseStack().last(), out);
        }
    }

    /** How high the crests of {@code ripples} stand at (x, z), and how brightly: 0 where none passes. */
    private static double wave(List<ClientHush.Ripple> ripples, double x, double z, float partial) {
        double wave = 0;
        for (ClientHush.Ripple ripple : ripples) {
            double age = ripple.age + partial;
            double off = Math.hypot(x - ripple.x, z - ripple.z) - age * RIPPLE_SPEED;
            if (Math.abs(off) < CREST) {
                double fade = Math.max(0, 1 - age / ClientHush.RIPPLE_TICKS);
                wave += ripple.strength
                        * fade
                        * (Math.exp(-off * off / 5) + 0.5 * Math.exp(-(off + 5) * (off + 5) / 4));
            }
        }
        return Math.min(1.2, wave);
    }

    private static double sag(int gx, int gz) {
        int slot = Math.floorMod(gx, SIDE) * SIDE + Math.floorMod(gz, SIDE);
        long key = ChunkPos.pack(gx, gz);
        if (SAG_KEY[slot] != key) {
            SAG_KEY[slot] = key;
            SAG[slot] = HushShape.sag(gx * STEP, gz * STEP);
        }
        return SAG[slot];
    }

    private record Sheet(ClientLevel level, Vec3 camera, int cx, int cz, boolean glow)
            implements CustomGeometryRenderer {
        @Override
        public void render(PoseStack.Pose pose, VertexConsumer vertices) {
            BlockPos.MutableBlockPos under = new BlockPos.MutableBlockPos();
            for (int i = 1; i < SIDE - 2; i++) {
                for (int j = 1; j < SIDE - 2; j++) {
                    double ox = i - REACH;
                    double oz = j - REACH;
                    if (ox * ox + oz * oz > (REACH - 1) * (REACH - 1)) {
                        continue;
                    }
                    corner(pose, vertices, under, i, j);
                    corner(pose, vertices, under, i, j + 1);
                    corner(pose, vertices, under, i + 1, j + 1);
                    corner(pose, vertices, under, i + 1, j);
                }
            }
        }

        private void corner(
                PoseStack.Pose pose, VertexConsumer vertices, BlockPos.MutableBlockPos under, int i, int j) {
            int at = i * SIDE + j;
            double x = (cx + i - REACH) * STEP;
            double z = (cz + j - REACH) * STEP;
            float y = Y[at];
            float nx = Y[at - SIDE] - Y[at + SIDE];
            float nz = Y[at - 1] - Y[at + 1];
            float ny = (float) (2 * STEP);
            float len = Mth.sqrt(nx * nx + ny * ny + nz * nz);
            float slope = 1 - ny / len;
            HushLook tuned = HushLook.current();
            int color;
            if (glow) {
                float alpha = (float) Math.min(1, tuned.veinRest() + slope * tuned.veinFold() + GLOW[at]);
                color = ARGB.color(alpha, tuned.vein()); // colour-ok: the theme's colour with alpha
            } else {
                int block = level.getBrightness(LightLayer.BLOCK, under.set(x, y + camera.y - 2, z));
                double shade = tuned.skinRest() * (1 - tuned.foldShade() * slope)
                        + tuned.skinRipple() * GLOW[at]
                        + tuned.blockLight() * block;
                color = ARGB.scaleRGB(tuned.skin(), (float) Math.min(1, shade));
            }
            // The veins lie a little nearer the camera than the skin, from either side of it.
            float near = glow ? 0.985f : 1f;
            vertices.addVertex(pose, (float) (x - camera.x) * near, y * near, (float) (z - camera.z) * near)
                    .setColor(color)
                    .setUv((float) (x / TILE), (float) (z / TILE))
                    .setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(LightCoordsUtil.FULL_BRIGHT)
                    .setNormal(pose, 0f, -1f, 0f);
        }
    }
}
