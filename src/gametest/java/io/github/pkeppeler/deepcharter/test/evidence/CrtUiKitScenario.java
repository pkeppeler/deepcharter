package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.CrtDemoScreen;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * Evidence scenario "m2-crt-ui-kit" for #53: the demo screen types its text out, then a name is typed into the
 * field. The title screen is enough: the kit needs no world.
 */
public class CrtUiKitScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int TYPING_FRAMES = 40;
    private static final int END_FRAMES = 6;

    @Override
    protected String name() {
        return "m2-crt-ui-kit";
    }

    @Override
    protected Pacing pacing() {
        return new Pacing(TICKS_PER_FRAME, TYPING_FRAMES, TERMINAL_PACING.holdFrames());
    }

    @Override
    protected void run(ClientGameTestContext context) {
        context.setScreen(CrtDemoScreen::new);
        ClientWait.screen(context, CrtDemoScreen.class);
        CrtDemoScreen screen = context.computeOnClient(client -> ClientSession.screen(client, CrtDemoScreen.class));
        typeOut(context, () -> screen.typewriter().done());
        RealInput.type(context, "RIGGS");
        for (int i = 0; i < END_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
        screenshot(context, "crt-ui-kit");
        context.setScreen(() -> null);
    }
}
