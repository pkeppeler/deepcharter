package io.github.pkeppeler.deepcharter.client.creature;

import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import net.fabricmc.fabric.api.client.particle.v1.ParticleProviderRegistry;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.NoRenderParticle;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.Vec3;

/**
 * The edge of a Drifter's gas (#1212): motes in the sickly violet the scanner marks gas with, lit in the dark, that
 * drift outward and stop where the gas does. The server names a cloud's middle and reach now and then ({@link
 * CreatureRegistry#SPORE_GAS}); the client strews the motes, so a cloud costs a packet and not one for each.
 */
final class SporeGasParticles {
    /** Motes a tick for each square block of the gas's reach: about 730 in the air for a jellyfish's. */
    private static final double MOTES = 1.2;
    /** Where a mote starts, as a share of the reach: it ends its life at the whole of it. */
    private static final double START = 0.8;

    private static final int MOTE_TICKS = 30;
    private static final float MOTE_SIZE = 0.9f;
    /** Blocks from the camera within which a mote is not drawn. */
    private static final double NEAREST = 1.5;

    private SporeGasParticles() {}

    static void register() {
        ParticleProviderRegistry.getInstance()
                .register(
                        CreatureRegistry.SPORE_GAS,
                        (_, level, x, y, z, reach, _, _, _) -> new Edge(level, new Vec3(x, y, z), reach));
        ParticleProviderRegistry.getInstance()
                .register(
                        CreatureRegistry.SPORE_MOTE,
                        sprites -> (_, level, x, y, z, dx, dy, dz, random) ->
                                new Mote(level, new Vec3(x, y, z), new Vec3(dx, dy, dz), sprites.get(random)));
    }

    /** Draws nothing: strews the motes until the server names the cloud again. */
    private static final class Edge extends NoRenderParticle {
        private final double reach;

        private Edge(ClientLevel level, Vec3 middle, double reach) {
            super(level, middle.x, middle.y, middle.z);
            this.reach = reach;
            lifetime = CreatureRegistry.SPORE_GAS_TICKS;
        }

        @Override
        public void tick() {
            for (int i = (int) Math.round(MOTES * reach * reach); i > 0; i--) {
                Vec3 out = new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).normalize();
                Vec3 from = new Vec3(x, y, z).add(out.scale(START * reach));
                if (level.getBlockState(BlockPos.containing(from)).isAir()) {
                    Vec3 drift = out.scale((1 - START) * reach / MOTE_TICKS);
                    level.addParticle(CreatureRegistry.SPORE_MOTE, from.x, from.y, from.z, drift.x, drift.y, drift.z);
                }
            }
            if (++age >= lifetime) {
                remove();
            }
        }
    }

    private static final class Mote extends SingleQuadParticle {
        private Mote(ClientLevel level, Vec3 at, Vec3 drift, TextureAtlasSprite sprite) {
            super(level, at.x, at.y, at.z, sprite);
            setParticleSpeed(drift.x, drift.y, drift.z);
            friction = 1f;
            hasPhysics = false;
            lifetime = MOTE_TICKS;
            quadSize *= MOTE_SIZE;
        }

        @Override
        protected Layer getLayer() {
            return Layer.TRANSLUCENT;
        }

        @Override
        public int getLightCoords(float partialTick) {
            return LightCoordsUtil.FULL_BRIGHT;
        }

        /** One right at the eye would fill the view as a blot. */
        @Override
        public void extract(QuadParticleRenderState state, Camera camera, float partialTick) {
            if (camera.position().distanceToSqr(x, y, z) > NEAREST * NEAREST) {
                super.extract(state, camera, partialTick);
            }
        }

        /** It comes and goes softly, so that the edge shimmers and does not blink. */
        @Override
        public void tick() {
            super.tick();
            setAlpha((float) Math.sin(Math.PI * Math.min(1f, (age + 1f) / lifetime)));
        }
    }
}
