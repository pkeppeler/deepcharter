package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudTop;
import io.github.pkeppeler.deepcharter.test.ScannerHudTest;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * Evidence scenario "hud-top-margin" for #2251: the cockpit at GUI scale 2 with the HUD's top margin off
 * ({@code hud-top-margin-off}) and at a MacBook notch's 74 screen pixels ({@code hud-top-margin-notch}). The window is
 * not on a notched screen, so the scenario pretends it is fullscreen.
 */
public class HudTopMarginScenario extends EvidenceScenario {
    private static final int NOTCH = 74;
    private static final int SETTLE_TICKS = 25;

    @Override
    protected String name() {
        return "hud-top-margin";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            EvidenceWorld.pin(context, singleplayer);
            context.runOnClient(client -> client.options.guiScale().set(2));
            EvidencePins.lightFlickerOff = true;
            EvidencePins.handsHidden = true;
            try {
                ScannerHudTest.rideWithGoldAhead(context, singleplayer.getServer(), 1);
                HudTop.pretendFullscreen(true);
                shoot(context, 0, "hud-top-margin-off");
                shoot(context, NOTCH, "hud-top-margin-notch");
            } finally {
                HudTop.pretendFullscreen(null);
                context.runOnClient(client -> HudTop.option().set(0));
                EvidencePins.reset();
            }
        }
    }

    private void shoot(ClientGameTestContext context, int margin, String still) {
        context.runOnClient(client -> {
            HudTop.option().set(margin);
            client.gui.toastManager().clear();
            TransmissionOverlay.reset();
            client.gui.hud.getChat().clearMessages(true);
        });
        context.waitTicks(SETTLE_TICKS); // tick-wait: the gauges ease and the scanner rescans
        screenshot(context, still);
        frame(context);
    }
}
