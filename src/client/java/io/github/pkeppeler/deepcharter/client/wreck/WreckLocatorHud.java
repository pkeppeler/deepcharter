package io.github.pkeppeler.deepcharter.client.wreck;

import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Red-first stub of the locator panel (#1676). */
public final class WreckLocatorHud {
    private WreckLocatorHud() {}

    public static boolean expanded() {
        return false;
    }

    public static List<Component> lines(Minecraft client) {
        return List.of();
    }

    public static Optional<HudKeepClear.Rect> box(Minecraft client, int guiWidth, int guiHeight) {
        return Optional.empty();
    }
}
