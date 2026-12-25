package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.renderer.GeoReplacedEntityRenderer;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.RenderPassInfo;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pkeppeler.deepcharter.creature.Limpet;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Draws a limpet (#921) from the model, texture and animations of {@link LimpetAssets}, with its foot on what it sits
 * on: the rock's face, the plate of a hull or the front of a suit. One on a hull is placed from the pod as this frame
 * draws it, and not from its own synced place, so it rides the plate without a shiver.
 */
public final class LimpetRenderer extends GeoReplacedEntityRenderer<LimpetAnimatable, Limpet, LimpetRenderState> {
    private static final Vector3f UP = new Vector3f(0, 1, 0);
    /** Blocks its foot is drawn off the plate, so that the two never share a plane: a cab window shows both. */
    private static final double OFF_THE_PLATE = 0.03;

    /** Radians between the turns of two limpets with ids next to each other: far from any whole share of a circle. */
    private static final float TURN_EACH = 2.4f;

    public LimpetRenderer(EntityRendererProvider.Context context) {
        super(context, checkedModel(context), new LimpetAnimatable());
        withRenderLayer(new LimpetGlowLayer(this));
    }

    private static LimpetModel checkedModel(EntityRendererProvider.Context context) {
        LimpetAssets.check(context.getResourceManager());
        return new LimpetModel();
    }

    @Override
    public LimpetRenderState createRenderState(LimpetAnimatable animatable, Limpet limpet) {
        return new LimpetRenderState();
    }

    @Override
    public void extractRenderState(Limpet limpet, LimpetRenderState state, float partialTick) {
        state.phase = limpet.phase();
        state.open = state.phase == Limpet.Phase.ROCK || state.phase == Limpet.Phase.SWIM;
        state.turn = limpet.getId() * TURN_EACH;
        super.extractRenderState(limpet, state, partialTick);
        Entity holder = limpet.holder();
        Vec3 at = new Vec3(state.x, state.y, state.z);
        Vec3 out = new Vec3(0, 1, 0);
        double half = limpet.getBbHeight() / 2;
        switch (state.phase) {
            case ROCK -> {
                Direction face = limpet.face();
                out = face.getUnitVec3();
                at = at.add(0, half, 0).subtract(out.scale(limpet.halfAlong(face)));
            }
            case SWIM -> {
                out = limpet.way(partialTick).reverse();
                at = at.add(0, half, 0);
            }
            case HULL -> {
                if (holder instanceof PodEntity pod) {
                    float yaw = pod.getYRot(partialTick);
                    out = limpet.spot().outward(yaw);
                    at = pod.getPosition(partialTick)
                            .add(limpet.spot().plate(pod.chassis(), yaw))
                            .add(out.scale(OFF_THE_PLATE));
                }
            }
            case SUIT -> {
                if (holder != null) {
                    out = Vec3.directionFromRotation(0, holder.getYRot(partialTick));
                    at = holder.getPosition(partialTick)
                            .add(out.x * Limpet.SUIT_DEPTH, Limpet.CHEST_HEIGHT, out.z * Limpet.SUIT_DEPTH);
                }
            }
            case SHUT -> {}
        }
        state.x = at.x;
        state.y = at.y;
        state.z = at.z;
        state.out.set(out.x, out.y, out.z);
    }

    /** Its crown along {@link LimpetRenderState#out}: it has no yaw. */
    @Override
    protected void applyRotations(
            RenderPassInfo<LimpetRenderState> renderPassInfo, PoseStack poseStack, float nativeScale) {
        LimpetRenderState state = renderPassInfo.renderState();
        poseStack.mulPose(new Matrix4f()
                .rotation(new Quaternionf().rotationTo(UP, state.out).rotateY(state.turn)));
    }

    @Override
    public AABB getBoundingBoxForCulling(Limpet limpet, float partialTick) {
        // Drawn on a plate that can stand a block inside the box it is held at.
        return super.getBoundingBoxForCulling(limpet, partialTick).inflate(LimpetAssets.CULL_REACH_BLOCKS + 1);
    }

    @Override
    protected float getDeathMaxRotation(GeoRenderState renderState) {
        return 0f;
    }

    /** No red flash: a hit shuts it. */
    @Override
    public int getPackedOverlay(LimpetAnimatable animatable, Limpet limpet, float u, float partialTick) {
        return OverlayTexture.NO_OVERLAY;
    }
}
