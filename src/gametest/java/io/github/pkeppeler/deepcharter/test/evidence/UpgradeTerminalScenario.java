package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.UpgradeTerminalClientTest;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/**
 * Evidence scenario "m2-upgrade-terminal" for #73: a charter with a Mole parked at the upgrade terminal reads the hull
 * track bare: tier 1 crafted, tier 2 locked until it is fitted (#1610), tier 3 needing a Prospector and tier 4 no
 * chassis yet (#1672). The crafted tier 1 goes in, and tier 2 is bought, trading it in (#1661). Stills of each.
 */
public class UpgradeTerminalScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int TYPING_FRAMES = 30;
    private static final int HOLD_FRAMES = 8;

    @Override
    protected String name() {
        return "m2-upgrade-terminal";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            UpgradeTerminalClientTest.Scene scene =
                    singleplayer.getServer().computeOnServer(UpgradeTerminalClientTest::setUp);

            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.terminal())));
            ClientWait.screen(context, UpgradeScreen.class);
            UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
            for (int i = 0; i < TYPING_FRAMES && !screen.typewriter().done(); i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            hold(context);
            screenshot(context, "upgrade-terminal");

            context.clickScreenButton("HULL  T0");
            hold(context);
            screenshot(context, "hull-prices");

            // The crafted tier 1 hull goes in, as its unit would, and the terminal reopens on the new view.
            singleplayer.getServer().runOnServer(server -> {
                PodEntity pod = TestEntities.require(server.overworld(), scene.pod(), PodEntity.class);
                PodComponents.install(
                        pod,
                        ComponentItems.mint(
                                server,
                                ComponentTrack.HULL,
                                1,
                                PodComponents.registration(pod).orElseThrow().owner()));
            });
            context.setScreen(() -> null);
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.terminal())));
            ClientWait.screen(context, UpgradeScreen.class);
            UpgradeScreen fitted = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
            ClientWait.until(
                    context,
                    "the upgrade screen finished typing",
                    client -> fitted.typewriter().done(),
                    client -> "typewriter text '" + fitted.typewriter().text() + "'");
            context.clickScreenButton("HULL  T1");
            hold(context);
            screenshot(context, "hull-fitted");

            context.clickScreenButton("BUY TIER 2  $450  TRADES IN T1 (-$50)");
            ClientWait.until(
                    context,
                    "a hull installed at tier 2",
                    client -> fitted.upgrade().orElseThrow().pod().orElseThrow().slots().stream()
                            .anyMatch(slot -> slot.track() == ComponentTrack.HULL && slot.installed() == 2));
            hold(context);
            screenshot(context, "hull-traded-in");
            context.setScreen(() -> null);
        }
    }

    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }
}
