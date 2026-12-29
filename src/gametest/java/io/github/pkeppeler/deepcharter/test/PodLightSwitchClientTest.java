package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.beam.PodBeams;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLights;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.FittedPods;
import io.github.pkeppeler.deepcharter.test.support.LightsButton;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Client GameTest for #2820: the pilot turns the LIGHTS switch of the pod screen with the real cursor. The button says
 * ON or OFF, the beam goes and comes back, the pilot's readout holds LIGHTS OFF while they are off, and a pod with no
 * power says so and takes no press. Every label the button can have fits it at both GUI widths.
 */
public class PodLightSwitchClientTest implements FabricClientGameTest {
    private static final int[] WIDTHS = {427, 320};
    private static final int HEIGHT = 240;
    private static final String OFF_LINE = "hud.deepcharter.pod.lights_off";

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.arrived(context, singleplayer.getServer());
            int id = FittedPods.stage(context, singleplayer, PodRegistry.POD);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                require(
                        player.startRiding(PodScreenLayoutClientTest.pod(player, id), true, false),
                        "the pilot should board");
            });
            ClientWait.until(
                    context,
                    "the pilot in the pod",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity);
            require(context.computeOnClient(client -> reach(client) > 0), "a lit pod should have a beam");
            require(!context.computeOnClient(client -> saysOff(client)), "a lit pod should not say LIGHTS OFF");

            PodScreen screen = FittedPods.openScreen(context, singleplayer, id);
            labelsFit(context, screen);
            expect(context, screen, PodLights.Lamps.ON, true);
            LightsButton.click(context, screen);
            expect(context, screen, PodLights.Lamps.OFF, true);
            require(context.computeOnClient(client -> reach(client) == 0), "the beam should be out");
            require(context.computeOnClient(client -> saysOff(client)), "the readout should say LIGHTS OFF");
            platesFit(context);
            context.takeScreenshot("pod-light-switch-off");

            LightsButton.click(context, screen);
            expect(context, screen, PodLights.Lamps.ON, true);
            require(context.computeOnClient(client -> reach(client) > 0), "the beam should be back");

            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodScreenLayoutClientTest.pod(player, id).setStranded(true);
            });
            expect(context, screen, PodLights.Lamps.NO_POWER, false);
            RealInput.key(context, InputConstants.KEY_ESCAPE, 0);
        }
    }

    private static double reach(Minecraft client) {
        return PodBeams.reach(vehicle(client));
    }

    private static PodEntity vehicle(Minecraft client) {
        if (ClientSession.player(client).getVehicle() instanceof PodEntity pod) {
            return pod;
        }
        throw new AssertionError("the pilot is in no pod");
    }

    private static boolean saysOff(Minecraft client) {
        return PodStatusHud.readout(ClientSession.player(client), vehicle(client)).stream()
                .anyMatch(line -> line.text()
                        .getString()
                        .equals(Component.translatable(OFF_LINE).getString()));
    }

    private static void expect(ClientGameTestContext context, PodScreen screen, PodLights.Lamps state, boolean active) {
        ClientWait.until(
                context,
                "the switch to read " + state,
                client -> LightsButton.of(screen).getMessage().getString().equals(LightsButton.label(state))
                        && LightsButton.of(screen).active == active,
                client -> "it reads " + LightsButton.of(screen).getMessage().getString() + ", active "
                        + LightsButton.of(screen).active);
    }

    private static void labelsFit(ClientGameTestContext context, PodScreen screen) {
        context.runOnClient(client -> {
            for (int width : WIDTHS) {
                screen.resize(width, HEIGHT);
                int room = LightsButton.of(screen).getWidth() - 4;
                for (PodLights.Lamps lamps : PodLights.Lamps.values()) {
                    String label = LightsButton.label(lamps);
                    require(
                            client.font.width(label) <= room,
                            "'" + label + "' is " + client.font.width(label) + " wide, the switch has " + room + " at "
                                    + width);
                }
            }
            screen.resize(WIDTHS[0], HEIGHT);
        });
    }

    /** The cockpit's plate, with the note on it, stays on each GUI. */
    private static void platesFit(ClientGameTestContext context) {
        context.runOnClient(client -> {
            for (int width : WIDTHS) {
                CockpitHud.plate(client, width, HEIGHT)
                        .ifPresent(plate -> require(
                                plate.x() >= 0
                                        && plate.y() >= 0
                                        && plate.x() + plate.width() <= width
                                        && plate.y() + plate.height() <= HEIGHT,
                                "the plate leaves the " + width + " GUI: " + plate));
            }
        });
    }
}
