package io.github.pkeppeler.deepcharter.client.transmission;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookKeys;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;

/**
 * Dismisses what is on screen (#1949, #2202): Z by default, from the world with no screen open, seated or on foot. One
 * press drops one thing: the transmission on screen with its sound (the next one waiting starts; the comms log keeps
 * it), else every Directive complete or New spec sheet popup ({@link StepToast#dismissShown}), else the objective line
 * ({@link ObjectiveHud#toggle}), which the next press shows again.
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
                if (TransmissionOverlay.active()) {
                    TransmissionOverlay.dismiss();
                } else if (!StepToast.dismissShown()) {
                    ObjectiveHud.toggle();
                }
            }
        });
    }
}
