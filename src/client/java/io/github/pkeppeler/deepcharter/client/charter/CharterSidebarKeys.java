package io.github.pkeppeler.deepcharter.client.charter;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookKeys;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;

/**
 * The charter accounts' key (#1940): B hides the charters' sidebar on this screen and shows it again, with no screen
 * open, and says on the action bar which it did and which key undoes it. It does nothing while the sidebar shows a
 * host's own objective, or none.
 */
public final class CharterSidebarKeys {
    public static final KeyMapping TOGGLE = new KeyMapping(
            "key.deepcharter.charter_sidebar",
            InputConstants.Type.KEYBOARD,
            InputConstants.KEY_B,
            HandbookKeys.OPEN.getCategory());

    private CharterSidebarKeys() {}

    public static void register() {
        KeyMappingHelper.registerKeyMapping(TOGGLE);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (TOGGLE.consumeClick()) {
                if (client.gui.screen() == null
                        && client.player != null
                        && CharterSidebarHud.objective(client).isPresent()) {
                    CharterSidebarHud.toggle();
                    // action-bar: message.deepcharter.charter.sidebar_*
                    client.player.sendOverlayMessage(Component.translatable(
                            CharterSidebarHud.hidden()
                                    ? "message.deepcharter.charter.sidebar_hidden"
                                    : "message.deepcharter.charter.sidebar_shown",
                            Component.keybind(TOGGLE.getName())));
                }
            }
        });
    }
}
