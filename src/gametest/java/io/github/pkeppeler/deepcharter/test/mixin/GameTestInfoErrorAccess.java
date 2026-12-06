package io.github.pkeppeler.deepcharter.test.mixin;

import net.minecraft.gametest.framework.GameTestException;
import net.minecraft.gametest.framework.GameTestInfo;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * For {@code AbsoluteWritesTest}, which fails its own info through the guard to see the failure land, then takes the
 * failure back so the test can go on: the failure a test will be reported with.
 */
@Mixin(value = GameTestInfo.class, remap = false)
public interface GameTestInfoErrorAccess {
    @Accessor("error")
    void deepcharter$setError(@Nullable GameTestException error);
}
