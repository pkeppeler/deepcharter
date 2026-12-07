package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.test.support.ForceSendProbe;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;

/**
 * Creative flight's landing makes vanilla's force-send on every landing, so a player who lands at least once in 200
 * ticks logs the line at its cooldown rate (#1343). It is benign: each line is over a floor the server holds, so the
 * resend changes nothing the client has, and vanilla's force-send moves no one.
 *
 * <p>Why: while the player flies, the server's own tick simulates the flight, with no gravity, so no server move of the
 * player reaches the floor. The landing packet says on-ground, and the server's previous move had no collision below.
 * Vanilla checks that before it applies the landing (see {@link ForceSendRateCases}).
 *
 * <p>The control: the same flight up and down the bore, never touching the floor, disagrees nowhere.
 */
public class FlightLandingForceSendClientTest extends ForceSendRateCases implements FabricClientGameTest {
    private static final int HOVER_TICKS = 240;
    private static final int HOP_TICKS = 520;
    /** Flight trips in {@link #HOP_TICKS}: about 9 in the exploration (11 in 605 ticks). */
    private static final int LEAST_LANDINGS = 6;
    /** Lines in {@link #HOP_TICKS} at one a cooldown, with the first landing late in its trip. */
    private static final int LEAST_LINES = 2;

    @Override
    void cases(ClientGameTestContext context, TestServerContext server, int floor) {
        Window hover = window(context, server, "creative flight up and down the bore, no landing", HOVER_TICKS, () -> {
            if (!flying(context)) {
                startFlying(context);
                context.getInput().holdKeyFor(options -> options.keyJump, 20);
            }
            context.getInput().holdKeyFor(options -> options.keyJump, 20);
            context.getInput().holdKeyFor(options -> options.keyShift, 15);
        });
        land(context);
        Window hops = window(context, server, "creative flight, landing each trip", HOP_TICKS, () -> {
            startFlying(context);
            context.getInput().holdKeyFor(options -> options.keyJump, 15);
            land(context);
            context.waitTicks(5); // tick-wait: standing between trips
        });

        require(
                hover.landings() == 0 && hover.disagreements() == 0 && hover.lines() == 0,
                "flight that never lands disagreed: " + hover);
        // The client counts a landing a tick before the server reads its packet, so the last may fall past the window.
        require(
                hops.landings() >= LEAST_LANDINGS && hops.disagreements() >= hops.landings() - 1,
                "not every flight landing disagreed: " + hops);
        requireCooldownRun(hops, LEAST_LINES);
        require(
                hops.shots().stream().allMatch(ForceSendProbe.Shot::serverSupported),
                "a flight landing's line over a block the server lacks, which is not benign: " + hops);
    }

    private static boolean flying(ClientGameTestContext context) {
        return context.computeOnClient(client -> client.player != null && client.player.getAbilities().flying);
    }
}
