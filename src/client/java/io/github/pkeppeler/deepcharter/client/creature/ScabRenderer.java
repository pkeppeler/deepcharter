package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.renderer.GeoReplacedEntityRenderer;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.RenderPassInfo;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pkeppeler.deepcharter.creature.scab.Scab;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;

/**
 * Draws a Scab (#931) from the model, texture and animations of {@link ScabAssets}: along the ground as along a wall,
 * with its feet to what it holds on to.
 */
public final class ScabRenderer extends GeoReplacedEntityRenderer<ScabAnimatable, Scab, ScabRenderState> {
    private static final float SHADOW_RADIUS = 0.5f;
    /** Blocks from the middle of its cell, where it is, to the wall it climbs. */
    private static final float TO_THE_WALL = 0.5f;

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
        state.yaw = scab.getYRot(partialTick);
        state.pitch = scab.getXRot(partialTick);
        super.extractRenderState(scab, state, partialTick);
    }

    @Override
    protected void applyRotations(
            RenderPassInfo<ScabRenderState> renderPassInfo, PoseStack poseStack, float nativeScale) {
        ScabRenderState state = renderPassInfo.renderState();
        poseStack.mulPose(
                new Matrix4f().rotateY((180f - state.yaw) * Mth.DEG_TO_RAD).rotateX(-state.pitch * Mth.DEG_TO_RAD));
        poseStack.translate(0f, -TO_THE_WALL * Mth.abs(Mth.sin(state.pitch * Mth.DEG_TO_RAD)), 0f);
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
