package io.github.pkeppeler.deepcharter.client.charter;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookKeys;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

/**
 * The charter accounts' key (#1940): B hides the charters' sidebar on this screen and shows it again, with no screen
 * open, and says on the action bar what is true now and which key undoes it ({@link #press}). While the sidebar shows
 * a host's own objective, or none, it changes nothing and says so.
 */
public final class CharterSidebarKeys {
    private static final String KEY = "message.deepcharter.charter.sidebar_";

    public static final KeyMapping TOGGLE = new KeyMapping(
            "key.deepcharter.charter_sidebar",
            InputConstants.Type.KEYBOARD,
            InputConstants.KEY_B,
            HandbookKeys.OPEN.getCategory());

    private CharterSidebarKeys() {}

    /**
     * Hides or shows the sidebar and returns the action-bar line that says what is true now: hidden; shown; shown but
     * waiting for a charter to be founded, for the player to leave the pod, or for its spot to clear; or, when the
     * sidebar shows a host's objective or none, why the key does nothing.
     */
    static String press(Minecraft client) {
        if (CharterSidebarHud.objective(client).isEmpty()) {
            return KEY + "off";
        }
        CharterSidebarHud.toggle();
        if (CharterSidebarHud.hidden()) {
            return KEY + "hidden";
        }
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
        if (CharterSidebarHud.box(client, width, height).isEmpty()) {
            return KEY + "shown_empty";
        }
        if (CharterSidebarHud.drawn(client, width, height)) {
            return KEY + "shown";
        }
        return client.player != null && client.player.getVehicle() instanceof PodEntity
                ? KEY + "shown_seated"
                : KEY + "shown_covered";
    }

    public static void register() {
        KeyMappingHelper.registerKeyMapping(TOGGLE);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (TOGGLE.consumeClick()) {
                LocalPlayer player = client.player;
                if (client.gui.screen() == null && player != null) {
                    // action-bar: message.deepcharter.charter.sidebar_*
                    player.sendOverlayMessage(
                            Component.translatable(press(client), Component.keybind(TOGGLE.getName())));
                }
            }
        });
    }
}
