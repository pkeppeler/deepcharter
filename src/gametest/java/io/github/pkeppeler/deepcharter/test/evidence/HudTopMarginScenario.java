package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudTop;
import io.github.pkeppeler.deepcharter.client.ui.mixin.OptionsSubScreenAccess;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.test.ScannerHudTest;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;

/**
 * Evidence scenario "hud-top-margin" for #2251: the cockpit at GUI scale 2 with the HUD's top margin off
 * ({@code hud-top-margin-off}) and at a MacBook notch's 74 screen pixels ({@code hud-top-margin-notch}); the slider in
 * Accessibility Settings with its band and tooltip ({@code hud-top-margin-slider}); and the HUD on foot at GUI scale 4
 * ({@code hud-top-margin-foot-gui4}). The window is not on a notched screen, so the scenario pretends it is fullscreen.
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
                // The test pack's sample chapter stands before chapter 1, and its step has no line in the game.
                singleplayer.getServer().runOnServer(server -> {
                    Charter charter = Charters.charterOfOrThrow(
                                    server,
                                    server.getPlayerList()
                                            .getPlayers()
                                            .getFirst()
                                            .getUUID())
                            .orElseThrow();
                    HandbookChapters.all(server).stream()
                            .filter(chapter ->
                                    chapter.key().identifier().getPath().equals("sample"))
                            .flatMap(chapter -> chapter.value().directives().stream())
                            .forEach(entry -> HandbookProgressData.get(server).complete(charter.id(), entry.id()));
                });
                HudTop.pretendFullscreen(true);
                shoot(context, 0, "hud-top-margin-off");
                shoot(context, NOTCH, "hud-top-margin-notch");
                slider(context);
                onFootAtScale4(context, singleplayer);
            } finally {
                HudTop.pretendFullscreen(null);
                context.runOnClient(client -> HudTop.option().set(0));
                EvidencePins.reset();
            }
        }
    }

    /** Accessibility Settings, opened from Options, with the slider focused, so its band shows, and the pointer on it, so its tooltip does. */
    private void slider(ClientGameTestContext context) {
        context.runOnClient(client -> client.gui.setScreen(new OptionsScreen(new PauseScreen(true), client.options)));
        context.waitTicks(2);
        context.clickScreenButton("options.accessibility");
        context.waitTicks(2);
        int[] at = context.computeOnClient(client -> {
            OptionsList list = Objects.requireNonNull(
                    ((OptionsSubScreenAccess) Objects.requireNonNull(client.gui.screen())).deepcharter$list());
            AbstractWidget slider = Objects.requireNonNull(list.findOption(HudTop.option()), "the slider");
            slider.setFocused(true);
            int scale = client.getWindow().getGuiScale();
            return new int[] {(slider.getX() + slider.getWidth() / 4) * scale, (slider.getY() + 10) * scale};
        });
        context.getInput().setCursorPos(at[0], at[1]);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the tooltip waits a moment before it shows
        screenshot(context, "hud-top-margin-slider");
        context.getInput().setCursorPos(0, 0);
        context.runOnClient(client -> client.gui.setScreen(null));
    }

    private void onFootAtScale4(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer
                .getServer()
                .runOnServer(
                        server -> server.getPlayerList().getPlayers().getFirst().stopRiding());
        ClientWait.until(
                context,
                "the pilot out of the pod",
                client -> client.player != null && client.player.getVehicle() == null);
        context.getInput().resizeWindow(4 * 427, 4 * 240);
        context.runOnClient(client -> client.options.guiScale().set(4));
        ClientWait.until(context, "GUI scale 4", client -> client.getWindow().getGuiScale() == 4);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the window resizes and the HUD lays itself out
        context.runOnClient(client -> {
            client.gui.toastManager().clear();
            TransmissionOverlay.reset();
            client.gui.hud.getChat().clearMessages(true);
        });
        context.waitTicks(2);
        context.takeScreenshot("hud-top-margin-foot-gui4");
        context.getInput().resizeWindow(854, 480);
        context.runOnClient(client -> client.options.guiScale().set(2));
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
