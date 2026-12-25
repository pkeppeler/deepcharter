package io.github.pkeppeler.deepcharter.client.creature.hush;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.theme.HushLook;
import io.github.pkeppeler.deepcharter.creature.hush.HushShape;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import java.util.Arrays;
import java.util.Optional;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector.CustomGeometryRenderer;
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

    // test-seam: the concept stills of #920 show a ripple (x, z, radius) before the server sends any
    public static double[] ripple = {0, 0, -1};
    // test-seam: the concept stills of #920 show the skin lowered before the server lowers it
    public static HushShape.Lobe lobe = HushShape.Lobe.NONE;

    private static final String[] LOOKS = {"caul", "shroud", "drum"};

    private static final double[] SAG = new double[SIDE * SIDE];
    private static final long[] SAG_KEY = new long[SIDE * SIDE];
    private static final float[] Y = new float[SIDE * SIDE];
    private static final float[] GLOW = new float[SIDE * SIDE];

    private HushRenderer() {}

    public static void init() {
        Arrays.fill(SAG_KEY, Long.MIN_VALUE);
        LevelRenderEvents.COLLECT_SUBMITS.register(HushRenderer::submit);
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
        int cx = (int) Math.round(camera.x / STEP);
        int cz = (int) Math.round(camera.z / STEP);
        for (int i = 0; i < SIDE; i++) {
            for (int j = 0; j < SIDE; j++) {
                int gx = cx + i - REACH;
                int gz = cz + j - REACH;
                double x = gx * STEP;
                double z = gz * STEP;
                double y = rest + sag(gx, gz) - HushShape.drawnDown(lobe, x, z);
                double r = ripple[2];
                double lit = 0;
                if (r >= 0) {
                    double d = Math.hypot(x - ripple[0], z - ripple[1]);
                    double ring = Math.exp(-(d - r) * (d - r) / 5.0) + 0.5 * Math.exp(-(d - r + 5) * (d - r + 5) / 4.0);
                    lit = ring * Math.max(0, 1 - r / 40);
                    y -= 0.9 * lit;
                }
                Y[i * SIDE + j] = (float) (y - camera.y);
                GLOW[i * SIDE + j] = (float) lit;
            }
        }
        Sheet skin = new Sheet(level, camera, cx, cz, false);
        Sheet veins = new Sheet(level, camera, cx, cz, true);
        RenderType skinType = RenderTypes.entityTranslucentEmissive(texture(""));
        RenderType glowType = RenderTypes.entityTranslucentEmissive(texture("_glowmask"));
        context.submitNodeCollector().submitCustomGeometry(context.poseStack(), skinType, skin);
        context.submitNodeCollector().order(1).submitCustomGeometry(context.poseStack(), glowType, veins);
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
            for (int i = 1; i < SIDE - 2; i++) {
                for (int j = 1; j < SIDE - 2; j++) {
                    double ox = i - REACH;
                    double oz = j - REACH;
                    if (ox * ox + oz * oz > (REACH - 1) * (REACH - 1)) {
                        continue;
                    }
                    corner(pose, vertices, i, j);
                    corner(pose, vertices, i, j + 1);
                    corner(pose, vertices, i + 1, j + 1);
                    corner(pose, vertices, i + 1, j);
                }
            }
        }

        private void corner(PoseStack.Pose pose, VertexConsumer vertices, int i, int j) {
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
                double alpha = tuned.veinRest() + slope * tuned.veinFold() + GLOW[at];
                color = ARGB.color(
                        (float) Math.min(1, alpha), tuned.vein()); // colour-ok: the theme's colour with alpha
            } else {
                int block = level.getBrightness(LightLayer.BLOCK, BlockPos.containing(x, y + camera.y - 2, z));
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
