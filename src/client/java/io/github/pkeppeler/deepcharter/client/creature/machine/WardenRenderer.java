package io.github.pkeppeler.deepcharter.client.creature.machine;

import com.geckolib.animation.RawAnimation;
import com.geckolib.constant.DataTickets;
import com.geckolib.renderer.base.BoneSnapshots;
import com.geckolib.renderer.base.RenderPassInfo;
import io.github.pkeppeler.deepcharter.creature.warden.Warden;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.util.Mth;

/** Draws a warden of Checkpoint (#930): its head bows to whom it watches, and its one arm refuses and waves. */
public final class WardenRenderer extends MachineRenderer<Warden> {
    private static final String HEAD = "head";
    private static final String ARM = "arm";
    /** Pixels from its middle to the joint of the arm, in {@code tools/warden.py}. */
    private static final float JOINT = 10.5f;

    private static final RawAnimation REST = MachineAssets.WARDEN.loop("rest");
    private static final RawAnimation REFUSE = MachineAssets.WARDEN.loop("refuse");
    private static final RawAnimation WAVE = MachineAssets.WARDEN.loop("wave");

    public WardenRenderer(EntityRendererProvider.Context context) {
        super(context, MachineAssets.WARDEN);
        withRenderLayer(new MachineGlowLayer<>(this, MachineAssets.WARDEN));
    }

    @Override
    protected RawAnimation pose(Warden warden) {
        return switch (warden.gesture()) {
            case RESTS -> REST;
            case REFUSES -> REFUSE;
            case WAVES -> WAVE;
        };
    }

    /** The lamp in its palm is red as it refuses. */
    @Override
    public void extractRenderState(Warden warden, MachineRenderState state, float partialTick) {
        super.extractRenderState(warden, state, partialTick);
        state.alert = warden.gesture() == Warden.Gesture.REFUSES;
        state.leftArm = warden.isLeftArmed();
    }

    @Override
    public void adjustModelBonesForRender(RenderPassInfo<MachineRenderState> pass, BoneSnapshots snapshots) {
        float pitch = pass.getOrDefaultGeckolibData(DataTickets.ENTITY_PITCH, 0f);
        if (pass.renderState().leftArm) {
            // The arm is the same on both sides of its joint, so it only changes place and sweeps the other way.
            snapshots.ifPresent(ARM, arm -> arm.setTranslateX(-2 * JOINT).setRotY(-arm.getRotY()));
        }
        snapshots.ifPresent(HEAD, head -> head.setRotX(-pitch * Mth.DEG_TO_RAD));
    }
}
