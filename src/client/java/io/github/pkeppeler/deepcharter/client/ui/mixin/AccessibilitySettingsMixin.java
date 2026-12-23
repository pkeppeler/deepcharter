package io.github.pkeppeler.deepcharter.client.ui.mixin;

import io.github.pkeppeler.deepcharter.client.ui.HudTop;
import java.util.Objects;
import net.minecraft.client.gui.screens.options.AccessibilityOptionsScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Puts the HUD's top margin (#2251) in the first row of Accessibility Settings. Not in Video Settings: Sodium, which
 * the friends' pack requires, answers that button with a screen of its own.
 */
@Mixin(AccessibilityOptionsScreen.class)
abstract class AccessibilitySettingsMixin {
    @Inject(
            method = "addOptions",
            at = @At("HEAD"),
            // Not required: another mod may replace the options screen, and the game must not fail over one slider.
            require = 0)
    private void deepcharter$addHudTopMargin(CallbackInfo callback) {
        Objects.requireNonNull(((OptionsSubScreenAccess) this).deepcharter$list(), "the list is made before addOptions")
                .addBig(HudTop.option());
    }
}
