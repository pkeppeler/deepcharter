package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.scanner.explored.ExploredMaps;
import io.github.pkeppeler.deepcharter.test.support.LeaveThreads;
import java.util.UUID;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells {@code ServerLeaveClientTest} the thread a leaving player's explored map is saved and let go on. */
@Mixin(ExploredMaps.class)
public abstract class ExploredLeaveProbeMixin {
    @Inject(method = "leave", at = @At("HEAD"))
    private void deepcharter$leaving(UUID player, CallbackInfo ci) {
        LeaveThreads.ran("ExploredMaps.leave");
    }
}
