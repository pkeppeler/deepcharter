package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminal;
import io.github.pkeppeler.deepcharter.client.sound.VoiceDuck;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundTuning;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HeardSounds;
import io.github.pkeppeler.deepcharter.test.support.QuietTransmissions;
import io.github.pkeppeler.deepcharter.test.support.TerminalPanelScene;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.transmission.RadioLine;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import java.util.Objects;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.resources.sounds.BiomeAmbientSoundsHandler;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;

/**
 * Client GameTest for #2304: a layer's drone falls under a radio line or a terminal's hum and comes back after it,
 * a muted one ducks nothing, and a mute, a screen, a change of dimension or a death releases the duck.
 */
public class DroneDuckClientTest implements FabricClientGameTest {
    private static final float DUCK_TOLERANCE = 0.02f;
    private static final float FULL = 0.99f;
    /** Long enough for a duck that had started to show: several times its fall. */
    private static final int QUIET_TICKS = 4 * SoundTuning.DEFAULT.voiceDuckFallTicks();

    private static final RandomSource RANDOM = RandomSource.create();

    private static final Identifier SENT = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t08");

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (HeardSounds heard = HeardSounds.listen(context, sound -> true);
                TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            // Creative: the test stands the player inside a layer's rock, which would bury them and silence the drone.
            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            server.getPlayerList().getPlayers().getFirst().setGameMode(GameType.CREATIVE));
            enter(context, singleplayer, heard);
            awaitDrone(context, heard, "the drone at full", 1f);

            radio(context, heard);

            // A terminal's hum: ducked while its screen is open, back once it closes.
            // The layers are depth bands of the overworld, so a terminal stands beside the player down here.
            BlockPos terminal = singleplayer.getServer().computeOnServer(TerminalPanelScene::setUpContract);
            ClientWait.until(
                    context,
                    "the terminal on the client",
                    client -> Objects.requireNonNull(client.level)
                            .getBlockState(terminal)
                            .is(ContractTerminal.TYPE.block()));
            context.runOnClient(client -> {
                client.options.getSoundSourceOptionInstance(SoundSource.MUSIC).set(0.0);
                ClientPlayNetworking.send(new TerminalOpenPayload(terminal));
            });
            ClientWait.until(context, "the terminal's screen open", client -> client.gui.screen() != null);
            context.waitTicks(QUIET_TICKS); // tick-wait: an absence has nothing to await, so it is given time to fail
            context.runOnClient(client -> {
                require(drone(client, heard) >= FULL, "a muted hum ducked the drone to " + drone(client, heard));
                client.options.getSoundSourceOptionInstance(SoundSource.MUSIC).set(1.0);
            });
            awaitDrone(context, heard, "the drone ducked under the hum", SoundTuning.DEFAULT.voiceDuck());
            context.setScreen(() -> null);
            awaitDrone(context, heard, "the drone back after the terminal", 1f);

            releases(context, heard);
            changeOfDimension(context, singleplayer, heard);
            death(context, singleplayer);
        }
    }

    /** A radio line ducks the drone, smoothly and until it leaves the screen; a muted one does not. */
    private static void radio(ClientGameTestContext context, HeardSounds heard) {
        float[] between = {0, 0};
        try (var _ = QuietTransmissions.shown()) {
            context.runOnClient(client -> TransmissionOverlay.radio(RadioLine.DRIVE));
            ClientWait.until(
                    context,
                    "the drone ducked under the radio line",
                    client -> {
                        sample(client, heard, between, 0);
                        return near(drone(client, heard), SoundTuning.DEFAULT.voiceDuck());
                    },
                    client -> "drone " + drone(client, heard));
            require(between[0] > 0, "the drone was cut, not faded, under the radio line");
            ClientWait.until(
                    context,
                    "the line gone and the drone back",
                    client -> {
                        sample(client, heard, between, 1);
                        return !TransmissionOverlay.active() && drone(client, heard) >= FULL;
                    },
                    client -> "drone " + drone(client, heard));
            require(between[1] > 0, "the drone jumped back, it did not rise");

            context.runOnClient(client -> {
                client.options.getSoundSourceOptionInstance(SoundSource.UI).set(0.0);
                TransmissionOverlay.radio(RadioLine.DRIVE);
            });
            ClientWait.until(context, "the muted line on screen", client -> TransmissionOverlay.active());
            context.waitTicks(QUIET_TICKS); // tick-wait: an absence has nothing to await, so it is given time to fail
            context.runOnClient(client -> {
                require(drone(client, heard) >= FULL, "a muted radio ducked the drone to " + drone(client, heard));
                client.options.getSoundSourceOptionInstance(SoundSource.UI).set(1.0);
            });
        }
    }

    /** Muting the voice or opening a screen in the middle of a transmission releases its duck, and undoing it takes it back. */
    private static void releases(ClientGameTestContext context, HeardSounds heard) {
        float ducked = SoundTuning.DEFAULT.voiceDuck();
        try (var _ = QuietTransmissions.shown()) {
            send(context);
            awaitDrone(context, heard, "the drone ducked before the slider", ducked);
            context.runOnClient(client ->
                    client.options.getSoundSourceOptionInstance(SoundSource.UI).set(0.0));
            awaitDrone(context, heard, "the drone back once the voice is muted", 1f);
            requireOnScreen(context, "muted");
            context.runOnClient(client ->
                    client.options.getSoundSourceOptionInstance(SoundSource.UI).set(1.0));
            awaitDrone(context, heard, "the drone ducked again", ducked);
            context.setScreen(() -> new ChatScreen("", false));
            awaitDrone(context, heard, "the drone back under a screen", 1f);
            requireOnScreen(context, "behind a screen");
            context.setScreen(() -> null);
            awaitDrone(context, heard, "the drone ducked once the screen closes", ducked);
            context.runOnClient(client -> TransmissionOverlay.reset());
            awaitDrone(context, heard, "the drone back with the screen clear", 1f);
        }
    }

    /** A death ends the duck, though the transmission that asked for it has not finished. */
    private static void death(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        try (var _ = QuietTransmissions.shown()) {
            context.runOnClient(client -> TransmissionOverlay.reset());
            send(context);
            ClientWait.until(context, "the duck all the way in", client -> VoiceDuck.level() >= 1f);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.kill(player.level());
            });
            ClientWait.until(context, "the duck gone at death", client -> VoiceDuck.level() == 0f);
            context.runOnClient(client -> require(
                    Objects.requireNonNull(client.player).isDeadOrDying() && TransmissionOverlay.active(),
                    "the duck was checked without a death during the transmission"));
        }
    }

    /** Puts a long transmission on the clear screen. */
    private static void send(ClientGameTestContext context) {
        context.runOnClient(client ->
                TransmissionOverlay.enqueue(new TransmissionPayload(SENT, "Duck Test Charter", "the Director", 0)));
    }

    private static void requireOnScreen(ClientGameTestContext context, String when) {
        context.runOnClient(client -> require(
                TransmissionOverlay.transmission()
                        .filter(shown -> shown.id().equals(SENT))
                        .isPresent(),
                "the transmission left the screen before the drone was checked " + when));
    }

    /** A change of dimension ends the duck, though the transmission that asked for it is still on screen. */
    private static void changeOfDimension(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, HeardSounds heard) {
        try (var _ = QuietTransmissions.shown()) {
            send(context);
            awaitDrone(context, heard, "the drone ducked before the crossing", SoundTuning.DEFAULT.voiceDuck());
            // fixed-pos: nothing is staged in the Nether, the test only has to be in another dimension
            singleplayer
                    .getServer()
                    .runOnServer(server -> server.getPlayerList()
                            .getPlayers()
                            .getFirst()
                            .teleportTo(
                                    Objects.requireNonNull(server.getLevel(Level.NETHER), "<every world has a Nether>"),
                                    0.5,
                                    100,
                                    0.5,
                                    Set.of(),
                                    0,
                                    0,
                                    true));
            ClientWait.until(
                    context,
                    "the duck gone in the Nether",
                    client -> client.level != null
                            && client.level.dimension() == Level.NETHER
                            && client.gui.screen() == null
                            && VoiceDuck.level() == 0f);
            requireOnScreen(context, "in the Nether");
        }
    }

    /** Puts the player into layer 1 and waits for its drone. */
    private static void enter(ClientGameTestContext context, TestSingleplayerContext singleplayer, HeardSounds heard) {
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .teleportTo(
                                TestLayers.level(server, 1),
                                0.5,
                                TestLayers.worldY(1, 100),
                                0.5,
                                Set.of(),
                                0,
                                0,
                                true));
        Identifier loop = DeepSound.AMBIENT_LAYER_1_LOOP.event().location();
        ClientWait.until(
                context,
                "layer 1's drone playing",
                client -> !heard.playing(client, s -> s.getIdentifier().equals(loop))
                        .isEmpty());
    }

    private static void awaitDrone(ClientGameTestContext context, HeardSounds heard, String what, float share) {
        ClientWait.until(
                context,
                what,
                client -> share >= 1f ? drone(client, heard) >= FULL : near(drone(client, heard), share),
                client -> "drone " + drone(client, heard));
    }

    /** Keeps a level strictly between ducked and full, if the drone is at one. */
    private static void sample(Minecraft client, HeardSounds heard, float[] between, int slot) {
        float drone = drone(client, heard);
        if (drone > SoundTuning.DEFAULT.voiceDuck() + DUCK_TOLERANCE && drone < FULL) {
            between[slot] = drone;
        }
    }

    private static boolean near(float drone, float share) {
        return Math.abs(drone - share) <= DUCK_TOLERANCE;
    }

    /** The level of the loudest playing drone, its fade times its duck, without the sounds.json volume; 0 when none. */
    private static float drone(Minecraft client, HeardSounds heard) {
        return (float) heard.playing(client, s -> s instanceof BiomeAmbientSoundsHandler.LoopSoundInstance).stream()
                .mapToDouble(DroneDuckClientTest::level)
                .max()
                .orElse(0);
    }

    private static float level(SoundInstance sound) {
        return sound.getVolume()
                / Objects.requireNonNull(sound.getSound(), "<resolved before the engine plays it>")
                        .getVolume()
                        .sample(RANDOM);
    }
}
