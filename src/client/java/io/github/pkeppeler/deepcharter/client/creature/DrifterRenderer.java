package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.constant.DataTickets;
import com.geckolib.renderer.GeoReplacedEntityRenderer;
import com.geckolib.renderer.base.BoneSnapshots;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.RenderPassInfo;
import io.github.pkeppeler.deepcharter.creature.Drifter;
import io.github.pkeppeler.deepcharter.creature.DrifterVariant;
import java.util.Map;
import java.util.Objects;
import net.minecraft.SharedConstants;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;

/** Draws a drifter as its form's model, translucent with a glow of its own. */
public final class DrifterRenderer extends GeoReplacedEntityRenderer<DrifterAnimatable, Drifter, DrifterRenderState> {
    /** Blocks the tendrils of a jellyfish hang below, and a chain trails, past the hitbox. */
    private static final double CULL_MARGIN_BLOCKS = 3.0;
    /** What is left of the light of a full swell that is held, its flare being out: a lamp turned down. */
    private static final float HELD_LIGHT = 0.4f;

    private final Map<DrifterVariant, DrifterAssets.Motions> motions;

    public DrifterRenderer(EntityRendererProvider.Context context) {
        super(context, new DrifterModel(), new DrifterAnimatable());
        motions = DrifterAssets.read(context.getResourceManager());
        shadowRadius = 0f;
        withRenderLayer(new DrifterGlowLayer(this));
    }

    @Override
    public DrifterRenderState createRenderState(DrifterAnimatable animatable, Drifter drifter) {
        return new DrifterRenderState();
    }

    @Override
    public void extractRenderState(Drifter drifter, DrifterRenderState state, float partialTick) {
        state.drawn = drifter.isDrawn();
        state.variant = drifter.variant();
        state.swell = drifter.swell(partialTick);
        state.steady = drifter.steady(partialTick);
        state.burst = drifter.burstAge(partialTick);
        super.extractRenderState(drifter, state, partialTick);
        if (state.variant.turnsToNoise()) {
            // GeckoLib takes the body's yaw as it is at the tick, which steps; a husk is not ticked, and turns no more.
            float turned = state.burst > 0f ? 1f : partialTick;
            ((GeoRenderState) state)
                    .addGeckolibData(
                            DataTickets.ENTITY_BODY_YAW, Mth.rotLerp(turned, drifter.yBodyRotO, drifter.yBodyRot));
        }
        light(state);
    }

    /**
     * The light of this frame. The flare grows with the swell and flickers on the clock of the loops, so its beat never
     * quickens with the swell or as that sinks back. Once the drifter hears nothing the flare goes out and its own
     * light sinks, so that going quiet is seen to work before the swell sinks.
     */
    private void light(DrifterRenderState state) {
        DrifterAssets.Motions motion = motionsOf(state);
        float clock = (float) (((GeoRenderState) state).getAnimatableAge()
                / SharedConstants.TICKS_PER_SECOND
                % motion.flicker().length());
        float swell = state.swell * motion.swell().length();
        state.light = 1f - (1f - HELD_LIGHT) * state.steady * state.swell;
        state.flare =
                motion.swell().light(swell).y() * motion.flicker().light(clock).y() * (1f - state.steady);
        float solid = 1f;
        if (state.burst > 0f) {
            Vector3fc burst = motion.burst().light(state.burst / SharedConstants.TICKS_PER_SECOND);
            state.light *= burst.x();
            state.flare = state.flare * burst.x() + burst.y();
            solid = burst.z();
        }
        state.addGeckolibData(DataTickets.RENDER_COLOR, ARGB.white(solid));
    }

    private DrifterAssets.Motions motionsOf(DrifterRenderState state) {
        return Objects.requireNonNull(motions.get(state.variant), "read for each form");
    }

    /** Lets out the puffs of a burst, each from the bone it names. */
    @Override
    public void preRenderPass(RenderPassInfo<DrifterRenderState> pass, SubmitNodeCollector collector) {
        super.preRenderPass(pass, collector);
        if (pass.renderState().burst > 0f) {
            DrifterPuffs.burst(pass, motionsOf(pass.renderState()).burst());
        }
    }

    /** Lays the swell and the burst over the pose of the loops. */
    @Override
    public void adjustModelBonesForRender(RenderPassInfo<DrifterRenderState> pass, BoneSnapshots snapshots) {
        DrifterRenderState state = pass.renderState();
        DrifterAssets.Motions motion = motionsOf(state);
        boolean whole = state.burst == 0f;
        snapshots.ifPresent(DrifterMotion.TORN, torn -> torn.skipRender(whole).skipChildrenRender(whole));
        if (state.swell > 0f) {
            motion.swell().lay(state.swell * motion.swell().length(), snapshots);
        }
        if (state.burst > 0f) {
            motion.burst().lay(state.burst / SharedConstants.TICKS_PER_SECOND, snapshots);
        }
    }

    @Override
    public AABB getBoundingBoxForCulling(Drifter drifter, float partialTick) {
        return super.getBoundingBoxForCulling(drifter, partialTick).inflate(CULL_MARGIN_BLOCKS);
    }

    /** No red flash when it is hurt: it is a bladder, not a body. */
    @Override
    public int getPackedOverlay(DrifterAnimatable animatable, Drifter drifter, float u, float partialTick) {
        return OverlayTexture.NO_OVERLAY;
    }

    /** The skin is see-through, whichever form: the core shows inside it. */
    @Override
    public @Nullable RenderType getRenderType(DrifterRenderState state, Identifier texture) {
        return RenderTypes.entityTranslucent(texture);
    }
}
