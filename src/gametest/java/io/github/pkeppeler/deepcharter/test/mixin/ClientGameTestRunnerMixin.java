package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.test.support.WorldBeforeItems;
import net.fabricmc.fabric.impl.client.gametest.FabricClientGameTestRunner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Arms {@link WorldBeforeItems} for each client GameTest before Fabric's runner creates the class's instance, so its
 * static and field initializers are checked as its {@code runTest} is (#1200). Test code only.
 */
@Mixin(value = FabricClientGameTestRunner.class, remap = false)
public abstract class ClientGameTestRunnerMixin {
    @Inject(method = "setupInitialGameTestState", at = @At("TAIL"))
    private static void deepcharter$armBeforeTheClassIsCreated(CallbackInfo ci) {
        WorldBeforeItems.begin(
                FabricClientGameTestRunner.currentlyRunningGameTest.getDefinition());
    }
}
