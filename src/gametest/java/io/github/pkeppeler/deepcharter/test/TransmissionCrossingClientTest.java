package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.layer.BreachEffects;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HeldMoleTransmission;
import io.github.pkeppeler.deepcharter.test.support.QuietTransmissions;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.transmission.Transmission;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Client GameTest for #62 and #1333. A real breach crossing shows its transmission over the fade, in the script's
 * framing: the header in the colour of its framing, the text with {@code [CHARTER]} filled in, and the framing's
 * closing line. Delivery in order and on login is {@link TransmissionsClientTest}'s.
 */
public class TransmissionCrossingClientTest extends TransmissionCases implements FabricClientGameTest {
    private static final String FROM_PERSONNEL = "▌INCOMING — PERSONNEL, H. COLOM & CO.";
    private static final String END_OF_MESSAGE = "▌END OF MESSAGE";
    private static final String CREW_NAME = "Overlay Crew";
    private static final double X = 2400.5;
    private static final double Z = 2400.5;
    /** Client ticks to wait for a queued transmission to start, if it was wrongly queued. */
    private static final int DROP_TICKS = 10;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (var _ = QuietTransmissions.shown()) {
            theDirectorFieldIsFilledWithTheDirectorsName();
            aCrossingShowsItsTransmissionOverTheFade(context);
        }
    }

    /** The overlay fills {@code [DIRECTOR]} with the name the server sent and leaves no literal field behind. */
    private static void theDirectorFieldIsFilledWithTheDirectorsName() {
        String filled = TransmissionOverlay.fill(
                "[CHARTER] signs. [DIRECTOR] signs. [DIRECTOR] again.", CREW_NAME, "Test Director");
        require(
                filled.equals(CREW_NAME + " signs. Test Director signs. Test Director again."),
                "The charter and Director fields should be filled, the text is: " + filled);
    }

    /**
     * A real crossing brings t11 to the charter's player, framed live from Personnel, and the text is drawn over the
     * black of the fade (which this test starts itself: a crossing in place has none).
     */
    private static void aCrossingShowsItsTransmissionOverTheFade(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the client in the world", client -> client.player != null && client.level != null);
            String player = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer first = server.getPlayerList().getPlayers().getFirst();
                first.setPermanentlyInvulnerable(true);
                require(Charters.found(server, first.getUUID(), CREW_NAME).isEmpty(), "founding should succeed");
                HeldMoleTransmission.moleTransmission(server, first);
                // Generate the arrival area in layer 2 now so the crossing does not wait on it.
                ServerLevel two = TestLayers.level(server, 2);
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        two.getChunk((int) X / 16 + dx, (int) Z / 16 + dz);
                    }
                }
                ServerLevel one = TestLayers.level(server, 1);
                // Layer 1's zones have transmissions of their own. They are marked fired and sent, so only the
                // crossing's transmission reaches the overlay.
                CharterId charter = Charters.charterOfOrThrow(server, first.getUUID())
                        .orElseThrow()
                        .id();
                TransmissionData data = TransmissionData.get(server);
                for (String zone : List.of("t07", "t08", "t09", "t10")) {
                    data.fire(charter, TransmissionCatalog.require(id(zone)));
                }
                data.markSent(
                        charter, first.getUUID(), data.progress(charter).fired().size());
                // A crossing is read from the layer last seen, so the player is first put in layer 1.
                first.teleportTo(one, X, TestLayers.band(one, 1).minY() + 40, Z, Set.of(), 0, 0, true);
                return first.getGameProfile().name();
            });
            ClientWait.until(context, "the client in layer 1", client -> TestLayers.clientIsIn(client, 1));
            context.waitTicks(20); // tick-wait: the server notes the layer a player is in over its next ticks
            // The founding's welcome (t01) is on the overlay or queued: cleared, so the crossing's is next.
            context.runOnClient(client -> TransmissionOverlay.reset());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                // One block under the floor of layer 1, so it crosses on the next server tick.
                server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .teleportTo(one, X, TestLayers.band(one, 1).minY() - 1, Z, Set.of(), 0, 0, true);
            });

            ClientWait.until(
                    context,
                    "transmission t11 on the overlay",
                    client -> TransmissionOverlay.transmission()
                            .map(Transmission::id)
                            .equals(Optional.of(id("t11"))),
                    client -> seen());
            String body = context.computeOnClient(client -> TransmissionOverlay.bodyFull());
            require(
                    body.startsWith("Congratulations on your first breach!") && body.endsWith("\n\n" + END_OF_MESSAGE),
                    "t11 is the script's text, closed by the live framing's last line; the text is: " + body);
            ClientWait.until(
                    context, "the transmission typed out", client -> TransmissionOverlay.typed(), client -> seen());
            String header = context.computeOnClient(client -> TransmissionOverlay.headerShown());
            require(header.equals(FROM_PERSONNEL), "t11 is live from Personnel, the header is: " + header);
            require(
                    context.computeOnClient(
                            client -> TransmissionOverlay.bodyShown().equals(TransmissionOverlay.bodyFull())),
                    "A typed transmission shows its whole text");
            require(
                    greenPixels(context.takeScreenshot("transmission-overlay")) >= 50,
                    "The overlay should draw its text on screen");

            // The breach fade keeps running under the text: at its black plateau the text is the only bright thing
            // on screen.
            context.runOnClient(client -> {
                TransmissionOverlay.reset();
                BreachEffects.begin(true);
                TransmissionOverlay.enqueue(new TransmissionPayload(id("t01"), CREW_NAME, player));
            });
            // A screen covers the HUD and stops the overlay typing while the fade runs on to black under it (#1245).
            ClientWait.until(
                    context,
                    "the whole transmission header typed over the black of the breach fade, with no screen open",
                    client -> client.gui.screen() == null
                            && BreachEffects.fadeAlpha(0f) >= 1f
                            && TransmissionOverlay.headerShown().equals(FROM_PERSONNEL),
                    client -> seen() + ", fade alpha " + BreachEffects.fadeAlpha(0f) + ", "
                            + ClientWait.describe(client));
            // Read before the shot: no client tick runs between this and the frame the shot draws, and ticks do run
            // before takeScreenshot returns (#2592).
            String atTheShot = context.computeOnClient(TransmissionCases::onScreen);
            Path shot = context.takeScreenshot("transmission-over-fade");
            long overFade = greenPixels(shot);
            require(
                    overFade >= 20,
                    "The transmission should be drawn over the black of the fade, not under it; the shot has "
                            + overFade + " green pixels and " + blackPixels(shot)
                            + " pure black ones (a drawn fade leaves most of it black); at the shot: " + atTheShot);
            context.runOnClient(client -> {
                BreachEffects.reset();
                TransmissionOverlay.reset();
            });

            // A transmission the data file does not list must be dropped, not thrown from the packet handler, which
            // would disconnect the player.
            context.runOnClient(
                    client -> TransmissionOverlay.enqueue(new TransmissionPayload(id("t99"), CREW_NAME, player)));
            require(
                    context.computeOnClient(client -> client.gui.screen() == null),
                    "no screen is open, so the overlay ticks and would start a queued transmission");
            context.waitTicks(
                    DROP_TICKS); // tick-wait: the overlay starts a queued transmission on a client tick, so a dropped
            // one must stay off the screen for a few
            require(
                    !context.computeOnClient(client -> TransmissionOverlay.active()),
                    "An unknown transmission should be dropped");
        }
    }
}
