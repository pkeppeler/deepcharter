package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.sound.HymnMoments;
import io.github.pkeppeler.deepcharter.test.support.LeaveThreads;
import java.util.UUID;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells {@code ServerLeaveClientTest} the thread a leaving player's hymn is forgotten on. */
@Mixin(HymnMoments.class)
public abstract class HymnLeaveProbeMixin {
    @Inject(method = "forget", at = @At("HEAD"))
    private static void deepcharter$forgetting(UUID player, CallbackInfo ci) {
        LeaveThreads.ran("HymnMoments.forget");
    }
}
