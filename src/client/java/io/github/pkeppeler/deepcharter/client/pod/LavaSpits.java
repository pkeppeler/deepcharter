package io.github.pkeppeler.deepcharter.client.pod;

import io.github.pkeppeler.deepcharter.pod.LiningStrain;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.particle.v1.ParticleProviderRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * The lava that a cracked brick spits at a pod (#715), as everybody near sees it: drops that leave the crack, break on
 * the hull and run down the wall. The harm is the server's ({@link LiningStrain}); this is only its look.
 */
final class LavaSpits {
    /** Drops of the jet a tick, and of what runs down the wall under the crack. */
    private static final int JET = 14;

    private static final int RUNS = 5;
    /** Blocks a tick at which the jet leaves the brick, and at which it spreads over the hull. */
    private static final double OUT = 0.22;

    private static final double SPREAD = 0.09;
    private static final int JET_TICKS = 9;
    private static final int RUN_TICKS = 28;
    private static final float DROP_SIZE = 0.055f;
    /** How a drop falls: the jet's as a stone, and lava on a wall slowly. */
    private static final float JET_GRAVITY = 0.8f;

    private static final float RUN_GRAVITY = 0.07f;

    private LavaSpits() {}

    static void register() {
        ParticleProviderRegistry.getInstance()
                .register(
                        PodRegistry.LAVA_SPIT,
                        sprites -> (_, level, x, y, z, dx, dy, dz, random) ->
                                new Drop(level, new Vec3(x, y, z), new Vec3(dx, dy, dz), sprites.get(random)));
        ClientTickEvents.END_CLIENT_TICK.register(LavaSpits::tick);
    }

    private static void tick(Minecraft client) {
        ClientLevel level = client.level;
        if (level == null || client.isPaused()) {
            return;
        }
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof PodEntity pod) {
                LiningStrain.sign(pod).filter(LiningStrain.Sign::spits).ifPresent(sign -> spit(level, pod, sign));
            }
        }
    }

    private static void spit(ClientLevel level, PodEntity pod, LiningStrain.Sign sign) {
        RandomSource random = level.getRandom();
        Vec3 middle = Vec3.atCenterOf(sign.brick());
        Direction face = Direction.getApproximateNearest(pod.getX() - middle.x, 0, pod.getZ() - middle.z);
        Vec3 out = face.getUnitVec3();
        Vec3 along = face.getClockWise().getUnitVec3();
        for (int i = 0; i < JET + RUNS; i++) {
            boolean jet = i < JET;
            // The crack slants over the brick's face, from the top on one side to the foot on the other.
            double up = random.nextDouble() - 0.5;
            Vec3 at = middle.add(out.scale(0.53))
                    .add(along.scale(up * -0.4 + (random.nextDouble() - 0.5) * 0.12))
                    .add(0, up * 0.9, 0);
            Vec3 speed = jet
                    ? out.scale(OUT * (0.4 + 0.6 * random.nextDouble()))
                            .add(along.scale((random.nextDouble() * 2 - 1) * SPREAD))
                            .add(0, random.nextDouble() * SPREAD, 0)
                    : Vec3.ZERO;
            level.addParticle(PodRegistry.LAVA_SPIT, at.x, at.y, at.z, speed.x, speed.y, speed.z);
        }
    }

    /** A drop of lava, of the jet or, with no speed, on the wall: it falls, reddens and shrinks as it cools, and glows. */
    private static final class Drop extends SingleQuadParticle {
        private Drop(ClientLevel level, Vec3 at, Vec3 speed, TextureAtlasSprite sprite) {
            super(level, at.x, at.y, at.z, sprite);
            setParticleSpeed(speed.x, speed.y, speed.z);
            boolean jet = speed.lengthSqr() > 0;
            gravity = jet ? JET_GRAVITY : RUN_GRAVITY;
            friction = 0.92f;
            int ticks = jet ? JET_TICKS : RUN_TICKS;
            lifetime = ticks / 2 + random.nextInt(ticks);
            quadSize = DROP_SIZE * (0.6f + 0.8f * random.nextFloat());
        }

        @Override
        public void tick() {
            super.tick();
            float heat = 1 - (float) age / lifetime;
            setColor(1, 0.35f + 0.65f * heat, heat);
        }

        @Override
        protected Layer getLayer() {
            return Layer.OPAQUE;
        }

        @Override
        public float getQuadSize(float partialTick) {
            float spent = (age + partialTick) / lifetime;
            return quadSize * (1 - spent * spent);
        }

        @Override
        public int getLightCoords(float partialTick) {
            return LightCoordsUtil.FULL_BRIGHT;
        }
    }
}
