package io.github.pkeppeler.deepcharter.client.scanner;

import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayView;
import io.github.pkeppeler.deepcharter.scanner.SurveySlipItem;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import org.jspecify.annotations.Nullable;

/**
 * Client entry point for the scanner, called from DeepCharterClient.
 * Each part of the scanner feature registers itself from here, one line per part.
 */
public final class ScannerClientInit {
    private ScannerClientInit() {}

    public static void init() {
        ScannerClientRegistry.register();
        ScannerHud.init();
        ScannerViewKeys.register();
        ClientExplored.init();
        XrayView.init();
        ClientCrew.init();
        // What a survey slip does when read (#1653), after its spec line.
        ItemTooltipCallback.EVENT.register(
                (stack, context, flag, lines) -> SurveySlipItem.tooltip(stack).ifPresent(lines::add));
        // Release once the level is gone: a last frame would re-create the texture after a queued release.
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.level == null) {
                ScannerRuler.release();
                for (ScannerMap map : new ScannerMap[] {ScannerMap.HUD, ScannerMap.VIEW}) {
                    if (map.held()) {
                        map.release();
                    }
                }
                ScannerMap.releaseTiles();
            }
        });
    }

    // test-seam: the client test reads that the map's picture is held after a scan and gone after the disconnect
    public static boolean mapHeld() {
        return ScannerMap.HUD.held();
    }

    // test-seam: the client test reads that the full view's picture is freed when the view closes
    public static boolean viewMapHeld() {
        return ScannerMap.VIEW.held();
    }

    // test-seam: the client test reads which thread freed the picture, which nothing in the game reads back
    public static @Nullable Boolean mapReleasedOnRenderThread() {
        return ScannerMap.HUD.releasedOnRenderThread();
    }
}
