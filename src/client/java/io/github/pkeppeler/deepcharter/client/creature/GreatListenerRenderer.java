package io.github.pkeppeler.deepcharter.client.creature;

import com.geckolib.renderer.GeoReplacedEntityRenderer;
import com.geckolib.renderer.base.BoneSnapshots;
import com.geckolib.renderer.base.RenderPassInfo;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerBody;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerMotion;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerPose;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerSigns;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Draws the Great Listener (#929) in the roof of its lair, on the legs that its fight moves. */
public final class GreatListenerRenderer
        extends GeoReplacedEntityRenderer<GreatListenerAnimatable, GreatListenerBody, GreatListenerRenderState> {
    /** As the small one's: it is of the crystal that lights the layer. */
    private static final int OWN_LIGHT = 13;
    /** What is left of that while a sonar burst holds it, and between two beats of its warning. */
    private static final int HELD_LIGHT = 4;
    /** Blocks from the middle that a claw or a knee gets at the most: a strike on the edge of what it hears. */
    private static final double REACH = 30;
    /** Blocks that it gets under the floor. */
    private static final double DEEP = 14;

    private static final float PULSE_TICKS = 0.09f;

    public GreatListenerRenderer(EntityRendererProvider.Context context) {
        super(context, checkedModel(context), new GreatListenerAnimatable());
        withRenderLayer(new GreatListenerGlowLayer(this, GreatListenerAssets.nerve(), GreatListenerRenderer::nerve));
        withRenderLayer(new GreatListenerGlowLayer(
                this,
                GreatListenerAssets.nodes(),
                state -> state.legs.stream().anyMatch(leg -> leg.lid() > 0) ? 1 : 0));
    }

    /** How bright its nerve is: it beats slowly, and hard once a second while it warns. */
    private static double nerve(GreatListenerRenderState state) {
        return state.light
                * (state.warns
                        ? 0.15 + 0.85 * GreatListenerRig.warning(state.ageInTicks)
                        : 0.8 + 0.2 * Mth.sin(state.ageInTicks * PULSE_TICKS));
    }

    private static GreatListenerModel checkedModel(EntityRendererProvider.Context context) {
        GreatListenerAssets.check(context.getResourceManager());
        return new GreatListenerModel();
    }

    @Override
    public GreatListenerRenderState createRenderState(GreatListenerAnimatable animatable, GreatListenerBody body) {
        return new GreatListenerRenderState();
    }

    /** Asleep, it is not there for a charter that has driven it off, whoever else has not. */
    @Override
    public boolean shouldRender(
            GreatListenerBody body, Frustum frustum, double x, double y, double z, float partialTick) {
        Player player = Minecraft.getInstance().player;
        boolean gone = body.pose().phase() == GreatListenerPose.Phase.SLEEPS
                && player != null
                && GreatListenerSigns.of(player).silent();
        return !gone
                && !body.motion().pose().legs().isEmpty()
                && super.shouldRender(body, frustum, x, y, z, partialTick);
    }

    /** The time that a frame shows: the motion was worked out at the start of this tick. */
    static double drawnAt(Level level, float partialTick) {
        return level.getGameTime() - 1.0 + partialTick;
    }

    @Override
    public void extractRenderState(GreatListenerBody body, GreatListenerRenderState state, float partialTick) {
        GreatListenerMotion motion = body.motion();
        GreatListenerPose pose = motion.pose();
        Vec3 middle = body.middle();
        Vec3 from = body.position();
        double now = drawnAt(body.level(), partialTick);
        state.roof = (float) (body.roof() - from.y);
        state.up = (float) motion.up(partialTick);
        state.open = motion.open(partialTick);
        state.light = motion.light(partialTick);
        state.held = motion.held(partialTick);
        state.warns = pose.phase() == GreatListenerPose.Phase.WARNS;
        List<GreatListenerRenderState.Leg> legs = new ArrayList<>();
        for (int i = 0; i < pose.legs().size(); i++) {
            GreatListenerPose.Leg leg = pose.legs().get(i);
            Vec3 ankle = motion.ankle(i, middle, now);
            Vec3 knee = GreatListenerPose.knee(leg.stand(), middle, ankle);
            // Drawn up, or on its way out, its legs hang from a hub that is further up.
            Vec3 with = new Vec3(0, state.up * pose.drawn(now), 0);
            Vec3 out = leg.stand().subtract(middle);
            legs.add(new GreatListenerRenderState.Leg(
                    knee.add(0, state.up, 0).subtract(from),
                    ankle.add(with).subtract(from),
                    (float) Math.atan2(out.x, out.z),
                    (float) pose.claws(leg, now),
                    (float) pose.hangs(leg, now),
                    (float) pose.folded(leg, now),
                    motion.lid(i, partialTick),
                    leg.node(),
                    (float) (leg.blows() - now)));
        }
        state.legs = legs;
        super.extractRenderState(body, state, partialTick);
    }

    @Override
    public void adjustModelBonesForRender(RenderPassInfo<GreatListenerRenderState> pass, BoneSnapshots snapshots) {
        GreatListenerRig.apply(pass.renderState(), snapshots);
    }

    /** It is not turned: its bones are where the world has them. */
    @Override
    protected void applyRotations(RenderPassInfo<GreatListenerRenderState> pass, PoseStack poseStack, float scale) {}

    @Override
    protected int getBlockLightLevel(GreatListenerBody body, BlockPos pos) {
        int light = Math.max(OWN_LIGHT, super.getBlockLightLevel(body, pos));
        if (body.motion().pose().phase() == GreatListenerPose.Phase.WARNS) {
            // All of it beats with its nerve, which is too thin to be seen from the floor.
            light = Math.round(Mth.lerp(GreatListenerRig.warning(body.tickCount), HELD_LIGHT, light));
        }
        return Math.round(Mth.lerp(body.motion().held(1f), light, HELD_LIGHT));
    }

    /** All of its hall, from under the floor to where its cluster is once it has drawn up into the roof. */
    @Override
    public AABB getBoundingBoxForCulling(GreatListenerBody body, float partialTick) {
        Vec3 middle = body.middle();
        double high = Math.max(body.roof(), middle.y + GreatListenerPose.HUB)
                + body.motion().up(partialTick)
                + GreatListenerPose.HUB / 2;
        return new AABB(middle.x - REACH, middle.y - DEEP, middle.z - REACH, middle.x + REACH, high, middle.z + REACH);
    }
}
