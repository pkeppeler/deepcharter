package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.QuietTransmissions;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import io.github.pkeppeler.deepcharter.transmission.Transmission;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.transmission.Transmissions;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.resources.Identifier;

/**
 * Client GameTest for #62. Transmissions fired for a charter reach the real client in order, one after another, each in
 * the script's framing, and a relay counts its loops by the world's day. Those fired while the client was offline are
 * delivered when it logs in again. A crossing's transmission over the fade is {@link TransmissionCrossingClientTest}'s.
 */
public class TransmissionsClientTest extends TransmissionCases implements FabricClientGameTest {
    private static final String TWO_PLAYER_NAME = "Two Player Overlay";
    private static final long TICKS_PER_DAY = 24_000L;
    /** A fuse on client ticks for a wait that has no other limit. About 3 minutes at 20 ticks a second. */
    private static final int CLIENT_TICK_FUSE = 3600;
    /** Player count once the client has dropped: the mock stays online. */
    private static final int MOCK_ONLY = 1;

    /** Pixels of the red of an unknown sender's header, 0xFF5A4F. */
    private static long redPixels(Path screenshot) {
        return countPixels(screenshot, (red, green, blue) -> near(red, 0xFF) && near(green, 0x5A) && near(blue, 0x4F));
    }

    /** Pixels of the amber of a relay's header, 0xFFC857. */
    private static long amberPixels(Path screenshot) {
        return countPixels(screenshot, (red, green, blue) -> near(red, 0xFF) && near(green, 0xC8) && near(blue, 0x57));
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (var _ = QuietTransmissions.shown()) {
            transmissionsReachTheClientInOrderAndOnLogin(context);
        }
    }

    /**
     * The mock player founds the charter and the real client joins it. A live transmission arrives, typed in the colour
     * of its framing. A second one waits behind it. Then the client disconnects while the mock stays online, two
     * transmissions fire while it is away, and its own login alone delivers them, from where it left off.
     */
    private static void transmissionsReachTheClientInOrderAndOnLogin(ClientGameTestContext context) {
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            UUID mock = two.mock().player().getUUID();
            CharterId charter = two.server().computeOnServer(server -> {
                require(Charters.found(server, mock, TWO_PLAYER_NAME).isEmpty(), "founding should succeed");
                return Charters.charterOfOrThrow(server, mock).orElseThrow().id();
            });
            UUID real = two.server()
                    .computeOnServer(server -> server.getPlayerList().getPlayers().stream()
                            .map(player -> player.getUUID())
                            .filter(uuid -> !uuid.equals(mock))
                            .findFirst()
                            .orElseThrow());
            two.server().runOnServer(server -> {
                require(
                        Charters.apply(server, real, charter).isEmpty()
                                && Charters.approve(server, mock, real).isEmpty(),
                        "applying and approving should succeed");
            });

            // Two at once: the first types out, the second waits for it and takes the screen when the first is done.
            two.server().runOnServer(server -> {
                // Founding sent t01 already, and the client was sent it on joining: firing it again changes nothing.
                Transmissions.fire(server, charter, id("t01"));
                Transmissions.fire(server, charter, id("t10"));
            });
            ClientWait.until(
                    context,
                    "transmission t01 on the overlay",
                    client -> TransmissionOverlay.transmission()
                            .map(Transmission::id)
                            .equals(Optional.of(id("t01"))),
                    client -> seen());
            String body = context.computeOnClient(client -> TransmissionOverlay.bodyFull());
            require(
                    body.contains("Welcome to H. Colom & Co., " + TWO_PLAYER_NAME + "!") && !body.contains("[CHARTER]"),
                    "The charter is " + TWO_PLAYER_NAME + ", the text is: " + body);
            ClientWait.until(
                    context, "the transmission typed out", client -> TransmissionOverlay.typed(), client -> seen());
            require(
                    greenPixels(context.takeScreenshot("transmission-live")) >= 50,
                    "A live transmission is typed in phosphor green");
            ClientWait.until(
                    context,
                    "transmission t10 on the overlay",
                    client -> TransmissionOverlay.transmission()
                            .map(Transmission::id)
                            .equals(Optional.of(id("t10"))),
                    client -> seen());
            ClientWait.until(
                    context, "the transmission typed out", client -> TransmissionOverlay.typed(), client -> seen());
            require(
                    !(redPixels(context.takeScreenshot("transmission-unknown")) < 20),
                    "A transmission from an unknown sender has a red header");
            String fragment = context.computeOnClient(
                    client -> TransmissionOverlay.headerShown() + "|" + TransmissionOverlay.bodyFull());
            require(
                    fragment.startsWith("▌INCOMING — [SOURCE UNKNOWN]|") && fragment.endsWith("\n\n▌SIGNAL LOST"),
                    "A fragment is framed from an unknown source and ends with the signal lost: " + fragment);

            // A relay: the dead crew's pod, and the loop counter the script gives, one more for each day of the world.
            two.server().runOnServer(server -> Transmissions.fire(server, charter, id("t12")));
            ClientWait.until(
                    context,
                    "relay t12 typed out on the overlay",
                    client -> TransmissionOverlay.transmission()
                                    .map(Transmission::id)
                                    .equals(Optional.of(id("t12")))
                            && TransmissionOverlay.typed(),
                    client -> seen());
            String relay = context.computeOnClient(client -> TransmissionOverlay.headerShown() + "|"
                    + String.format(
                            Locale.ROOT,
                            "%,d",
                            14_002 + Objects.requireNonNull(client.level).getGameTime() / TICKS_PER_DAY)
                    + "|" + TransmissionOverlay.bodyFull());
            String[] parts = relay.split("\\|", 3);
            require(
                    parts[0].equals("▌AUTOMATIC RELAY — POD MOLE-0388 — LOOP\u00a0" + parts[1])
                            && parts[2].endsWith("\n\n▌RELAY RESTARTS"),
                    "A relay names its pod, counts its loops and restarts: " + relay);
            require(!(amberPixels(context.takeScreenshot("transmission-relay")) < 20), "A relay has an amber header");

            // Offline: the client leaves, the mock stays. The mock is sent these at once, the client when it logs
            // in again.
            two.connection().close();
            ClientWait.until(context, "the client out of the world", client -> client.level == null);
            for (int tick = 0; two.server().computeOnServer(server -> server.getPlayerCount()) > MOCK_ONLY; tick++) {
                require(tick <= CLIENT_TICK_FUSE, "the server never dropped the disconnected client");
                context.waitTick();
            }
            List<Identifier> missed = two.server().computeOnServer(server -> {
                Transmissions.fire(server, charter, id("t07"));
                Transmissions.fire(server, charter, id("t09"));
                return TransmissionData.get(server).progress(charter).unsent(real);
            });
            require(
                    missed.equals(List.of(id("t07"), id("t09"))),
                    "The offline client has not been sent t07 and t09, in order: " + missed);

            try (var _ = two.server().connect()) {
                ClientWait.until(
                        context,
                        "transmission t07 on the overlay",
                        client -> TransmissionOverlay.transmission()
                                .map(Transmission::id)
                                .equals(Optional.of(id("t07"))),
                        client -> seen());
                ClientWait.until(
                        context,
                        "transmission t09 on the overlay",
                        client -> TransmissionOverlay.transmission()
                                .map(Transmission::id)
                                .equals(Optional.of(id("t09"))),
                        client -> seen());
                require(
                        two.server()
                                .computeOnServer(server -> TransmissionData.get(server)
                                        .progress(charter)
                                        .unsent(real)
                                        .isEmpty()),
                        "Nothing should be left to send the client once the login has delivered it");
            }
        }
    }
}
