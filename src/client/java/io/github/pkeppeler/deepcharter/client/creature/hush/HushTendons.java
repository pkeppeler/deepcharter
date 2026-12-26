package io.github.pkeppeler.deepcharter.client.creature.hush;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pkeppeler.deepcharter.client.theme.HushLook;
import io.github.pkeppeler.deepcharter.creature.hush.HushShape;
import io.github.pkeppeler.deepcharter.creature.hush.HushTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodGrowth;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector.CustomGeometryRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * The strands of growth that hold a wreck to the Hush (#920): each runs from the ground beside the hull up into the
 * skin, drawn in the skin's own texture. One goes as its last cut lands ({@link PodGrowth}), so what still holds the
 * wreck is what still stands.
 */
final class HushTendons {
    private static final int SEGMENTS = 14;
    private static final int SIDES = 5;
    /** Blocks from the wreck's middle that a strand is rooted at, and that it meets the skin at. */
    private static final double ROOT = 2.6;

    private static final double CROWN = 7.5;
    /** Blocks from its middle line to its side, at the ground, at its waist and at the skin. */
    private static final double FOOT_RADIUS = 0.34;

    private static final double WAIST_RADIUS = 0.11;
    private static final double CROWN_RADIUS = 0.75;

    private HushTendons() {}

    static void submit(
            LevelRenderContext context,
            ClientLevel level,
            Vec3 camera,
            double rest,
            float partial,
            RenderType skin,
            int order) {
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof PodEntity pod && PodGrowth.holds(pod)) {
                int standing =
                        HushTuning.DEFAULT.growth().standing(PodGrowth.of(pod).cutsLeft());
                context.submitNodeCollector()
                        .order(order)
                        .submitCustomGeometry(
                                context.poseStack(),
                                skin,
                                new Strands(pod.position(), camera, rest, standing, level.getGameTime() + partial));
            }
        }
    }

    private record Strands(Vec3 foot, Vec3 camera, double rest, int standing, double time)
            implements CustomGeometryRenderer {
        @Override
        public void render(PoseStack.Pose pose, VertexConsumer vertices) {
            int all = HushTuning.DEFAULT.growth().strands();
            for (int strand = 0; strand < standing; strand++) {
                // Every third place round the hull goes first, so the last few still stand on all sides of it.
                double angle = 2 * Math.PI * (strand * 3 % all + 0.3) / all;
                for (int segment = 0; segment < SEGMENTS; segment++) {
                    for (int side = 0; side < SIDES; side++) {
                        corner(pose, vertices, angle, segment, side);
                        corner(pose, vertices, angle, segment + 1, side);
                        corner(pose, vertices, angle, segment + 1, side + 1);
                        corner(pose, vertices, angle, segment, side + 1);
                    }
                }
            }
        }

        private void corner(PoseStack.Pose pose, VertexConsumer vertices, double angle, int segment, int side) {
            double t = segment / (double) SEGMENTS;
            double out = ROOT + (CROWN - ROOT) * t * t * t;
            double sway = 0.25 * Math.sin(time * 0.03 + angle * 3) * Math.sin(Math.PI * t);
            double crownX = foot.x + Math.cos(angle) * CROWN;
            double crownZ = foot.z + Math.sin(angle) * CROWN;
            double top = rest + HushShape.sag(crownX, crownZ) + 0.2;
            double radius = WAIST_RADIUS
                    + (FOOT_RADIUS - WAIST_RADIUS) * Math.pow(1 - t, 6)
                    + (CROWN_RADIUS - WAIST_RADIUS) * Math.pow(t, 7);
            double round = 2 * Math.PI * side / SIDES;
            double x = foot.x + Math.cos(angle) * (out + sway) + Math.cos(round) * radius;
            double y = foot.y + (top - foot.y) * t;
            double z = foot.z + Math.sin(angle) * (out + sway) + Math.sin(round) * radius;
            HushLook look = HushLook.current();
            float shade = (float) (look.skinRest() * (0.65 + 0.35 * Math.cos(round - angle)));
            vertices.addVertex(pose, (float) (x - camera.x), (float) (y - camera.y), (float) (z - camera.z))
                    .setColor(ARGB.scaleRGB(look.skin(), shade))
                    .setUv(side / (float) SIDES / 4, (float) (y / 16))
                    .setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(LightCoordsUtil.FULL_BRIGHT)
                    .setNormal(pose, 0f, -1f, 0f);
        }
    }
}
