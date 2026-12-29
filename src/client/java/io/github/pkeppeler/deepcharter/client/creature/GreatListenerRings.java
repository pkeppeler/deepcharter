package io.github.pkeppeler.deepcharter.client.creature;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pkeppeler.deepcharter.client.theme.Colors;
import io.github.pkeppeler.deepcharter.client.theme.GreatListenerLook;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerBody;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerPose;
import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListenerRing;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector.CustomGeometryRenderer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Draws on the ground where a leg of the Great Listener (#929) is to strike: a ring on the edge of what it hits, one in
 * it that closes on the middle and is there as the strike falls, and a flash of the whole place then. It is worked out
 * from what the body shows, at every setting of the particles and whatever the creature looks like.
 */
public final class GreatListenerRings {
    private GreatListenerRings() {}

    static void register() {
        LevelRenderEvents.COLLECT_SUBMITS.register(GreatListenerRings::submit);
    }

    private static void submit(LevelRenderContext context) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        List<Laid> laid = new ArrayList<>();
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof GreatListenerBody body) {
                // As the legs are drawn: the motion was worked out at the start of this tick.
                laid.addAll(rings(level, body, level.getGameTime() - 1.0 + context.levelState().worldPartialTicks));
            }
        }
        Vec3 camera = context.levelState().cameraRenderState.pos;
        laid.removeIf(
                ring -> !context.levelState().cameraRenderState.cullFrustum.isVisible(ring.box()));
        if (!laid.isEmpty()) {
            context.submitNodeCollector()
                    .submitCustomGeometry(
                            context.poseStack(), RenderTypes.debugQuads(), new Drawn(List.copyOf(laid), camera));
        }
    }

    /** One ring in one colour. */
    public record Laid(int color, List<GreatListenerRing.Piece> pieces) {
        private AABB box() {
            AABB box = new AABB(pieces.getFirst().a(), pieces.getFirst().c());
            for (GreatListenerRing.Piece piece : pieces) {
                box = box.minmax(new AABB(piece.a(), piece.c()));
            }
            return box;
        }
    }

    /** The rings that {@code body} has on the ground at {@code now}. */
    // test-seam: a client test asks for what no draw call hands back
    public static List<Laid> rings(ClientLevel level, GreatListenerBody body, double now) {
        GreatListenerLook look = GreatListenerLook.current();
        GreatListenerPose pose = body.motion().pose();
        double radius = GreatListenerRing.radius();
        List<Laid> rings = new ArrayList<>();
        for (GreatListenerPose.Leg leg : pose.legs()) {
            leg.strike().ifPresent(strike -> {
                double left = pose.left(strike, now);
                if (left > 0) {
                    double out = pose.closes(strike, now) * radius;
                    rings.add(new Laid(
                            look.edgeColor(),
                            GreatListenerRing.laid(level, strike.at(), radius - look.edgeWidth(), radius)));
                    rings.add(new Laid(
                            look.closingColor(),
                            GreatListenerRing.laid(level, strike.at(), Math.max(0, out - look.closingWidth()), out)));
                } else if (-left < look.flashTicks()) {
                    int alpha = (int) (ARGB.alpha(look.flashColor()) * (1 + left / look.flashTicks()));
                    rings.add(new Laid(
                            Colors.withAlpha(look.flashColor(), alpha),
                            GreatListenerRing.laid(level, strike.at(), 0, radius)));
                }
            });
        }
        return rings;
    }

    private record Drawn(List<Laid> rings, Vec3 camera) implements CustomGeometryRenderer {
        @Override
        public void render(PoseStack.Pose pose, VertexConsumer vertices) {
            for (Laid ring : rings) {
                for (GreatListenerRing.Piece piece : ring.pieces()) {
                    corner(pose, vertices, piece.a(), ring.color());
                    corner(pose, vertices, piece.b(), ring.color());
                    corner(pose, vertices, piece.c(), ring.color());
                    corner(pose, vertices, piece.d(), ring.color());
                }
            }
        }

        private void corner(PoseStack.Pose pose, VertexConsumer vertices, Vec3 at, int color) {
            vertices.addVertex(pose, (float) (at.x - camera.x), (float) (at.y - camera.y), (float) (at.z - camera.z))
                    .setColor(color);
        }
    }
}
