package io.github.pkeppeler.deepcharter.client.creature.machine;

import com.geckolib.animation.RawAnimation;
import com.geckolib.constant.DataTickets;
import com.geckolib.renderer.GeoReplacedEntityRenderer;
import com.geckolib.renderer.base.GeoRenderState;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;

/** Draws one of the Company's machines from its {@link MachineAssets}, each with a {@link MachineGlowLayer}. */
public abstract class MachineRenderer<E extends Entity>
        extends GeoReplacedEntityRenderer<MachineAnimatable, E, MachineRenderState> {
    private static final float SHADOW = 0.6f;
    /** The light of its own lamps on its hull: it is seen in the dark, and lights nothing else. */
    private static final int OWN_LIGHT = 9;
    /** Blocks beyond its box that a limb of it may reach, in any pose. */
    private static final double CULL_REACH = 2.5;

    protected MachineRenderer(EntityRendererProvider.Context context, MachineAssets assets) {
        super(context, checkedModel(context, assets), new MachineAnimatable());
        shadowRadius = SHADOW;
    }

    private static MachineModel checkedModel(EntityRendererProvider.Context context, MachineAssets assets) {
        assets.check(context.getResourceManager());
        return new MachineModel(assets);
    }

    /** What {@code machine} does as it is drawn: one of the loops of its assets. */
    protected abstract RawAnimation pose(E machine);

    @Override
    public MachineRenderState createRenderState(MachineAnimatable animatable, E machine) {
        return new MachineRenderState();
    }

    @Override
    public void extractRenderState(E machine, MachineRenderState state, float partialTick) {
        state.pose = pose(machine);
        super.extractRenderState(machine, state, partialTick);
        // It has no head that turns before its body does: it faces where the server turned it.
        ((GeoRenderState) state).addGeckolibData(DataTickets.ENTITY_BODY_YAW, machine.getYRot(partialTick));
    }

    @Override
    protected int getBlockLightLevel(E machine, BlockPos pos) {
        return Math.max(OWN_LIGHT, super.getBlockLightLevel(machine, pos));
    }

    @Override
    public AABB getBoundingBoxForCulling(E machine, float partialTick) {
        return super.getBoundingBoxForCulling(machine, partialTick).inflate(CULL_REACH);
    }

    /** One that breaks is gone at once: it does not tip over. */
    @Override
    protected float getDeathMaxRotation(GeoRenderState renderState) {
        return 0f;
    }

    /** No red flash: it is no body. A blow shows as a line and a sound. */
    @Override
    public int getPackedOverlay(MachineAnimatable animatable, E machine, float u, float partialTick) {
        return OverlayTexture.NO_OVERLAY;
    }
}
