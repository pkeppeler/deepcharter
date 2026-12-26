package io.github.pkeppeler.deepcharter.client.creature.hush;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.layer.BreachVoidCover;
import io.github.pkeppeler.deepcharter.client.theme.HushLook;
import io.github.pkeppeler.deepcharter.creature.hush.HushShape;
import io.github.pkeppeler.deepcharter.creature.hush.HushTuning;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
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
    /**
     * The orders the skin is submitted in, its veins one after it. It writes no depth, so what is nearer to the eye
     * goes after it: seen from under it, the creatures, pods and beams of the cavern (order 0); seen from over it, none
     * of them. The cover of the void ({@code BreachVoidCover}) goes before both, or it would be painted over the skin.
     */
    private static final int FROM_UNDER = BreachVoidCover.ORDER + 1;

    private static final int FROM_OVER = 1;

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
    /** Whether the skin hangs at each corner, the corner that says so, and the game time at which it was looked at. */
    private static final boolean[] OPEN = new boolean[SIDE * SIDE];

    private static final long[] OPEN_KEY = new long[SIDE * SIDE];
    private static final long[] OPEN_AT = new long[SIDE * SIDE];
    /** Ticks after which a corner is looked at again, for what has been dug or built there. */
    private static final int OPEN_TICKS = 40;
    /** Blocks of air that make a way out of a place open. */
    private static final int OPEN_BLOCKS = 6;
    /** The eight ways, each beside the next, and how many side by side a cavern's corner has: a tunnel has fewer. */
    private static final int[][] WAYS = {{1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1}};

    private static final int CORNER = 3;
    /** Blocks a lobe is drawn down by where it is shown whatever is round it: what may hold a person is always seen. */
    private static final double SHOWN = 0.5;

    private static final boolean[] HANGS = new boolean[SIDE * SIDE];
    private static final float[] Y = new float[SIDE * SIDE];
    private static final float[] GLOW = new float[SIDE * SIDE];

    private HushRenderer() {}

    public static void init() {
        Arrays.fill(SAG_KEY, Long.MIN_VALUE);
        Arrays.fill(OPEN_KEY, Long.MIN_VALUE);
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
        double rest = HushShape.restHeight(
                LayerChain.layerAt(level, Mth.floor(camera.y)).orElseThrow());
        float partial = context.levelState().worldPartialTicks;
        RenderType skinType = RenderTypes.entityTranslucentEmissive(texture(""));
        double over = rest + HushShape.sag(camera.x, camera.z);
        for (HushShape.Lobe lobe : ClientHush.lobes(partial)) {
            over = Math.min(
                    over, rest + HushShape.sag(camera.x, camera.z) - HushShape.drawnDown(lobe, camera.x, camera.z));
        }
        int order = camera.y < over ? FROM_UNDER : FROM_OVER;
        if (isInView(context.levelState().cameraRenderState.cullFrustum, camera, rest, ClientHush.lobes(partial))) {
            List<Sheet> sheets = sheets(level, camera, rest, partial);
            RenderType glowType = RenderTypes.entityTranslucentEmissive(texture("_glowmask"));
            context.submitNodeCollector()
                    .order(order)
                    .submitCustomGeometry(context.poseStack(), skinType, sheets.getFirst());
            context.submitNodeCollector()
                    .order(order + 1)
                    .submitCustomGeometry(context.poseStack(), glowType, sheets.getLast());
        }
        HushTendons.submit(context, level, camera, rest, partial, skinType, order);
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
        return sheets(level, pos -> level.getBlockState(pos).isAir(), ClientHush.lobes(partial), camera, rest, partial);
    }

    private static List<Sheet> sheets(
            ClientLevel level,
            Predicate<BlockPos> air,
            List<HushShape.Lobe> lobes,
            Vec3 camera,
            double rest,
            float partial) {
        List<ClientHush.Ripple> ripples = ClientHush.ripples();
        int cx = (int) Math.round(camera.x / STEP);
        int cz = (int) Math.round(camera.z / STEP);
        long now = level.getGameTime();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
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
                HANGS[i * SIDE + j] = down > SHOWN || open(air, at, gx, gz, rest, now);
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

    /** As the other, for blocks that are {@code air} or rock and the {@code lobes} given. */
    // test-seam: HushClientTest sets the rock and the lobe, which its client has no Quiet for
    public static void write(
            ClientLevel level,
            Predicate<BlockPos> air,
            List<HushShape.Lobe> lobes,
            Vec3 camera,
            double rest,
            VertexConsumer out) {
        for (Sheet sheet : sheets(level, air, lobes, camera, rest, 1f)) {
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
                double fade = Math.max(0, 1 - age / ripple.ticks);
                wave += ripple.strength
                        * fade
                        * (Math.exp(-off * off / 5) + 0.5 * Math.exp(-(off + 5) * (off + 5) / 4));
            }
        }
        return Math.min(ClientHush.MOST, wave);
    }

    /** {@link #isOpen} at a corner of the resting skin, as it was found at most {@link #OPEN_TICKS} ago. */
    private static boolean open(
            Predicate<BlockPos> air, BlockPos.MutableBlockPos at, int gx, int gz, double rest, long now) {
        int slot = slot(gx, gz);
        long key = ChunkPos.pack(gx, gz);
        // Looked at again in turns, so that only the first frame of a place looks at them all.
        long due = OPEN_AT[slot] + OPEN_TICKS + slot % OPEN_TICKS;
        if (OPEN_KEY[slot] != key || now >= due || now < OPEN_AT[slot]) {
            OPEN_KEY[slot] = key;
            OPEN_AT[slot] = now;
            OPEN[slot] = isOpen(air, at, gx * STEP, rest + sag(gx, gz), gz * STEP);
        }
        return OPEN[slot];
    }

    /**
     * Whether the skin hangs at (x, y, z): in the open cavern, and in a gap between two of its columns, but not in a
     * shaft, a tunnel or a small room that was dug through rock at that height.
     */
    // test-seam: HushClientTest asks it of shafts and walls of its own
    public static boolean isOpen(Predicate<BlockPos> air, BlockPos.MutableBlockPos at, double x, double y, double z) {
        if (isCavern(air, at, x, y, z)) {
            return true;
        }
        for (int[] way : WAYS) {
            if (isFree(air, at, x, y, z, way)
                    && isCavern(air, at, x + way[0] * OPEN_BLOCKS, y, z + way[1] * OPEN_BLOCKS)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a quarter of what is round (x, y, z) is open: three ways side by side. */
    private static boolean isCavern(
            Predicate<BlockPos> air, BlockPos.MutableBlockPos at, double x, double y, double z) {
        int beside = 0;
        for (int i = 0; i < WAYS.length + CORNER - 1; i++) {
            beside = isFree(air, at, x, y, z, WAYS[i % WAYS.length]) ? beside + 1 : 0;
            if (beside == CORNER) {
                return true;
            }
        }
        return false;
    }

    private static boolean isFree(
            Predicate<BlockPos> air, BlockPos.MutableBlockPos at, double x, double y, double z, int[] way) {
        for (int block = 0; block <= OPEN_BLOCKS; block++) {
            if (!air.test(at.set(x + way[0] * block, y, z + way[1] * block))) {
                return false;
            }
        }
        return true;
    }

    private static int slot(int gx, int gz) {
        return Math.floorMod(gx, SIDE) * SIDE + Math.floorMod(gz, SIDE);
    }

    private static double sag(int gx, int gz) {
        int slot = slot(gx, gz);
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
                    int at = i * SIDE + j;
                    boolean hangs = HANGS[at] || HANGS[at + 1] || HANGS[at + SIDE] || HANGS[at + SIDE + 1];
                    if (!hangs || ox * ox + oz * oz > (REACH - 1) * (REACH - 1)) {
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
