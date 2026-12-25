package io.github.pkeppeler.deepcharter.client.scanner.xray;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.systems.TimerQuery;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayRegion.Layer;
import io.github.pkeppeler.deepcharter.client.theme.XrayLook;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.Vec3;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

/**
 * Draws the 3D view of the mine (#2292) to a texture that the screen shows, the way the game draws an entity in a
 * screen. The buffers stay on the graphics card, and nothing is drawn again while neither the eye nor the mine moves.
 *
 * <p>Nothing is sorted: each kind of shape blends so that its order does not show (ADR 0249).
 */
final class XrayRenderer extends PictureInPictureRenderer<XrayRenderState> {
    private static final float NEAR = 0.5f;
    private static final float FAR = 16_384;

    /** The least pixels a block fills where the near shapes are drawn: under it two blocks are one cell. */
    private static final double NEAR_PIXELS = 1.25;

    // The shapes of marks, as xray_point.fsh counts them.
    private static final float SQUARE = 0;
    private static final float DIAMOND = 1;
    private static final float ROUND = 2;

    /** Light as strong as its alpha. */
    private static final BlendFunction FAINT_LIGHT = new BlendFunction(BlendFactor.SRC_ALPHA, BlendFactor.ONE);

    // Not registered with the game, which would stop at start-up on a driver that refuses one. They are compiled when
    // the view is first drawn, and one that fails refuses the view alone.
    private static final RenderPipeline SOLID =
            shapes("xray_solid", "minecraft:core/position_color", ColorTargetState.DEFAULT, true);
    private static final RenderPipeline CAVES = shapes(
            "xray_caves", "minecraft:core/position_color", new ColorTargetState(BlendFunction.TRANSLUCENT), false);
    private static final RenderPipeline SHELL =
            shapes("xray_shell", "deepcharter:core/xray_shell", new ColorTargetState(FAINT_LIGHT), false);
    private static final RenderPipeline ORE = points("xray_ore", new ColorTargetState(BlendFunction.MAX), false);
    private static final RenderPipeline TRAIL = points("xray_trail", ColorTargetState.DEFAULT, true);
    private static final RenderPipeline SIGNS =
            points("xray_signs", new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA), false);

    /** What the texture shows, so that a frame like the last one costs nothing. */
    private record Shown(XrayModel model, int version, XrayCamera camera, XrayOre ore) {}

    /** A region in sight, and whether it is near enough for its blocks. */
    private record InSight(XrayRegion region, boolean near) {}

    /** The texture drawn to and its depth. */
    private record Target(GpuTexture colour, GpuTextureView colourView, GpuTexture depth, GpuTextureView depthView) {
        static Target of(int width, int height) {
            GpuDevice device = RenderSystem.getDevice();
            // What was made before one of them is refused, the last first.
            Deque<Runnable> made = new ArrayDeque<>();
            try {
                GpuTexture colour = device.createTexture(
                        "deepcharter x-ray",
                        GpuTexture.USAGE_RENDER_ATTACHMENT
                                | GpuTexture.USAGE_TEXTURE_BINDING
                                | GpuTexture.USAGE_COPY_DST,
                        GpuFormat.RGBA8_UNORM,
                        width,
                        height,
                        1,
                        1);
                made.push(colour::close);
                GpuTextureView colourView = device.createTextureView(colour);
                made.push(colourView::close);
                GpuTexture depth = device.createTexture(
                        "deepcharter x-ray depth",
                        GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_DST,
                        GpuFormat.D32_FLOAT,
                        width,
                        height,
                        1,
                        1);
                made.push(depth::close);
                return new Target(colour, colourView, depth, device.createTextureView(depth));
            } catch (RuntimeException e) {
                made.forEach(Runnable::run);
                throw e;
            }
        }

        void close() {
            colourView.close();
            colour.close();
            depthView.close();
            depth.close();
        }
    }

    private final Projection projection = new Projection();
    private @Nullable ProjectionMatrixBuffer projectionBuffer;
    private @Nullable TimerQuery timer;
    private @Nullable Target target;
    private @Nullable Shown shown;

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }

    private static RenderPipeline.Builder builder(String name) {
        return RenderPipeline.builder()
                .withLocation(id("pipeline/" + name))
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS);
    }

    /** Coloured shapes, by the game's own shaders but for the shell's corners, which grow dim with the distance. */
    private static RenderPipeline shapes(String name, String corners, ColorTargetState colour, boolean hides) {
        return builder(name)
                .withVertexShader(Identifier.parse(corners))
                .withFragmentShader("core/position_color")
                .withColorTargetState(colour)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, hides))
                .build();
    }

    /** Squares that face the eye, each round one place. */
    private static RenderPipeline points(String name, ColorTargetState colour, boolean hides) {
        return builder(name)
                .withVertexShader(id("core/xray_point"))
                .withFragmentShader(id("core/xray_point"))
                .withColorTargetState(colour)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, hides))
                .withCull(false)
                .build();
    }

    @Override
    public void prepare(XrayRenderState state, GuiRenderState gui, FeatureRenderDispatcher features, int guiScale) {
        if (state.model().isRefused()) {
            return;
        }
        try {
            show(state, gui, guiScale);
        } catch (RuntimeException e) {
            // Any of the graphics card's refusals: a buffer, a texture or a shader. The screen says so.
            state.model().refuse(e);
            letGo();
        }
    }

    private void show(XrayRenderState state, GuiRenderState gui, int guiScale) {
        XrayModel model = state.model();
        state.stats().frame();
        model.update();
        int width = Math.max(1, (state.x1() - state.x0()) * guiScale);
        int height = Math.max(1, (state.y1() - state.y0()) * guiScale);
        Target into = target;
        if (into == null || into.colour().getWidth(0) != width || into.colour().getHeight(0) != height) {
            if (into != null) {
                target = null;
                into.close();
            }
            into = Target.of(width, height);
            target = into;
            shown = null;
        }
        Shown now = new Shown(model, model.version(), state.camera(), state.ore());
        if (!now.equals(shown)) {
            draw(into, state, width, height);
            shown = now;
        }
        readTimer(state.stats());
        gui.addBlitToCurrentLayer(new BlitRenderState(
                RenderPipelines.GUI_TEXTURED_PREMULTIPLIED_ALPHA,
                TextureSetup.singleTexture(
                        into.colourView(), RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST)),
                state.pose(),
                state.x0(),
                state.y0(),
                state.x1(),
                state.y1(),
                0,
                1,
                1,
                0,
                -1,
                state.scissorArea(),
                state.bounds()));
    }

    private void draw(Target into, XrayRenderState state, int width, int height) {
        long start = System.nanoTime();
        XrayModel model = state.model();
        XrayLook look = model.look();
        Matrix4f view = state.camera().view(model.anchor());
        projection.setupPerspective(NEAR, FAR, XrayCamera.FIELD, width, height);
        if (projectionBuffer == null) {
            projectionBuffer = new ProjectionMatrixBuffer("deepcharter x-ray");
        }
        Vector4f back = ARGB.vector4fFromARGB32(ARGB.opaque(look.backColor())); // colour-ok: the theme's
        GpuBufferSlice projected = projectionBuffer.getBuffer(projection);
        List<InSight> inSight = inSight(model, state.camera(), view, height);
        int most = inSight.stream()
                .mapToInt(seen -> seen.region().mostQuads())
                .max()
                .orElse(0);
        RenderSystem.AutoStorageIndexBuffer indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        GpuBuffer index = indices.getBuffer(6 * Math.max(1, most));

        List<Step> steps = steps(look, view, state.ore(), width, height);
        boolean timed = beginTimer();
        int quads = 0;
        int draws = 0;
        try (RenderPass pass = RenderSystem.getDevice()
                .createCommandEncoder()
                .createRenderPass(
                        () -> "deepcharter x-ray",
                        into.colourView(),
                        Optional.of(back),
                        into.depthView(),
                        OptionalDouble.of(RenderSystem.DEFAULT_DEPTH_CLEAR_VALUE))) {
            for (Step step : steps) {
                pass.setPipeline(RenderSystem.getCompiledPipeline(step.pipeline()));
                pass.setUniform("Projection", projected);
                pass.setUniform("DynamicTransforms", step.transforms());
                pass.setIndexBuffer(index, indices.type());
                for (GpuBuffer buffer : model.heap().buffers()) {
                    XrayDraws parts = new XrayDraws();
                    for (InSight seen : inSight) {
                        for (Layer layer : seen.near() ? step.near() : step.far()) {
                            if (seen.region().buffer() == buffer
                                    && seen.region().quads(layer) > 0) {
                                parts.add(
                                        seen.region().firstCorner(layer),
                                        seen.region().quads(layer));
                            }
                        }
                    }
                    if (parts.quads() > 0) {
                        pass.setVertexBuffer(0, buffer.slice());
                        draws += parts.draw(pass);
                        quads += parts.quads();
                    }
                }
            }
        }
        if (timed && timer != null) {
            timer.endProfile();
        }
        state.stats()
                .drawn(
                        System.nanoTime() - start,
                        new XrayStats.Load(2 * quads, draws, model.heap().bytes()));
    }

    /** One kind of shape, and which layers of a near and of a far region are of it. */
    private record Step(RenderPipeline pipeline, GpuBufferSlice transforms, List<Layer> near, List<Layer> far) {}

    /** What is drawn after what: a tunnel seen from afar lies over all that would hide it. */
    private static List<Step> steps(XrayLook look, Matrix4f view, XrayOre ore, int width, int height) {
        GpuBufferSlice plain = transforms(view, new Vector4f(1), new Vector3f());
        // The numbers that xray_shell.vsh and xray_point.vsh read, which say what each is. A mark that is gone under -1
        // pixels never fades.
        GpuBufferSlice shell = transforms(
                view, new Vector4f(1), new Vector3f(height, (float) look.shellPixels(), look.shellFarPercent() / 100f));
        GpuBufferSlice marks = fading(view, look, SQUARE, height);
        GpuBufferSlice trail = lasting(view, look.tunnelPixels(), SQUARE, 100, width, height);
        GpuBufferSlice gas = fading(view, look, ROUND, height);
        GpuBufferSlice finds = lasting(view, look.findPixels(), DIAMOND, look.markGlowPercent(), width, height);
        List<Step> steps = new ArrayList<>(List.of(
                new Step(SOLID, plain, List.of(Layer.NEAR_SOLID), List.of(Layer.FAR_SOLID)),
                new Step(CAVES, plain, List.of(Layer.NEAR_CAVES), List.of(Layer.FAR_CAVES)),
                new Step(SHELL, shell, List.of(Layer.SHELL), List.of(Layer.SHELL))));
        switch (ore) {
            case ALL ->
                steps.add(new Step(
                        ORE,
                        marks,
                        List.of(Layer.NEAR_ORE, Layer.NEAR_DEEP_ORE),
                        List.of(Layer.FAR_ORE, Layer.FAR_DEEP_ORE)));
            case NEAR -> steps.add(new Step(ORE, marks, List.of(Layer.NEAR_ORE), List.of(Layer.FAR_ORE)));
            case NONE -> {}
        }
        steps.add(new Step(TRAIL, trail, List.of(), List.of(Layer.TRAIL)));
        steps.add(new Step(SIGNS, gas, List.of(Layer.NEAR_GAS), List.of(Layer.FAR_GAS)));
        steps.add(new Step(SIGNS, finds, List.of(Layer.FINDS), List.of(Layer.FINDS)));
        return steps;
    }

    /** For marks of {@code shape} that fade out with the distance. */
    private static GpuBufferSlice fading(Matrix4f view, XrayLook look, float shape, int height) {
        return transforms(
                view,
                new Vector4f((float) look.markGonePixels(), (float) look.markFullPixels(), height, shape),
                new Vector3f(0, 0, look.markGlowPercent() / 100f));
    }

    /** For marks of {@code shape} that are never under {@code least} pixels wide and never fade. */
    private static GpuBufferSlice lasting(
            Matrix4f view, double least, float shape, int glowPercent, int width, int height) {
        return transforms(
                view,
                new Vector4f(-1, 0, height, shape),
                new Vector3f((float) least / width, (float) least / height, glowPercent / 100f));
    }

    private static GpuBufferSlice transforms(Matrix4f view, Vector4f first, Vector3f second) {
        return RenderSystem.getDynamicUniforms().writeTransform(view, first, second, new Matrix4f());
    }

    private List<InSight> inSight(XrayModel model, XrayCamera camera, Matrix4f view, int height) {
        FrustumIntersection sight = new FrustumIntersection(new Matrix4f()
                .setPerspective(
                        (float) Math.toRadians(XrayCamera.FIELD), projection.width() / projection.height(), NEAR, FAR)
                .mul(view));
        Vec3 eye = camera.eye();
        float half = XrayRegion.BLOCKS / 2f;
        List<InSight> found = new ArrayList<>();
        model.regions().long2ObjectEntrySet().fastForEach(entry -> {
            Vec3 middle = XrayRegion.middle(entry.getLongKey());
            float x = (float) (middle.x - model.anchor().getX());
            float y = (float) (middle.y - model.anchor().getY());
            float z = (float) (middle.z - model.anchor().getZ());
            if (sight.testAab(x - half, y - half, z - half, x + half, y + half, z + half)) {
                boolean near = XrayCamera.pixelsABlock(height, middle.distanceTo(eye) - half) >= NEAR_PIXELS;
                found.add(new InSight(entry.getValue(), near));
            }
        });
        return found;
    }

    private boolean beginTimer() {
        if (timer == null) {
            timer = new TimerQuery();
        }
        if (timer.getStatus() != TimerQuery.Status.NOT_RECORDING) {
            return false;
        }
        timer.beginProfile();
        return true;
    }

    private void readTimer(XrayStats stats) {
        if (timer != null && timer.getStatus() == TimerQuery.Status.NOT_RECORDING) {
            stats.gpu(timer.get());
        }
    }

    @Override
    public Class<XrayRenderState> getRenderStateClass() {
        return XrayRenderState.class;
    }

    @Override
    protected void renderToTexture(XrayRenderState state, PoseStack pose, SubmitNodeCollector collector) {
        throw new UnsupportedOperationException("prepare draws the view itself, with buffers of its own");
    }

    @Override
    protected String getTextureLabel() {
        return "deepcharter x-ray";
    }

    @Override
    public void close() {
        super.close();
        letGo();
    }

    /** Frees all it has on the graphics card and forgets the mine: a view that is shown again makes them anew. */
    void letGo() {
        shown = null;
        if (target != null) {
            target.close();
            target = null;
        }
        if (projectionBuffer != null) {
            projectionBuffer.close();
            projectionBuffer = null;
        }
        if (timer != null) {
            timer.close();
            timer = null;
        }
    }
}
