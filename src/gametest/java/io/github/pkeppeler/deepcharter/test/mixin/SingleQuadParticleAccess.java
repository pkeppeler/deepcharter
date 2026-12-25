package io.github.pkeppeler.deepcharter.test.mixin;

import net.minecraft.client.particle.SingleQuadParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The colour a particle is drawn in, for {@code WaterMoteClientTest}. Test code only. */
@Mixin(value = SingleQuadParticle.class, remap = false)
public interface SingleQuadParticleAccess {
    @Accessor("rCol")
    float deepcharter$red();

    @Accessor("gCol")
    float deepcharter$green();

    @Accessor("bCol")
    float deepcharter$blue();
}
