package io.github.pkeppeler.deepcharter.client.ui.mixin;

import io.github.pkeppeler.deepcharter.client.ui.HudTop;
import java.util.Objects;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Puts the HUD's top margin (#2251) at the end of Video Settings' display options, above the quality ones. */
@Mixin(VideoSettingsScreen.class)
abstract class VideoSettingsMixin {
    @Inject(
            method = "addOptions",
            // Not required: another mod may replace the options screen, and the game must not fail over one slider.
            require = 0,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/client/gui/components/OptionsList;addHeader(Lnet/minecraft/network/chat/Component;)V",
                            ordinal = 1))
    private void deepcharter$addHudTopMargin(CallbackInfo callback) {
        Objects.requireNonNull(((OptionsSubScreenAccess) this).deepcharter$list(), "the list is made before addOptions")
                .addBig(HudTop.option());
    }
}
