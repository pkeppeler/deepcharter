package io.github.pkeppeler.deepcharter.test.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.gametest.framework.GameTestServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Study of #233, throwaway: DEEPCHARTER_SEED in place of the test server's seed 0. */
@Mixin(value = GameTestServer.class, remap = false)
@SuppressWarnings("UnusedMethod")
public abstract class StageSeedMixin {
    @ModifyExpressionValue(method = "<clinit>", at = @At(value = "CONSTANT", args = "longValue=0"))
    private static long deepcharter$seed(long seed) {
        return Long.parseLong(System.getenv().getOrDefault("DEEPCHARTER_SEED", "0"));
    }
}
