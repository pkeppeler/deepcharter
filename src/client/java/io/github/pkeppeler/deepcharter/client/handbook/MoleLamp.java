package io.github.pkeppeler.deepcharter.client.handbook;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pkeppeler.deepcharter.client.leave.ClientDisconnect;
import io.github.pkeppeler.deepcharter.client.theme.Colors;
import io.github.pkeppeler.deepcharter.client.theme.MoleLampLook;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.Mole0117Block;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The lamp on MOLE-0117 (#2760), which is seen from farther than the fog of Black Water lets a block be. It is a small
 * flame and a little light round it, turned to the camera. The lamp hangs on the masthead, over all else of the Mole,
 * so that it is seen from every side, and rock between hides it. The Mole is blocks, so the client looks for it once a
 * second, as for a floodlight's beam ({@code FloodlightBeams}).
 */
public final class MoleLamp {
    private static final int LOOK_TICKS = 20;
    /** Corners of the light round the flame. */
    private static final int CORNERS = 16;
    /** Blocks before the lamp's middle at which it is drawn: clear of its cap and its glass. */
    private static final double BEFORE = 0.4;
    /** The last blocks of its reach, over which it fades in. */
    private static final double FADE = 4;
    /** From here on it is drawn whole. Nearer, the lamp's own glass is seen too, and it is drawn fainter. */
    private static final double WHOLE = 16;

    private static final double FAINTEST = 0.35;

    private static List<Vec3> lamps = List.of();
    private static @Nullable ClientLevel level;
    private static int ticks;
    private static int drawn;

    private MoleLamp() {}

    static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(MoleLamp::tick);
        LevelRenderEvents.COLLECT_SUBMITS.register(MoleLamp::submit);
        ClientDisconnect.onLeave("mole lamp", () -> lamps = List.of());
    }

    private static void tick(Minecraft client) {
        if (client.level != level) {
            level = client.level;
            lamps = List.of();
            ticks = 0;
        }
        if (client.level != null && client.player != null && ticks++ % LOOK_TICKS == 0) {
            lamps = look(client.level, client.player.blockPosition());
        }
    }

    private static List<Vec3> look(ClientLevel level, BlockPos from) {
        List<Vec3> found = new ArrayList<>();
        int chunks = (int) Math.ceil(MoleLampLook.current().farthest() / 16) + 1;
        ChunkPos.rangeClosed(ChunkPos.containing(from), chunks).forEach(at -> {
            LevelChunk chunk = level.getChunkSource().getChunkNow(at.x(), at.z());
            if (chunk != null) {
                chunk.findBlocks(
                        state -> state.is(LayerBlocks.MOLE_0117),
                        (pos, state) -> Mole0117Block.lamp(pos, state).ifPresent(found::add));
            }
        });
        return found;
    }

    /** The lamps that a player at the camera's place may see now, rock aside. */
    // test-seam: a test reads which are drawn, not their pixels
    public static List<Vec3> lamps() {
        return lamps;
    }

    /** How many are drawn in the last frame: none for a camera out of their reach. */
    // test-seam: as above
    public static int drawn() {
        return drawn;
    }

    private static void submit(LevelRenderContext context) {
        MoleLampLook look = MoleLampLook.current();
        drawn = 0;
        for (Vec3 lamp : lamps) {
            Vec3 to = lamp.subtract(context.levelState().cameraRenderState.pos);
            double away = to.length();
            if (away <= 2 * BEFORE || away >= look.farthest()) {
                continue;
            }
            double share = Math.min(1, (look.farthest() - away) / FADE) * Math.clamp(away / WHOLE, FAINTEST, 1);
            drawn++;
            context.submitNodeCollector()
                    .submitCustomGeometry(
                            context.poseStack(),
                            RenderTypes.debugQuads(),
                            (pose, vertices) -> draw(new Light(pose, vertices, to), look, (float) share));
        }
    }

    private static void draw(Light light, MoleLampLook look, float share) {
        int middle = Colors.withAlpha(look.color(), Math.round(look.haloAlpha() * share));
        int edge = Colors.rgb(look.color());
        for (int corner = 0; corner < CORNERS; corner++) {
            double from = 2 * Math.PI * corner / CORNERS;
            double to = 2 * Math.PI * (corner + 1) / CORNERS;
            light.corner(0, 0, middle);
            light.corner(look.halo() * Math.cos(from), look.halo() * Math.sin(from), edge);
            light.corner(look.halo() * Math.cos(to), look.halo() * Math.sin(to), edge);
            light.corner(0, 0, middle);
        }
        int flame = Colors.withAlpha(look.coreColor(), Math.round(255 * share));
        double half = look.size();
        light.corner(-half, -half, flame);
        light.corner(half, -half, flame);
        light.corner(half, half, flame);
        light.corner(-half, half, flame);
    }

    /** A plane before the lamp, square to the way from the camera to it. */
    private static final class Light {
        private final PoseStack.Pose pose;
        private final VertexConsumer vertices;
        private final Vec3 middle;
        private final Vec3 right;
        private final Vec3 up;

        Light(PoseStack.Pose pose, VertexConsumer vertices, Vec3 to) {
            this.pose = pose;
            this.vertices = vertices;
            Vec3 ahead = to.normalize();
            double near = to.length() - BEFORE;
            this.middle = ahead.scale(near);
            Vec3 side = ahead.cross(new Vec3(0, 1, 0));
            // Nearer to the camera it is drawn smaller, so that it covers what the lamp would.
            double size = near / to.length();
            this.right = (side.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : side.normalize()).scale(size);
            this.up = right.cross(ahead);
        }

        void corner(double across, double high, int color) {
            Vec3 at = middle.add(right.scale(across)).add(up.scale(high));
            vertices.addVertex(pose, (float) at.x, (float) at.y, (float) at.z).setColor(color);
        }
    }
}
