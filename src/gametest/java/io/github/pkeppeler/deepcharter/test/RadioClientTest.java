package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.theme.TransmissionLook;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.QuietTransmissions;
import io.github.pkeppeler.deepcharter.transmission.RadioLine;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import java.util.Optional;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.resources.Identifier;

/**
 * Client GameTest of Hal's radio lines in the overlay (#2203): a transmission goes first, at most two lines wait and in
 * their order, and a line that could not be shown in time is dropped rather than played late.
 */
public class RadioClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (var _ = QuietTransmissions.shown();
                TestSingleplayerContext _ = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            aTransmissionGoesFirstAndTwoLinesWaitBehindIt(context);
            aLineThatWaitsTooLongIsDropped(context);
        }
    }

    private static void aTransmissionGoesFirstAndTwoLinesWaitBehindIt(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            TransmissionOverlay.radio(RadioLine.BOARD);
            TransmissionOverlay.enqueue(new TransmissionPayload(
                    Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t06"), "Radio Crew", "Radio Director"));
            TransmissionOverlay.radio(RadioLine.DRIVE);
            // One too many: it is dropped, and the hello is not pushed out.
            TransmissionOverlay.radio(RadioLine.DRILL);
        });
        ClientWait.until(
                context,
                "the transmission on screen",
                client -> TransmissionOverlay.transmission().isPresent());
        context.runOnClient(client -> TransmissionOverlay.dismiss());
        awaitLine(context, RadioLine.BOARD);
        context.runOnClient(client -> TransmissionOverlay.dismiss());
        awaitLine(context, RadioLine.DRIVE);
        context.runOnClient(client -> TransmissionOverlay.dismiss());
        context.waitTicks(5); // tick-wait: nothing may follow
        require(
                !context.computeOnClient(client -> TransmissionOverlay.active()),
                "a third line should have been dropped");
    }

    private static void aLineThatWaitsTooLongIsDropped(ClientGameTestContext context) {
        int wait = context.computeOnClient(client -> TransmissionLook.current().radioWaitTicks());
        context.setScreen(() -> new ChatScreen("", false));
        context.runOnClient(client -> TransmissionOverlay.radio(RadioLine.FLY));
        context.waitTicks(wait + 5); // tick-wait: the line's time behind an open screen is a fixed number of ticks
        context.setScreen(() -> null);
        context.waitTicks(5); // tick-wait: it would start on the next tick
        require(
                !context.computeOnClient(client -> TransmissionOverlay.active()),
                "a line behind a screen for too long should not be played late");
    }

    private static void awaitLine(ClientGameTestContext context, RadioLine line) {
        ClientWait.until(
                context,
                "Hal's " + line + " line",
                client -> TransmissionOverlay.radioShown().equals(Optional.of(line)));
    }
}
