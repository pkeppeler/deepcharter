package io.github.pkeppeler.deepcharter.client.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.fabricmc.fabric.api.client.particle.v1.ParticleProviderRegistry;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.SuspendedParticle;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.ARGB;

/**
 * The motes under water in a biome of ours (#2453). Vanilla colours {@code minecraft:underwater} a fixed blue, which
 * stands out as navy squares in our brown water. Here the mote takes the water tint the water block is drawn with,
 * blended across biomes as the block's is, and is vanilla's in everything else. Outside a biome of ours it is vanilla's
 * in colour too.
 */
final class WaterMotes {
    private WaterMotes() {}

    static void init() {
        ParticleProviderRegistry.getInstance().register(ParticleTypes.UNDERWATER, WaterMotes::provider);
    }

    private static ParticleProvider<SimpleParticleType> provider(SpriteSet sprites) {
        ParticleProvider<SimpleParticleType> vanilla = new SuspendedParticle.UnderwaterProvider(sprites);
        return (options, level, x, y, z, xSpeed, ySpeed, zSpeed, random) -> {
            Particle mote = vanilla.createParticle(options, level, x, y, z, xSpeed, ySpeed, zSpeed, random);
            if (mote instanceof SingleQuadParticle quad) {
                tint(quad, level, BlockPos.containing(x, y, z));
            }
            return mote;
        };
    }

    private static void tint(SingleQuadParticle mote, ClientLevel level, BlockPos at) {
        boolean ours = level.getBiome(at)
                .unwrapKey()
                .filter(biome -> biome.identifier().getNamespace().equals(DeepCharter.MOD_ID))
                .isPresent();
        if (ours) {
            int water = BiomeColors.getAverageWaterColor(level, at);
            mote.setColor(ARGB.redFloat(water), ARGB.greenFloat(water), ARGB.blueFloat(water));
        }
    }
}
