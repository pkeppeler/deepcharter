package io.github.pkeppeler.deepcharter.client.transmission;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookKeys;
import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;

/**
 * Dismisses what the charter put on screen (#1949): Z by default, from the world with no screen open, seated or on
 * foot. One press drops the transmission on screen with its sound, and the next one waiting starts; the comms log
 * keeps it. The same press clears every Directive complete or New spec sheet popup on screen ({@link
 * StepToast#dismissShown}): those held behind a transmission are not on screen yet and are left alone.
 */
public final class TransmissionDismissKeys {
    public static final KeyMapping DISMISS = new KeyMapping(
            "key.deepcharter.transmission_dismiss",
            InputConstants.Type.KEYBOARD,
            InputConstants.KEY_Z,
            HandbookKeys.OPEN.getCategory());

    private TransmissionDismissKeys() {}

    static void register() {
        KeyMappingHelper.registerKeyMapping(DISMISS);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (DISMISS.consumeClick()) {
                TransmissionOverlay.dismiss();
                StepToast.dismissShown();
            }
        });
    }
}
