package io.github.pkeppeler.deepcharter.client.wreck;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookKeys;
import net.minecraft.client.KeyMapping;

/** Red-first stub of the locator's key (#1676). */
public final class WreckLocatorKeys {
    public static final KeyMapping TOGGLE = new KeyMapping(
            "key.deepcharter.wreck_locator", InputConstants.Type.KEYBOARD, InputConstants.KEY_N,
            HandbookKeys.OPEN.getCategory());

    private WreckLocatorKeys() {}
}
