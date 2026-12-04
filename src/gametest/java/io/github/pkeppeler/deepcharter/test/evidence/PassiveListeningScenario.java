package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.theme.SonarLook;
import io.github.pkeppeler.deepcharter.test.PodListeningClientTest;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.CameraType;

/**
 * Evidence scenario "passive-listening" (#1028): the real client is the navigator of a Prospector with a passive
 * listener, and a creature moves 6 blocks ahead with no ping. The scope's title reads the listener's range, the
 * half-range ring (its 12 blocks) is in the heard colour, the creature is a hollow diamond, and the legend under the
 * hint names the diamonds. Then the pod's power is cut, and the title reads that the listener is off for want of power,
 * with nothing heard. Each still has a zoom on the scope. The scene is {@link PodListeningClientTest}'s.
 */
public class PassiveListeningScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int HOLD_FRAMES = 6;
    /** GUI pixels round the scope's square that its zoom keeps: the title over it and the legend under it. */
    private static final int ZOOM_ABOVE = 12;

    private static final int ZOOM_BELOW = 34;
    private static final int ZOOM_RIGHT = 90;

    @Override
    protected String name() {
        return "passive-listening";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            PodListeningClientTest.stage(context, two);
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            try {
                PodListeningClientTest.awaitHeard(context);
                hold(context);
                scopeStill(context, "listening-heard");
                PodListeningClientTest.cutPower(context);
                hold(context);
                scopeStill(context, "listening-off-no-power");
            } finally {
                PodListeningClientTest.release();
            }
        }
    }

    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME); // tick-wait: the clip is cut at fixed frames
            context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
            frame(context);
        }
    }

    /** A still of the whole screen and its zoom on the scope with its title, hint and legend. */
    private void scopeStill(ClientGameTestContext context, String name) {
        context.runOnClient(client -> {
            client.gui.toastManager().clear();
            client.gui.hud.getChat().clearMessages(false);
        });
        screenshot(context, name);
        int[] scope = context.computeOnClient(client -> new int[] {
            SonarLook.current().margin(),
            (client.getWindow().getGuiScaledHeight() - SonarLook.current().scopePixels()) / 2,
            SonarLook.current().scopePixels()
        });
        zoomStill(
                context,
                name,
                name + "-zoom",
                Math.max(0, scope[0] - 2),
                Math.max(0, scope[1] - ZOOM_ABOVE),
                scope[2] + ZOOM_RIGHT,
                scope[2] + ZOOM_ABOVE + ZOOM_BELOW);
    }
}
