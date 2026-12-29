package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import io.github.pkeppeler.deepcharter.client.theme.TransmissionLook;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HeardSounds;
import io.github.pkeppeler.deepcharter.test.support.Payloads;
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
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Client GameTest of Hal's radio lines (#2203): what waits for the screen and what is dropped, his cue, and the lines a
 * real pod sets off.
 */
public class RadioClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (var _ = QuietTransmissions.shown();
                TestSingleplayerContext _ = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            aFastStartShowsTheHelloAndNoLateLine(context);
            aFullQueueTakesNoLateLine(context);
            aStepPopupSitsClearOfHal(context);
            aLateLineIsDroppedAndTheHelloIsNot(context);
            halSoundsForHisTransmissions(context);
        }
        try (var _ = QuietTransmissions.shown()) {
            aRealPodSetsOffEachLine(context);
        }
    }

    /** Board, drive and drill at once under a transmission: the hello shows, and the drive line, overtaken, never. */
    private static void aFastStartShowsTheHelloAndNoLateLine(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            TransmissionOverlay.enqueue(transmission("t06"));
            TransmissionOverlay.radio(RadioLine.BOARD);
            TransmissionOverlay.radio(RadioLine.DRIVE);
            TransmissionOverlay.radio(RadioLine.DRILL);
        });
        ClientWait.until(
                context,
                "the transmission on screen",
                client -> TransmissionOverlay.transmission().isPresent());
        dismissAndExpect(context, RadioLine.BOARD);
        dismissAndExpect(context, RadioLine.DRILL);
        dismissAndExpectNothing(context);
    }

    /** With two lines ahead of it, a late line is dropped as it arrives. */
    private static void aFullQueueTakesNoLateLine(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            TransmissionOverlay.enqueue(transmission("t06"));
            TransmissionOverlay.radio(RadioLine.BOARD);
            TransmissionOverlay.radio(RadioLine.DRIVE);
            TransmissionOverlay.radio(RadioLine.FLY);
        });
        ClientWait.until(
                context,
                "the transmission on screen",
                client -> TransmissionOverlay.transmission().isPresent());
        dismissAndExpect(context, RadioLine.BOARD);
        dismissAndExpect(context, RadioLine.DRIVE);
        dismissAndExpectNothing(context);
    }

    private static void aLateLineIsDroppedAndTheHelloIsNot(ClientGameTestContext context) {
        int wait = context.computeOnClient(client -> TransmissionLook.current().radioWaitTicks());
        context.setScreen(() -> new ChatScreen("", false));
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            TransmissionOverlay.radio(RadioLine.BOARD);
            TransmissionOverlay.radio(RadioLine.FLY);
            TransmissionOverlay.radio(RadioLine.DARK_TOWN);
            TransmissionOverlay.radio(RadioLine.LIGHTS_ON);
        });
        context.waitTicks(wait + 5); // tick-wait: the line's time behind an open screen is a fixed number of ticks
        context.setScreen(() -> null);
        expectNext(context, RadioLine.BOARD);
        // The lights overtook the dark town, and the climb's moment passed behind the screen.
        dismissAndExpect(context, RadioLine.LIGHTS_ON);
        dismissAndExpectNothing(context);
    }

    /** The very next thing on screen must be {@code line}: a wait for it alone would sit out one that should not. */
    private static void expectNext(ClientGameTestContext context, RadioLine line) {
        ClientWait.until(context, "something on screen", client -> TransmissionOverlay.active());
        Optional<RadioLine> shown = context.computeOnClient(client -> TransmissionOverlay.radioShown());
        require(shown.equals(Optional.of(line)), "expected Hal's " + line + " line next, got " + shown);
    }

    private static void dismissAndExpect(ClientGameTestContext context, RadioLine line) {
        context.runOnClient(client -> TransmissionOverlay.dismiss());
        expectNext(context, line);
    }

    private static void dismissAndExpectNothing(ClientGameTestContext context) {
        context.runOnClient(client -> TransmissionOverlay.dismiss());
        context.waitTicks(5); // tick-wait: a line still waiting would start on the next tick
        require(!context.computeOnClient(client -> TransmissionOverlay.active()), "nothing should follow");
    }

    /** A step popup does not wait for a line of Hal's: it comes at once, placed clear of his panel. */
    private static void aStepPopupSitsClearOfHal(ClientGameTestContext context) {
        StepToast slip = context.computeOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
            StepToast made = StepToast.of(Component.literal("Sell your ore at the processor."));
            TransmissionOverlay.radio(RadioLine.BOARD);
            client.gui.toastManager().addToast(made);
            return made;
        });
        ClientWait.until(
                context,
                "the popup placed beside Hal's panel",
                client -> TransmissionOverlay.radioShown().isPresent()
                        && slip.placement().isPresent());
        boolean clear = context.computeOnClient(client -> {
            HudKeepClear.Rect panel = TransmissionHud.panel(
                            client,
                            client.getWindow().getGuiScaledWidth(),
                            client.getWindow().getGuiScaledHeight())
                    .orElseThrow();
            HudKeepClear.Rect at = slip.placement().orElseThrow();
            return at.right() <= panel.x()
                    || panel.right() <= at.x()
                    || at.bottom() <= panel.y()
                    || panel.bottom() <= at.y();
        });
        require(clear, "the step popup should not cover Hal's panel");
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
    }

    /** T08, T13 and T16 are Hal's: each comes with his radio's cue. */
    private static void halSoundsForHisTransmissions(ClientGameTestContext context) {
        for (String name : new String[] {"t08", "t13", "t16"}) {
            try (HeardSounds heard = HeardSounds.listen(context, HeardSounds.ofMod("radio."))) {
                context.runOnClient(client -> TransmissionOverlay.enqueue(transmission(name)));
                ClientWait.until(
                        context,
                        name + " on screen",
                        client -> TransmissionOverlay.transmission().isPresent());
                require(heard.started().size() == 1, name + " should play Hal's cue, heard " + heard.started());
                context.runOnClient(client -> TransmissionOverlay.dismiss());
            }
        }
    }

    private static TransmissionPayload transmission(String name) {
        return Payloads.transmission(
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, name), "Radio Crew", "Radio Director");
    }

    /**
     * In one world, with the Mole: boarding it in the dark town sends the hello to the screen, driving earns the drive
     * line and the town, the fuse the lights with no dig. Drilling ore earns its lines, and only a climb out of a deep
     * bore the climb's. A player new to Hal in the lit town hears nothing of the town.
     */
    private static void aRealPodSetsOffEachLine(ClientGameTestContext context) {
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
                // arrived-ok: the pod moves within chunks the player at the dig yard already holds
                pod.teleportTo(yard.getX(), yard.getY(), yard.getZ());
                board(server, pod);
            });
            awaitLine(context, RadioLine.BOARD);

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

            digsOreAndClimbsOut(context, singleplayer, yard);

            // The same player as one who has not met Hal yet, in the town that is now lit.
            singleplayer.getServer().runOnServer(server -> {
                PodEntity pod = mole(server).orElseThrow();
                player(server).stopRiding();
                pod.teleportTo(yard.getX() + 8, yard.getY(), yard.getZ() + 8);
                player(server).setAttached(Radio.STATE, Versioned.of(RadioState.NONE));
                board(server, pod);
            });
            drive(context, singleplayer, "the drive line in the lit town", RadioLine.DRIVE);
            context.waitTicks(5); // tick-wait: a line for the town would follow on the next tick
            Set<RadioLine> heard = singleplayer.getServer().computeOnServer(RadioClientTest::over);
            require(
                    heard.equals(Set.of(RadioLine.BOARD, RadioLine.DRIVE)),
                    "a first pod after the lights should hear neither town line, got " + heard);
        }
    }

    private static void digsOreAndClimbsOut(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos yard) {
        BlockPos bore = yard.offset(12, 0, -6);
        singleplayer.getServer().runOnServer(server -> {
            BlockPos.betweenClosed(bore.offset(-2, -2, -2), bore.offset(2, -1, 2))
                    .forEach(pos -> server.overworld()
                            .setBlockAndUpdate(
                                    pos, OreRegistry.block(OreType.IRONIUM).defaultBlockState()));
            // arrived-ok: the pod moves within chunks the player at the dig yard already holds
            mole(server).orElseThrow().teleportTo(bore.getX(), bore.getY(), bore.getZ());
        });
        context.getInput().holdKey(options -> options.keySprint);
        await(context, singleplayer, "ore in the hold", server -> over(server).contains(RadioLine.FIRST_ORE));
        context.getInput().releaseKey(options -> options.keySprint);

        // arrived-ok: the pod moves within chunks the player at the dig yard already holds
        // A hop on flat ground rises well past the climb, from no depth: it is no way out.
        singleplayer
                .getServer()
                .runOnServer(server -> mole(server).orElseThrow().teleportTo(yard.getX(), yard.getY(), yard.getZ()));
        context.waitTicks(20); // tick-wait: the pod settles
        climb(context, singleplayer, yard.getY() + RadioTuning.DEFAULT.climbBlocks() + 2);
        require(
                !singleplayer.getServer().computeOnServer(server -> over(server).contains(RadioLine.FLY)),
                "a hop on flat ground should not count as the way out");

        BlockPos floor = bore.below(20);
        singleplayer.getServer().runOnServer(server -> {
            BlockPos.betweenClosed(floor.offset(-1, 0, -1), bore.offset(1, -1, 1))
                    .forEach(pos -> server.overworld().setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()));
            // arrived-ok: the pod moves within chunks the player at the dig yard already holds
            mole(server).orElseThrow().teleportTo(floor.getX(), floor.getY(), floor.getZ());
        });
        context.waitTicks(20); // tick-wait: the pod settles
        context.getInput().holdKey(options -> options.keyJump);
        await(context, singleplayer, "the climb out", server -> over(server).contains(RadioLine.FLY));
        context.getInput().releaseKey(options -> options.keyJump);
        require(
                singleplayer
                        .getServer()
                        .computeOnServer(server ->
                                mole(server).orElseThrow().getY() >= floor.getY() + RadioTuning.DEFAULT.climbBlocks()),
                "the climb line should wait for a climb");
    }

    private static void climb(ClientGameTestContext context, TestSingleplayerContext singleplayer, double to) {
        context.getInput().holdKey(options -> options.keyJump);
        await(
                context,
                singleplayer,
                "the pod up in the air",
                server -> mole(server).orElseThrow().getY() >= to);
        context.getInput().releaseKey(options -> options.keyJump);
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
