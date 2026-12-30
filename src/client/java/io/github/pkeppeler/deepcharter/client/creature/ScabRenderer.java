package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.renderer.GeoReplacedEntityRenderer;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.RenderPassInfo;
import com.google.common.collect.MapMaker;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pkeppeler.deepcharter.creature.scab.Scab;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import java.util.Map;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;

/**
 * Draws a Scab (#931) from the model, texture and animations of {@link ScabAssets}: its feet to the floor, the wall or
 * the roof it holds on to ({@link ScabStance}).
 */
public final class ScabRenderer extends GeoReplacedEntityRenderer<ScabAnimatable, Scab, ScabRenderState> {
    private static final float SHADOW_RADIUS = 0.5f;
    private static final float HALF_A_CELL = 0.5f;

    private final Map<Scab, ScabStance> stances = new MapMaker().weakKeys().makeMap();

    public ScabRenderer(EntityRendererProvider.Context context) {
        super(context, checkedModel(context), new ScabAnimatable());
        shadowRadius = SHADOW_RADIUS;
        withRenderLayer(new ScabGlowLayer(this));
    }

    private static ScabModel checkedModel(EntityRendererProvider.Context context) {
        ScabAssets.check(context.getResourceManager());
        return new ScabModel();
    }

    @Override
    public ScabRenderState createRenderState(ScabAnimatable animatable, Scab scab) {
        return new ScabRenderState();
    }

    @Override
    public void extractRenderState(Scab scab, ScabRenderState state, float partialTick) {
        state.walks = scab.walks();
        ScabStance stance = stances.computeIfAbsent(scab, seen -> new ScabStance(seen.getYRot()));
        stance.look(
                new LoadedBlocks(scab.level()),
                scab.position(),
                scab.position().subtract(scab.xo, scab.yo, scab.zo),
                scab.tickCount);
        state.turn.set(stance.turn(partialTick));
        super.extractRenderState(scab, state, partialTick);
    }

    @Override
    protected void applyRotations(
            RenderPassInfo<ScabRenderState> renderPassInfo, PoseStack poseStack, float nativeScale) {
        // About the middle of its cell, so that its feet come to whichever side of it they turn to.
        poseStack.translate(0f, HALF_A_CELL, 0f);
        poseStack.mulPose(new Matrix4f().rotation(renderPassInfo.renderState().turn));
        poseStack.translate(0f, -HALF_A_CELL, 0f);
    }

    /** It is several times as long as its box. */
    @Override
    public AABB getBoundingBoxForCulling(Scab scab, float partialTick) {
        return super.getBoundingBoxForCulling(scab, partialTick).inflate(ScabAssets.CULL_REACH_BLOCKS);
    }

    @Override
    protected float getDeathMaxRotation(GeoRenderState renderState) {
        return 0f;
    }

    /** No red flash: it is rock and cold flesh. */
    @Override
    public int getPackedOverlay(ScabAnimatable animatable, Scab scab, float u, float partialTick) {
        return OverlayTexture.NO_OVERLAY;
    }
}
