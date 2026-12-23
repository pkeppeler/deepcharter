package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.hangar.WreckMarkerHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.WreckMarkerScene;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Evidence scenario "wreck-marker" (#2262): the player's Mole lies wrecked 80 blocks under them and 30 south. Facing
 * away, a pointer at the screen's edge and its label show the way; the player turns round, looks down until the marker
 * sits on the wreck's place, and walks toward it, the distance across counting down.
 */
public class WreckMarkerScenario extends EvidenceScenario {
    private static final int SOUTH_OF_PLAYER = 30;
    private static final int DOWN = 80;
    private static final float NORTH = 180f;
    private static final int TURN_FRAMES = 40;
    private static final int DIVE_FRAMES = 24;
    private static final int WALK_FRAMES = 30;

    /** Degrees down to the wreck from the slab's middle. */
    private static final float AT_WRECK = 70f;

    @Override
    protected String name() {
        return "wreck-marker";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            BlockPos feet = WreckMarkerScene.platform(context, singleplayer);
            WreckMarkerScene.wreck(singleplayer, feet, SOUTH_OF_PLAYER, DOWN);
            ClientWait.until(
                    context,
                    "the wreck's marker",
                    client -> WreckMarkerHud.target(client).isPresent());
            clear(context);
            look(context, NORTH, 0f);
            tickFrames(context, 20);
            screenshot(context, "wreck-marker-pointer");
            for (int step = 1; step <= TURN_FRAMES; step++) {
                look(context, NORTH + 180f * step / TURN_FRAMES, 0f);
                tickFrames(context, 1);
            }
            for (int step = 1; step <= DIVE_FRAMES; step++) {
                look(context, 0f, (AT_WRECK - 20f) * step / DIVE_FRAMES);
                tickFrames(context, 1);
            }
            tickFrames(context, 15);
            screenshot(context, "wreck-marker-spot");
            context.getInput().holdKey(options -> options.keyUp);
            tickFrames(context, WALK_FRAMES / 3);
            context.getInput().releaseKey(options -> options.keyUp);
            tickFrames(context, 15);
            screenshot(context, "wreck-marker-nearer");
        }
    }

    private static void look(ClientGameTestContext context, float yaw, float pitch) {
        context.runOnClient(client -> {
            ClientSession.player(client).setYRot(yaw);
            ClientSession.player(client).setXRot(pitch);
        });
    }

    /** Waits out the founding's transmissions, then clears the toasts and the chat so the HUD reads. */
    private static void clear(ClientGameTestContext context) {
        for (int round = 0; round < 10; round++) {
            context.runOnClient(client -> TransmissionOverlay.reset());
            context.waitTicks(20); // tick-wait: the transmissions that founding fires arrive over several seconds
        }
        context.runOnClient(client -> {
            client.gui.toastManager().clear();
            client.gui.hud.getChat().clearMessages(false);
            client.gui.hud.setOverlayMessage(Component.empty(), false);
        });
    }
}
