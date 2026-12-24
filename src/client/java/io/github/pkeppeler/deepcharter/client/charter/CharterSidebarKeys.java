package io.github.pkeppeler.deepcharter.client.charter;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookKeys;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.Optional;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.Objective;

/**
 * The charter accounts' key (#1940): B hides the charters' sidebar on this screen and shows it again, with no screen
 * open, and says on the action bar what is true now and which key undoes it ({@link #press}). While the sidebar shows
 * a host's own objective, or none, or the server has one charter (#2266), it changes nothing and says so.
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
     * waiting for the player to leave the pod, or for its spot to clear; or, when the sidebar shows a host's objective
     * or none, or there are not two charters yet, why the key does nothing.
     */
    static String press(Minecraft client) {
        Optional<Objective> objective = CharterSidebarHud.objective(client);
        if (objective.isEmpty()) {
            return KEY + "off";
        }
        // With one charter there is nothing to hide, so the key changes nothing and the line names no key (#2266).
        if (!CharterSidebarHud.compares(objective.get())) {
            return KEY + "one_charter";
        }
        CharterSidebarHud.toggle();
        if (CharterSidebarHud.hidden()) {
            return KEY + "hidden";
        }
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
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
