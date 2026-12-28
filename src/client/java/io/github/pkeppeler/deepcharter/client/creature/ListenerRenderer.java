package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.renderer.GeoReplacedEntityRenderer;
import com.geckolib.renderer.base.GeoRenderState;
import io.github.pkeppeler.deepcharter.creature.listener.Listener;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;

/** Draws a Listener (#928) from the model, texture and animations of {@link ListenerAssets}. */
public final class ListenerRenderer
        extends GeoReplacedEntityRenderer<ListenerAnimatable, Listener, ListenerRenderState> {
    private static final float SHADOW_RADIUS = 0.6f;
    private static final int OWN_LIGHT = 13;

    public ListenerRenderer(EntityRendererProvider.Context context) {
        super(context, checkedModel(context), new ListenerAnimatable());
        shadowRadius = SHADOW_RADIUS;
        withRenderLayer(new ListenerGlowLayer(this));
    }

    private static ListenerModel checkedModel(EntityRendererProvider.Context context) {
        ListenerAssets.check(context.getResourceManager());
        return new ListenerModel();
    }

    @Override
    public ListenerRenderState createRenderState(ListenerAnimatable animatable, Listener listener) {
        return new ListenerRenderState();
    }

    @Override
    public void extractRenderState(Listener listener, ListenerRenderState state, float partialTick) {
        state.phase = listener.phase();
        super.extractRenderState(listener, state, partialTick);
    }

    /** It is of the crystal that lights the layer, so it is never darker than the points it stands among. */
    @Override
    protected int getBlockLightLevel(Listener listener, BlockPos pos) {
        return Math.max(OWN_LIGHT, super.getBlockLightLevel(listener, pos));
    }

    /** One that stands is a cluster of crystal to look at, and a cluster throws no shadow. */
    @Override
    protected float getShadowRadius(ListenerRenderState state) {
        return state.phase == Listener.Phase.STAND ? 0f : super.getShadowRadius(state);
    }

    /** Its arms reach past its box. */
    @Override
    public AABB getBoundingBoxForCulling(Listener listener, float partialTick) {
        return super.getBoundingBoxForCulling(listener, partialTick).inflate(ListenerAssets.CULL_REACH_BLOCKS);
    }

    @Override
    protected float getDeathMaxRotation(GeoRenderState renderState) {
        return 0f;
    }

    /** No red flash: crystal does not bleed. */
    @Override
    public int getPackedOverlay(ListenerAnimatable animatable, Listener listener, float u, float partialTick) {
        return OverlayTexture.NO_OVERLAY;
    }
}
