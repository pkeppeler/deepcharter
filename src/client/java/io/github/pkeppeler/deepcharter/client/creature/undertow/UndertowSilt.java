package io.github.pkeppeler.deepcharter.client.creature.undertow;

import io.github.pkeppeler.deepcharter.client.theme.UndertowLook;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.particle.v1.ParticleProviderRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Vector3f;

/**
 * The Undertow's water as a player sees and feels it (#922): silt that streams the way it goes, which is where it lies,
 * and, for a person swimming in it, the push itself. A pod is carried by the server.
 */
public final class UndertowSilt {
    /** How many times faster than the pod the silt goes: it is seen to pass. */
    private static final double AHEAD = 3.2;

    private static final int MOTE_TICKS = 30;
    /** Half the length of a streak, in blocks, before it varies. */
    private static final float MOTE_SIZE = 0.6f;

    private static final float MOTE_ALPHA = 0.9f;
    /** Blocks from the eye within which a streak is not drawn, and at which it is whole. */
    private static final double TOO_NEAR = 2;

    private static final double NEAR = 4;
    private static final int MOST_MOTES = 60;
    /** Blocks from a hull to the ring of silt a coil stirs up, the streaks of one a tick, and their pace. */
    private static final double RING_GAP = 0.9;

    private static final int RING_MOTES = 5;
    private static final double RING_SPEED = 0.12;
    /** Share of the current that a swimmer takes on each tick, against the water's own drag. */
    private static final double PUSH = 0.25;

    private UndertowSilt() {}

    public static void register() {
        ParticleProviderRegistry.getInstance()
                .register(
                        CreatureRegistry.SILT,
                        sprites -> (_, level, x, y, z, dx, dy, dz, random) ->
                                new Mote(level, new Vec3(x, y, z), new Vec3(dx, dy, dz), sprites.get(random)));
        ClientTickEvents.END_CLIENT_TICK.register(UndertowSilt::tick);
    }

    private static void tick(Minecraft client) {
        LocalPlayer player = client.player;
        ClientLevel level = client.level;
        if (player == null || level == null || client.isPaused()) {
            return;
        }
        Entity body = player.getVehicle() instanceof PodEntity pod ? pod : player;
        UndertowSigns.Signs signs = UndertowSigns.of(body);
        if (signs.does() == UndertowSigns.Does.COILS) {
            wind(level, body, signs.coils());
        }
        Vec3 flow = signs.flow();
        if (flow.equals(Vec3.ZERO)) {
            return;
        }
        strew(client, level, flow, signs.seconds() == 1);
        if (body == player && player.isInWater() && signs.does() != UndertowSigns.Does.DRIFTS) {
            player.addDeltaMovement(flow.scale(PUSH));
        }
    }

    private static void strew(Minecraft client, ClientLevel level, Vec3 flow, boolean near) {
        UndertowLook look = UndertowLook.current();
        RandomSource random = level.getRandom();
        Vec3 eye = client.gameRenderer.mainCamera().position();
        Vec3 speed = flow.scale(AHEAD);
        double full = flow.length() / UndertowTuning.DEFAULT.draw().pull();
        // Thickest in the last second before the water takes hold.
        double share = near ? 1.6 : Math.max(1, full / 2);
        int motes = (int) Math.min(MOST_MOTES, Math.ceil(look.siltMotes() * share));
        double reach = look.siltReach();
        for (int i = 0; i < motes; i++) {
            // Started upstream, so that they cross the view.
            mote(
                    level,
                    eye.add(
                                    (random.nextDouble() * 2 - 1) * reach,
                                    (random.nextDouble() * 2 - 1) * reach / 2,
                                    (random.nextDouble() * 2 - 1) * reach)
                            .subtract(speed.scale(MOTE_TICKS / 2.0)),
                    speed);
        }
    }

    /** The silt it stirs up as it holds a pod: a ring for each coil still on the hull. The coil itself nobody sees. */
    private static void wind(ClientLevel level, Entity pod, int coils) {
        RandomSource random = level.getRandom();
        double around = pod.getBbWidth() / 2 + RING_GAP;
        for (int coil = 0; coil < coils; coil++) {
            double up = pod.getBbHeight() * (0.2 + 0.35 * coil);
            for (int i = 0; i < RING_MOTES; i++) {
                double turn = random.nextDouble() * 2 * Math.PI;
                Vec3 out = new Vec3(Math.cos(turn), 0, Math.sin(turn));
                Vec3 along = new Vec3(-out.z, 0, out.x);
                mote(
                        level,
                        pod.position().add(out.scale(around)).add(0, up + random.nextDouble() * 0.3, 0),
                        along.scale(RING_SPEED));
            }
        }
    }

    private static void mote(ClientLevel level, Vec3 at, Vec3 speed) {
        if (level.getFluidState(BlockPos.containing(at)).is(FluidTags.WATER)) {
            level.addParticle(CreatureRegistry.SILT, at.x, at.y, at.z, speed.x, speed.y, speed.z);
        }
    }

    /** A streak of silt, drawn out along the way it goes, whichever side it is seen from. */
    private static final class Mote extends SingleQuadParticle {
        private final Vector3f way;

        private Mote(ClientLevel level, Vec3 at, Vec3 speed, TextureAtlasSprite sprite) {
            super(level, at.x, at.y, at.z, sprite);
            setParticleSpeed(speed.x, speed.y, speed.z);
            way = speed.normalize().toVector3f();
            friction = 1f;
            hasPhysics = false;
            lifetime = MOTE_TICKS / 2 + random.nextInt(MOTE_TICKS / 2);
            quadSize = MOTE_SIZE * (0.6f + 0.8f * random.nextFloat());
            int colour = UndertowLook.current().siltColor();
            setColor((colour >> 16 & 0xFF) / 255f, (colour >> 8 & 0xFF) / 255f, (colour & 0xFF) / 255f);
            setAlpha(0);
        }

        @Override
        protected Layer getLayer() {
            return Layer.TRANSLUCENT;
        }

        @Override
        public FacingCameraMode getFacingCameraMode() {
            return (rotation, camera, partial) -> {
                Vec3 eye = camera.position();
                Vector3f normal = new Vector3f((float) (eye.x - x), (float) (eye.y - y), (float) (eye.z - z));
                normal.sub(new Vector3f(way).mul(normal.dot(way)));
                if (normal.lengthSquared() < 1e-6f) {
                    normal.set(0, 1, 0);
                }
                normal.normalize();
                Vector3f side = new Vector3f(normal).cross(way);
                rotation.setFromNormalized(new Matrix3f(way, side, normal));
            };
        }

        /** The crew's eyes are used to the dark: silt that no lamp reached would be silt nobody could read. */
        @Override
        public int getLightCoords(float partialTick) {
            return LightCoordsUtil.FULL_BRIGHT;
        }

        /** It comes and goes softly. */
        @Override
        public void tick() {
            super.tick();
            double away =
                    Minecraft.getInstance().gameRenderer.mainCamera().position().distanceTo(new Vec3(x, y, z));
            double clear = Math.clamp((away - TOO_NEAR) / (NEAR - TOO_NEAR), 0, 1);
            setAlpha((float) (Math.sin(Math.PI * Math.min(1, (age + 1.0) / lifetime)) * MOTE_ALPHA * clear));
        }
    }
}
