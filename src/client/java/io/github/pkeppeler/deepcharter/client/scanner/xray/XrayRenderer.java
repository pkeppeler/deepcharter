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
import java.util.ArrayList;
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
 * <p>Nothing is sorted. What has been dug hides what is behind it; the walls of caves are all but one colour, so
 * their order does not show; the brightest mark shows; and the shell adds light, in any order.
 */
final class XrayRenderer extends PictureInPictureRenderer<XrayRenderState> {
    private static final float NEAR = 0.5f;
    private static final float FAR = 16_384;

    /** The least pixels a block fills where the near shapes are drawn: under it two blocks are one cell. */
    private static final double NEAR_PIXELS = 1.25;

    /** Light as strong as its alpha. */
    private static final BlendFunction FAINT_LIGHT = new BlendFunction(BlendFactor.SRC_ALPHA, BlendFactor.ONE);

    private static final RenderPipeline SOLID = shapes("xray_solid", ColorTargetState.DEFAULT, true);
    private static final RenderPipeline CAVES =
            shapes("xray_caves", new ColorTargetState(BlendFunction.TRANSLUCENT), false);
    private static final RenderPipeline SHELL = shapes("xray_shell", new ColorTargetState(FAINT_LIGHT), false);
    private static final RenderPipeline POINTS = RenderPipelines.register(builder("xray_points")
            .withVertexShader(id("core/xray_point"))
            .withFragmentShader(id("core/xray_point"))
            .withColorTargetState(new ColorTargetState(BlendFunction.MAX))
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
            .withCull(false)
            .build());

    /** What the texture shows, so that a frame like the last one costs nothing. */
    private record Shown(XrayModel model, int version, XrayCamera camera) {}

    /** A region in sight, and whether it is near enough for its blocks. */
    private record InSight(XrayRegion region, boolean near) {}

    /** The texture drawn to and its depth. */
    private record Target(GpuTexture colour, GpuTextureView colourView, GpuTexture depth, GpuTextureView depthView) {
        static Target of(int width, int height) {
            GpuDevice device = RenderSystem.getDevice();
            GpuTexture colour = device.createTexture(
                    "deepcharter x-ray",
                    GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST,
                    GpuFormat.RGBA8_UNORM,
                    width,
                    height,
                    1,
                    1);
            GpuTexture depth = device.createTexture(
                    "deepcharter x-ray depth",
                    GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_DST,
                    GpuFormat.D32_FLOAT,
                    width,
                    height,
                    1,
                    1);
            return new Target(colour, device.createTextureView(colour), depth, device.createTextureView(depth));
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

    /** Coloured shapes by the game's own shader, so that nothing but the marks needs one of ours. */
    private static RenderPipeline shapes(String name, ColorTargetState colour, boolean hides) {
        return RenderPipelines.register(builder(name)
                .withVertexShader("core/position_color")
                .withFragmentShader("core/position_color")
                .withColorTargetState(colour)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, hides))
                .build());
    }

    @Override
    public void prepare(XrayRenderState state, GuiRenderState gui, FeatureRenderDispatcher features, int guiScale) {
        XrayModel model = state.model();
        state.stats().frame();
        model.update();
        int width = Math.max(1, (state.x1() - state.x0()) * guiScale);
        int height = Math.max(1, (state.y1() - state.y0()) * guiScale);
        Target into = target;
        if (into == null || into.colour().getWidth(0) != width || into.colour().getHeight(0) != height) {
            if (into != null) {
                into.close();
            }
            into = Target.of(width, height);
            target = into;
            shown = null;
        }
        Shown now = new Shown(model, model.version(), state.camera());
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
        // The most a mark's glow reaches past it, and the least it reaches itself, as a share of the view.
        Vector3f points = new Vector3f(
                (float) look.pointPixels() / width,
                (float) look.pointPixels() / height,
                look.pointGlowPercent() / 100f);
        GpuBufferSlice transforms =
                RenderSystem.getDynamicUniforms().writeTransform(view, new Vector4f(1), points, new Matrix4f());
        int most = inSight.stream()
                .mapToInt(seen -> seen.region().mostQuads())
                .max()
                .orElse(0);
        RenderSystem.AutoStorageIndexBuffer indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        GpuBuffer index = indices.getBuffer(6 * Math.max(1, most));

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
            for (Step step : Step.values()) {
                pass.setPipeline(RenderSystem.getCompiledPipeline(step.pipeline));
                pass.setUniform("Projection", projected);
                pass.setUniform("DynamicTransforms", transforms);
                pass.setIndexBuffer(index, indices.type());
                for (GpuBuffer buffer : model.heap().buffers()) {
                    XrayDraws parts = new XrayDraws();
                    for (InSight seen : inSight) {
                        Layer layer = seen.near() ? step.near : step.far;
                        if (seen.region().buffer() == buffer && seen.region().quads(layer) > 0) {
                            parts.add(
                                    seen.region().firstCorner(layer),
                                    seen.region().quads(layer));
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

    /** What is drawn after what: the marks shine through the caves, and the shell lies over all. */
    private enum Step {
        SOLID(XrayRenderer.SOLID, Layer.NEAR_SOLID, Layer.FAR_SOLID),
        CAVES(XrayRenderer.CAVES, Layer.NEAR_CAVES, Layer.FAR_CAVES),
        POINTS(XrayRenderer.POINTS, Layer.NEAR_POINTS, Layer.FAR_POINTS),
        SHELL(XrayRenderer.SHELL, Layer.SHELL, Layer.SHELL);

        private final RenderPipeline pipeline;
        private final Layer near;
        private final Layer far;

        Step(RenderPipeline pipeline, Layer near, Layer far) {
            this.pipeline = pipeline;
            this.near = near;
            this.far = far;
        }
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
            Vec3 middle = XrayModel.middle(entry.getLongKey());
            float x = (float) (middle.x - model.anchor().getX());
            float y = (float) (middle.y - model.anchor().getY());
            float z = (float) (middle.z - model.anchor().getZ());
            if (sight.testAab(x - half, y - half, z - half, x + half, y + half, z + half)) {
                boolean near = camera.pixelsABlock(height, middle.distanceTo(eye) - half) >= NEAR_PIXELS;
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
