package io.github.pkeppeler.deepcharter.client.creature.machine;

import com.geckolib.animation.RawAnimation;
import com.geckolib.renderer.base.BoneSnapshots;
import com.geckolib.renderer.base.RenderPassInfo;
import com.google.common.collect.MapMaker;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryGrip;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnit;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnit.Act;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * Draws a Recovery unit (#930): it walks on six legs, up a bore too; on a hull it lies flat on the plate it holds, its
 * lamps red, and its hose swallows; before a person it rears up; and with ore aboard it goes low, its hose full.
 */
public final class RecoveryUnitRenderer extends MachineRenderer<RecoveryUnit> {
    /** Blocks it moves in a tick, squared, from which it walks. */
    private static final double WALKS = 1.0e-4;
    /** Degrees it reels under a blow, at first, and radians it swings through in a tick. */
    private static final float REEL = 14f;

    private static final float SWING = 1.6f;

    /** Pixels from a pod's middle to its windscreen, read off the models ({@code tools/pod_concepts.py}). */
    private static final Map<Chassis, Double> WINDSCREEN =
            Map.of(Chassis.MOLE, 3.5, Chassis.PROSPECTOR, 5.5, Chassis.BADGER, 1.5, Chassis.HAULER, 7.5);

    /**
     * The height over a pod's feet, in pixels, to which its mouth hangs, from where it settles to the pilot's eyes; and
     * how far its joint is from the glass.
     */
    private static final double EYES = 30;

    private static final double GAP = 5;
    /** Pixels from the plate that a limpet sinks into, out to the skin of the hull. */
    private static final double OVER = 2;
    /** Where the mouth, the neck and the reach stand in the model, and how long the neck is, in pixels. */
    private static final double MOUTH_UP = 5;

    private static final double MOUTH_AHEAD = 8;
    private static final float NECK_AHEAD = 4;
    private static final float NECK_LONG = 4;
    /** The middle of its body over its feet as it lies on a hull. */
    private static final double MIDDLE = 4.5;
    /** Its legs, and how long a shin is, in pixels. */
    private static final List<String> LEGS = List.of("l0", "l1", "l2", "r0", "r1", "r2");

    private static final float SHIN = 6;

    private static final RawAnimation STAND = MachineAssets.RECOVERY_UNIT.loop("stand");
    private static final RawAnimation WALK = MachineAssets.RECOVERY_UNIT.loop("walk");
    private static final RawAnimation GRIP = MachineAssets.RECOVERY_UNIT.loop("grip");
    private static final RawAnimation DRINK = MachineAssets.RECOVERY_UNIT.loop("drink");
    private static final RawAnimation SHACKLE = MachineAssets.RECOVERY_UNIT.loop("shackle");
    private static final RawAnimation STOW = MachineAssets.RECOVERY_UNIT.loop("stow");
    private static final RawAnimation CARRY = MachineAssets.RECOVERY_UNIT.loop("carry");

    private static final Vec3 UP = new Vec3(0, 1, 0);

    /**
     * Where one lies on a hull.
     *
     * @param up    the way its back points
     * @param front the way its front does
     * @param legs  pixels from under its feet to the hull
     * @param down  pixels that its mouth hangs down there; 0 where it hangs before no windscreen
     * @param ahead pixels that it hangs ahead
     */
    private record Laid(Vec3 at, Vec3 up, Vec3 front, float legs, float down, float ahead) {}

    /** How each lies, or lay last: it is seen to get up after the clamp has ended. */
    private final Map<RecoveryUnit, Laid> laid = new MapMaker().weakKeys().makeMap();

    public RecoveryUnitRenderer(EntityRendererProvider.Context context) {
        super(context, MachineAssets.RECOVERY_UNIT);
        withRenderLayer(new MachineGlowLayer<>(this, MachineAssets.RECOVERY_UNIT));
    }

    @Override
    protected RawAnimation pose(RecoveryUnit unit) {
        return switch (unit.act()) {
            case COMES, LEAVES -> moves(unit) ? WALK : STAND;
            case GRIPS -> GRIP;
            case DRINKS -> DRINK;
            case SHACKLES -> SHACKLE;
            case CARRIES -> moves(unit) ? CARRY : STOW;
        };
    }

    private static boolean moves(RecoveryUnit unit) {
        double x = unit.getX() - unit.xo;
        double y = unit.getY() - unit.yo;
        double z = unit.getZ() - unit.zo;
        return x * x + y * y + z * z > WALKS;
    }

    @Override
    public void extractRenderState(RecoveryUnit unit, MachineRenderState state, float partialTick) {
        super.extractRenderState(unit, state, partialTick);
        state.alert = unit.act() == Act.GRIPS || unit.act() == Act.DRINKS || unit.act() == Act.SHACKLES;
        float struck = Math.max(0, unit.hurtTime - partialTick);
        state.reel = REEL * struck / Math.max(1, unit.hurtDuration) * Mth.sin(struck * SWING);
        if (unit.held() instanceof PodEntity pod) {
            RecoveryGrip.of(pod).ifPresent(grip -> laid.put(unit, on(pod, grip.spot(), partialTick)));
        }
        float settled = unit.settled(partialTick);
        Laid on = laid.get(unit);
        if (on != null && settled > 0) {
            lay(state, on, settled * settled * (3 - 2 * settled), unit.getYRot(partialTick));
        }
    }

    /**
     * How it lies on a hull: over the plate at {@code spot}, as far out as the server holds it, on the face of the
     * pod's box. What is seen is then what a hand on foot hits; its legs reach down to a plate that stands inside
     * the box.
     */
    private static Laid on(PodEntity pod, HullSpot spot, float partialTick) {
        float yaw = pod.getYRot(partialTick);
        Vec3 out = spot.outward(yaw);
        Vec3 plate = spot.plate(pod.chassis(), yaw);
        double off = Math.max(
                OVER / 16,
                spot.hold(pod).subtract(pod.position()).subtract(plate).dot(out));
        Vec3 at = pod.getPosition(partialTick).add(plate).add(out.scale(off));
        float legs = (float) (off * 16 - OVER);
        Double glass = WINDSCREEN.get(pod.chassis());
        if (spot != HullSpot.TOP || glass == null) {
            return new Laid(at, out, spot == HullSpot.TOP ? Vec3.directionFromRotation(0, yaw) : UP, legs, 0, 0);
        }
        double ahead = spot.plate(pod.chassis(), 0).z;
        return new Laid(
                at,
                out,
                Vec3.directionFromRotation(0, yaw),
                legs,
                (float) ((plate.y + off) * 16 + MOUTH_UP - EYES),
                (float) (glass + GAP - ahead * 16 - MOUTH_AHEAD));
    }

    /** Where the middle of its body is drawn as it holds {@code pod} at {@code spot}. */
    // test-seam: a client test holds it against the box that is hit, on every chassis
    public static Vec3 middleOn(PodEntity pod, HullSpot spot) {
        Laid on = on(pod, spot, 1);
        return on.at().add(on.up().scale(MIDDLE / 16));
    }

    /** {@code share} of the way from where it walks to where it lies: it comes down onto a hull and gets up again. */
    private static void lay(MachineRenderState state, Laid on, float share, float yaw) {
        Vec3 at = new Vec3(state.x, state.y, state.z).lerp(on.at(), share);
        state.x = at.x;
        state.y = at.y;
        state.z = at.z;
        Vec3 up = UP.lerp(on.up(), share).normalize();
        Vec3 front = Vec3.directionFromRotation(0, yaw).lerp(on.front(), share);
        state.up = up;
        state.front = front.subtract(up.scale(front.dot(up))).normalize();
        state.legs = on.legs() * share;
        state.hang = on.down() == 0 ? 0 : share;
        state.hangDown = on.down();
        state.hangAhead = on.ahead();
    }

    /**
     * From a roof it lets its mouth down over the windscreen, turned to the pilot: they would see nothing of it else.
     */
    @Override
    public void adjustModelBonesForRender(RenderPassInfo<MachineRenderState> pass, BoneSnapshots bones) {
        MachineRenderState state = pass.renderState();
        if (state.legs > 0) {
            for (String leg : LEGS) {
                bones.ifPresent("shin_" + leg, shin -> shin.setScaleY(1 + state.legs / SHIN));
                bones.ifPresent("foot_" + leg, foot -> foot.setTranslation(0, -state.legs, 0));
            }
        }
        float hang = state.hang;
        if (hang == 0) {
            return;
        }
        float down = state.hangDown * hang;
        float ahead = state.hangAhead * hang;
        bones.ifPresent("mouth", mouth -> mouth.setRotation(0, Mth.PI * hang, 0).setTranslation(0, -down, -ahead));
        bones.ifPresent(
                "neck",
                neck -> neck.setScaleY(Math.max(1, down / NECK_LONG))
                        .setTranslation(0, 0, -ahead - (float) (MOUTH_AHEAD - NECK_AHEAD) * hang));
        bones.ifPresent("reach", reach -> reach.setTranslation(0, 0, -Math.max(0, ahead)));
    }

    @Override
    protected void applyRotations(RenderPassInfo<MachineRenderState> pass, PoseStack poses, float nativeScale) {
        MachineRenderState state = pass.renderState();
        Vec3 up = state.up;
        Vec3 front = state.front;
        if (up == null || front == null) {
            super.applyRotations(pass, poses, nativeScale);
        } else {
            // The model's front is toward its own -z.
            Vec3 back = front.reverse();
            Vec3 side = up.cross(back);
            poses.mulPose(new Matrix4f(
                    (float) side.x,
                    (float) side.y,
                    (float) side.z,
                    0,
                    (float) up.x,
                    (float) up.y,
                    (float) up.z,
                    0,
                    (float) back.x,
                    (float) back.y,
                    (float) back.z,
                    0,
                    0,
                    0,
                    0,
                    1));
        }
        poses.mulPose(new Matrix4f().rotationZ(state.reel * Mth.DEG_TO_RAD));
    }
}
