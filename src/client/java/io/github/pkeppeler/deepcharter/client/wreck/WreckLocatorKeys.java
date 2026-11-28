package io.github.pkeppeler.deepcharter.client.wreck;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookKeys;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;

/**
 * The wreck locator's key (#1676): N folds its panel to the title tab and opens it again. It works for anyone aboard a
 * pod whose locator is fitted, with no screen open; elsewhere it does nothing, as the panel is not there.
 */
public final class WreckLocatorKeys {
    public static final KeyMapping TOGGLE = new KeyMapping(
            "key.deepcharter.wreck_locator",
            InputConstants.Type.KEYBOARD,
            InputConstants.KEY_N,
            HandbookKeys.OPEN.getCategory());

    private WreckLocatorKeys() {}

    public static void register() {
        KeyMappingHelper.registerKeyMapping(TOGGLE);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (TOGGLE.consumeClick()) {
                if (client.gui.screen() == null && WreckLocatorHud.shown(client)) {
                    WreckLocatorHud.toggle();
                }
            }
        });
    }
}
