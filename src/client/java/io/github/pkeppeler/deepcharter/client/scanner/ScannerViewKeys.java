package io.github.pkeppeler.deepcharter.client.scanner;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookKeys;
import io.github.pkeppeler.deepcharter.client.hangar.WreckMarkerHud;
import io.github.pkeppeler.deepcharter.client.ui.WaypointsScreen;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;

/**
 * The scanner's full view key (#1507): M, Xaero's World Map's key for its full-screen map, opens {@link
 * ScannerViewScreen} for anyone aboard a pod with a working scanner and no screen open, or the explored map (#2264)
 * aboard one with Map memory, and closes it again. Each player opens their own, so the navigator can study the scan
 * while the pilot drives. With no map to open, on foot or in a pod without either, it opens the waypoint list instead
 * (#2262).
 */
public final class ScannerViewKeys {
    public static final KeyMapping OPEN = new KeyMapping(
            "key.deepcharter.scanner_view",
            InputConstants.Type.KEYBOARD,
            InputConstants.KEY_M,
            HandbookKeys.OPEN.getCategory());

    private ScannerViewKeys() {}

    static void register() {
        KeyMappingHelper.registerKeyMapping(OPEN);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (OPEN.consumeClick()) {
                if (client.gui.screen() == null) {
                    if (ScannerViewScreen.opens(client)) {
                        ScannerViewScreen.open(client);
                    } else {
                        client.gui.setScreen(new WaypointsScreen(WreckMarkerHud::waypoints, OPEN));
                    }
                }
            }
        });
    }
}
