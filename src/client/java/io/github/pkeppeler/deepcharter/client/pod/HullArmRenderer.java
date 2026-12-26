package io.github.pkeppeler.deepcharter.client.pod;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.pod.HullArm;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLimpetTuning;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Draws the operator's manipulator arm (#921) while it works: an iron ram from its shoulder on the pod's roof over an
 * elbow to the limpet it takes, and three fingers that close on it. It goes out over {@link
 * PodLimpetTuning#armTicks()}, takes the limpet, and folds back over the rest of the swing. At rest it lies under the
 * roof plates and nothing is drawn. It reads the swing off the pod ({@link HullArm#swing}) and keeps no state.
 */
public final class HullArmRenderer {
    /** Iron, 16 pixels a side, written by {@code tools/hull_arm.py}. */
    static final Identifier TEXTURE =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "textures/entity/pod/hull_arm.png");

    /** Brass, by the same tool. */
    static final Identifier CLAW_TEXTURE =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "textures/entity/pod/hull_claw.png");

    /** Block light the fingers have at least. */
    private static final int CLAW_LIGHT = 12;

    private static final double DRAW_DISTANCE = 64;
    private static final double UPPER_WIDTH = 0.2;
    private static final double LOWER_WIDTH = 0.14;
    private static final double FINGER_WIDTH = 0.07;
    private static final double FINGER_LENGTH = 0.38;
    private static final int FINGERS = 3;
    /** How far out of the plate the wrist stops: over a limpet's crown. */
    private static final double WRIST_OFF = 0.62;
    /** Blocks the elbow stands over the higher end of the arm. */
    private static final double ELBOW_UP = 0.55;
    /** Blocks ahead of the pod's back that the shoulder stands, over the engine. */
    private static final double SHOULDER_IN = 0.55;

    private static final double SHOULDER_HEIGHT = 0.86;

    private HullArmRenderer() {}

    static void init() {
        LevelRenderEvents.COLLECT_SUBMITS.register(HullArmRenderer::submit);
    }

    private static void submit(LevelRenderContext context) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        Vec3 camera = context.levelState().cameraRenderState.pos;
        float partial = context.levelState().worldPartialTicks;
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof PodEntity pod && pod.distanceToSqr(camera) < DRAW_DISTANCE * DRAW_DISTANCE) {
                HullArm.swing(pod).ifPresent(swing -> {
                    Arm arm = arm(level, pod, swing, partial, camera);
                    context.submitNodeCollector()
                            .submitCustomGeometry(context.poseStack(), RenderTypes.entityCutout(TEXTURE), arm::ram);
                    context.submitNodeCollector()
                            .submitCustomGeometry(
                                    context.poseStack(), RenderTypes.entityCutout(CLAW_TEXTURE), arm::claw);
                });
            }
        }
    }

    /** One frame of the arm, in blocks from the camera. */
    private record Arm(Vec3 shoulder, Vec3 elbow, Vec3 wrist, Vec3 in, double grip, int light) {
        void ram(PoseStack.Pose pose, VertexConsumer vertices) {
            beam(vertices, pose, shoulder, elbow, UPPER_WIDTH, light);
            beam(vertices, pose, elbow, wrist, LOWER_WIDTH, light);
        }

        /** The brass fingers, in the light of the lamp at the wrist. */
        void claw(PoseStack.Pose pose, VertexConsumer vertices) {
            int lit = LightCoordsUtil.pack(
                    Math.max(CLAW_LIGHT, LightCoordsUtil.block(light)), LightCoordsUtil.sky(light));
            Vec3 across = Math.abs(in.y) > 0.9
                    ? new Vec3(1, 0, 0)
                    : in.cross(new Vec3(0, 1, 0)).normalize();
            Vec3 over = in.cross(across).normalize();
            for (int n = 0; n < FINGERS; n++) {
                double angle = Mth.TWO_PI * n / FINGERS + Math.PI / 2;
                Vec3 side = across.scale(Math.cos(angle)).add(over.scale(Math.sin(angle)));
                // Spread wide on the way, and shut on the shell.
                Vec3 knuckle = wrist.add(side.scale(Mth.lerp(grip, 0.42, 0.34)));
                beam(vertices, pose, wrist, knuckle, FINGER_WIDTH, lit);
                Vec3 tip = knuckle.add(in.scale(FINGER_LENGTH)).add(side.scale(Mth.lerp(grip, 0.16, -0.12)));
                beam(vertices, pose, knuckle, tip, FINGER_WIDTH, lit);
            }
        }
    }

    private static Arm arm(ClientLevel level, PodEntity pod, HullArm.Swing swing, float partial, Vec3 camera) {
        PodLimpetTuning tuning = PodLimpetTuning.DEFAULT;
        double ticks = level.getGameTime() - swing.since() + partial;
        HullSpot spot = swing.spot().orElseThrow();
        float yaw = pod.getYRot(partial);
        Vec3 feet = pod.getPosition(partial).subtract(camera);
        Vec3 out = spot.outward(yaw);
        Vec3 ahead = Vec3.directionFromRotation(0, yaw);
        double half = pod.chassis().width() / 2;
        Vec3 shoulder =
                feet.add(ahead.scale(SHOULDER_IN - half)).add(0, pod.chassis().height() * SHOULDER_HEIGHT, 0);
        Vec3 taken = feet.add(spot.plate(pod.chassis(), yaw)).add(out.scale(WRIST_OFF));
        Vec3 stowed = shoulder.add(0, 0.3, 0);
        double reach = ticks <= tuning.armTicks()
                ? Mth.smoothstep((float) Math.min(1, ticks / (tuning.armTicks() * 0.8)))
                : 1
                        - Mth.smoothstep((float) Math.min(
                                1, (ticks - tuning.armTicks()) / (tuning.armReloadTicks() - tuning.armTicks())));
        double grip = Mth.clamp((ticks - tuning.armTicks() * 0.75) / (tuning.armTicks() * 0.25), 0, 1);
        Vec3 wrist = stowed.lerp(taken, reach);
        Vec3 elbow = shoulder.lerp(wrist, 0.5)
                .add(out.scale(0.3 * reach))
                .add(0, Math.abs(shoulder.y - wrist.y) / 2 + ELBOW_UP * reach, 0);
        BlockPos at = BlockPos.containing(pod.getX(), pod.getY() + pod.getBbHeight() + 0.5, pod.getZ());
        return new Arm(shoulder, elbow, wrist, out.reverse(), grip, LightCoordsUtil.getLightCoords(level, at));
    }

    /** A square bar from {@code from} to {@code to}. */
    private static void beam(
            VertexConsumer vertices, PoseStack.Pose pose, Vec3 from, Vec3 to, double width, int light) {
        Vec3 along = to.subtract(from);
        if (along.lengthSqr() < 1e-6) {
            return;
        }
        Vec3 way = along.normalize();
        Vec3 side = (Math.abs(way.y) > 0.95
                ? new Vec3(1, 0, 0)
                : way.cross(new Vec3(0, 1, 0)).normalize());
        side = side.subtract(way.scale(side.dot(way))).normalize().scale(width / 2);
        Vec3 up = way.cross(side).normalize().scale(width / 2);
        float length = (float) Math.min(1, along.length());
        float wide = (float) Math.min(1, width * 2);
        Vec3[] ring = {side.add(up), side.subtract(up), side.add(up).reverse(), up.subtract(side)};
        for (int n = 0; n < 4; n++) {
            Vec3 a = ring[n];
            Vec3 b = ring[(n + 1) % 4];
            Vec3 normal = a.add(b).normalize();
            quad(vertices, pose, light, normal, wide, length, from.add(a), from.add(b), to.add(b), to.add(a));
        }
        quad(
                vertices,
                pose,
                light,
                way,
                wide,
                wide,
                to.add(ring[0]),
                to.add(ring[1]),
                to.add(ring[2]),
                to.add(ring[3]));
        quad(
                vertices,
                pose,
                light,
                way.reverse(),
                wide,
                wide,
                from.add(ring[3]),
                from.add(ring[2]),
                from.add(ring[1]),
                from.add(ring[0]));
    }

    private static void quad(
            VertexConsumer vertices,
            PoseStack.Pose pose,
            int light,
            Vec3 normal,
            float u,
            float v,
            Vec3 a,
            Vec3 b,
            Vec3 c,
            Vec3 d) {
        vertex(vertices, pose, light, normal, a, 0, 0);
        vertex(vertices, pose, light, normal, b, u, 0);
        vertex(vertices, pose, light, normal, c, u, v);
        vertex(vertices, pose, light, normal, d, 0, v);
    }

    private static void vertex(
            VertexConsumer vertices, PoseStack.Pose pose, int light, Vec3 normal, Vec3 at, float u, float v) {
        vertices.addVertex(pose, (float) at.x, (float) at.y, (float) at.z)
                .setColor(-1)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, (float) normal.x, (float) normal.y, (float) normal.z);
    }
}
