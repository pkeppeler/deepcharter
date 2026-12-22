package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.UpgradeTerminalClientTest;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/**
 * Evidence scenario "m2-upgrade-terminal" for #73 and #2195: a charter holding the money of one first haul, with a
 * Mole parked at the upgrade terminal, reads the scanner and hull tracks bare (tier 1 for sale, tier 2 locked behind
 * it) and buys the scanner. Stills of each.
 */
public class UpgradeTerminalScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int TYPING_FRAMES = 30;
    private static final int HOLD_FRAMES = 8;
    /** What a stock Mole's first layer 1 run earns, about (EconomyAffordabilityTest). */
    private static final long FIRST_HAUL = 123;

    @Override
    protected String name() {
        return "m2-upgrade-terminal";
    }

    @Override
    protected Pacing pacing() {
        return new Pacing(TICKS_PER_FRAME, TYPING_FRAMES, HOLD_FRAMES);
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            UpgradeTerminalClientTest.Scene scene =
                    singleplayer.getServer().computeOnServer(UpgradeTerminalClientTest::setUp);
            singleplayer.getServer().runOnServer(server -> {
                Charter charter = Charters.charterOfOrThrow(
                                server,
                                server.getPlayerList().getPlayers().getFirst().getUUID())
                        .orElseThrow();
                Charters.spend(server, charter.id(), charter.account() - FIRST_HAUL)
                        .ifPresent(refusal -> {
                            throw new IllegalStateException("spending down to the first haul: " + refusal);
                        });
            });
            ClientWait.until(
                    context,
                    "the account at one first haul",
                    client -> ClientCharter.view()
                            .map(charter -> charter.balance() == FIRST_HAUL)
                            .orElse(false),
                    client -> "charter " + ClientCharter.view());

            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.terminal())));
            ClientWait.screen(context, UpgradeScreen.class);
            UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
            typeOut(context, () -> screen.typewriter().done());
            still(context, "upgrade-terminal");

            context.clickScreenButton("HULL  T0");
            still(context, "hull-tier-1-for-sale");

            context.clickScreenButton("SCANNER  T0");
            still(context, "scanner-tier-1-for-sale");

            context.clickScreenButton("BUY TIER 1  $100");
            ClientWait.until(
                    context,
                    "a scanner installed at tier 1",
                    client -> screen.upgrade().orElseThrow().pod().orElseThrow().slots().stream()
                            .anyMatch(slot -> slot.track() == ComponentTrack.SCANNER && slot.installed() == 1));
            still(context, "scanner-bought");
            context.setScreen(() -> null);
        }
    }
}
