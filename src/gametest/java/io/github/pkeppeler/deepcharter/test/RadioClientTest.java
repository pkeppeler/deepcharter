package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.theme.TransmissionLook;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.QuietTransmissions;
import io.github.pkeppeler.deepcharter.transmission.Radio;
import io.github.pkeppeler.deepcharter.transmission.RadioLine;
import io.github.pkeppeler.deepcharter.transmission.RadioState;
import io.github.pkeppeler.deepcharter.transmission.RadioTuning;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;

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
        theDarkTownAndTheLightsAreForAPodBoardedBeforeTheFuse(context);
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

    /**
     * In one world: a player who boards the Mole in the dark town hears it remarked on and hears the lights come on,
     * before any dig. One whose first pod comes after the lights hears neither, however far they drive.
     */
    private static void theDarkTownAndTheLightsAreForAPodBoardedBeforeTheFuse(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            singleplayer.getServer().runOnServer(server -> {
                player(server).setGameMode(GameType.SURVIVAL);
                Charters.found(server, player(server).getUUID(), "Dark Town Crew");
            });
            await(context, singleplayer, "the Mole", server -> mole(server).isPresent());
            BlockPos yard = singleplayer
                    .getServer()
                    .computeOnServer(server -> Colony.placed(server)
                            .orElseThrow(() -> new AssertionError("the colony was not built"))
                            .center()
                            .offset(-34, 1, -18));
            singleplayer
                    .getServer()
                    .runOnServer(server -> player(server)
                            .teleportTo(
                                    server.overworld(),
                                    yard.getX(),
                                    yard.getY(),
                                    yard.getZ(),
                                    Set.of(),
                                    180f,
                                    10f,
                                    true));
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                PodEntity pod = mole(server).orElseThrow();
                pod.teleportTo(yard.getX(), yard.getY(), yard.getZ());
                board(server, pod);
            });

            drive(context, singleplayer, "the dark town remarked on", RadioLine.DARK_TOWN);
            singleplayer.getServer().runOnServer(server -> {
                if (!Terminals.powerOn(player(server))) {
                    throw new AssertionError("the power should go on");
                }
            });
            await(
                    context,
                    singleplayer,
                    "Hal on the lights",
                    server -> over(server).contains(RadioLine.LIGHTS_ON));
            require(
                    !singleplayer
                            .getServer()
                            .computeOnServer(server -> over(server).contains(RadioLine.DRILL)),
                    "both lines should come with no dig made");

            // The same player as one who has not met Hal yet, in the town that is now lit.
            singleplayer.getServer().runOnServer(server -> {
                player(server).stopRiding();
                player(server).setAttached(Radio.STATE, Versioned.of(RadioState.NONE));
                board(server, mole(server).orElseThrow());
            });
            context.waitTicks(RadioTuning.DEFAULT.quietTicks()); // tick-wait: past the quiet the dark town waits for
            drive(context, singleplayer, "the drive line in the lit town", RadioLine.DRIVE);
            context.waitTicks(5); // tick-wait: a line for the town would follow on the next tick
            Set<RadioLine> heard = singleplayer.getServer().computeOnServer(RadioClientTest::over);
            require(
                    heard.equals(Set.of(RadioLine.BOARD, RadioLine.DRIVE)),
                    "a first pod after the lights should hear neither town line, got " + heard);
        }
    }

    /** Holds forward until Hal has {@code line} over. */
    private static void drive(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, String what, RadioLine line) {
        context.getInput().holdKey(options -> options.keyUp);
        await(context, singleplayer, what, server -> over(server).contains(line));
        context.getInput().releaseKey(options -> options.keyUp);
    }

    private static void await(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            String what,
            Predicate<MinecraftServer> met) {
        ClientWait.until(context, what, () -> singleplayer.getServer().computeOnServer(met::test), () -> "not met");
    }

    private static void board(MinecraftServer server, PodEntity pod) {
        if (!player(server).startRiding(pod, true, false)) {
            throw new AssertionError("the player could not board the Mole");
        }
    }

    private static Set<RadioLine> over(MinecraftServer server) {
        return Versioned.readable(player(server), Radio.STATE).orElseThrow().over();
    }

    private static Optional<PodEntity> mole(MinecraftServer server) {
        return HangarData.readable(server)
                .flatMap(data -> data.slotOf(player(server).getUUID()))
                .map(slot -> server.overworld().getEntity(slot.pod()))
                .filter(PodEntity.class::isInstance)
                .map(PodEntity.class::cast);
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static void awaitLine(ClientGameTestContext context, RadioLine line) {
        ClientWait.until(
                context,
                "Hal's " + line + " line",
                client -> TransmissionOverlay.radioShown().equals(Optional.of(line)));
    }
}
