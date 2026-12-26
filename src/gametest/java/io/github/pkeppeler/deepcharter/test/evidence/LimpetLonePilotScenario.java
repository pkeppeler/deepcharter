package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.Limpet;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.LauncherScene;
import io.github.pkeppeler.deepcharter.test.support.LimpetScene;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Evidence scenario "limpet-lone-pilot" (#921): one player alone in a Prospector, at the foot of a flooded bore as wide
 * as the pod, in the shipped chase view and with real keys, rids the hull of limpets twice: the sprint keys race the
 * engine until it is too hot for one; then they get out onto the roof, pull the next off by hand and get back in.
 */
public class LimpetLonePilotScenario extends EvidenceScenario {
    private static final int CHAT_FADE_TICKS = 220;
    private static final int MOST_TICKS = 400;

    @Override
    protected String name() {
        return "limpet-lone-pilot";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            singleplayer.getServer().runOnServer(server -> {
                LimpetScene.build(LimpetScene.level(server));
                LimpetScene.bore(LimpetScene.level(server));
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setPermanentlyInvulnerable(true);
                player.teleportTo(
                        LimpetScene.level(server),
                        LimpetScene.X + 0.5,
                        LimpetScene.FLOOR_Y + LimpetScene.BORE_ROWS,
                        LimpetScene.Z + 0.5,
                        Set.of(),
                        0f,
                        0f,
                        true);
            });
            ClientWait.lightSettled(
                    context,
                    singleplayer.getServer(),
                    LimpetScene.LAYER,
                    LimpetScene.X,
                    LimpetScene.Z,
                    LimpetScene.HALF);
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer
                    .getServer()
                    .runOnServer(server -> LimpetScene.pod(
                            LimpetScene.level(server),
                            PodRegistry.PROSPECTOR,
                            Map.of(ComponentTrack.HULL, 3, ComponentTrack.LIGHTS, 3, ComponentTrack.RADIATOR, 2),
                            server.getPlayerList().getPlayers().getFirst()));
            ClientWait.until(
                    context,
                    "the client aboard",
                    client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
            PodChase.setAutomatic(true);
            try {
                context.runOnClient(client -> ObjectiveHud.toggle());
                context.waitTicks(CHAT_FADE_TICKS); // tick-wait: the join lines fade from chat before the clip
                context.runOnClient(client -> {
                    TransmissionOverlay.reset();
                    client.gui.toastManager().clear();
                    ClientSession.player(client).setXRot(50f);
                });
                hot(context, singleplayer);
                byHand(context, singleplayer);
            } finally {
                PodChase.setAutomatic(false);
            }
        }
    }

    private void hot(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        settle(context, singleplayer);
        framesWithinTicks(context, 40, 1);
        screenshot(context, "limpet-alone-in-a-bore");
        context.getInput().holdKey(options -> options.keySprint);
        context.getInput().holdKey(options -> options.keyUp);
        try {
            framesWithinTicks(context, 60, 1);
            screenshot(context, "limpet-alone-hull-heating");
            untilClean(context);
            framesWithinTicks(context, 20, 1);
            screenshot(context, "limpet-alone-hot-hull-off");
        } finally {
            context.getInput().releaseKey(options -> options.keyUp);
            context.getInput().releaseKey(options -> options.keySprint);
        }
        framesWithinTicks(context, 30, 1);
    }

    private void byHand(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        settle(context, singleplayer);
        framesWithinTicks(context, 30, 1);
        PodChase.setAutomatic(false);
        context.getInput().holdKeyFor(options -> options.keyShift, 2);
        ClientWait.until(context, "the pilot out", client -> client.player != null && !client.player.isPassenger());
        context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        framesWithinTicks(context, 10, 1);
        context.runOnClient(client -> {
            LocalPlayer player = ClientSession.player(client);
            Limpet limpet = player
                    .level()
                    .getEntitiesOfClass(Limpet.class, player.getBoundingBox().inflate(4))
                    .stream()
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("no limpet near the pilot"));
            float[] look = LauncherScene.look(
                    player.getEyePosition(), limpet.getBoundingBox().getCenter());
            player.setYRot(look[0]);
            player.setXRot(look[1]);
        });
        framesWithinTicks(context, 15, 1);
        screenshot(context, "limpet-alone-out-on-the-roof");
        context.getInput().pressKey(options -> options.keyAttack);
        framesWithinTicks(context, 25, 1);
        context.runOnClient(client -> ClientSession.player(client).setXRot(85f));
        framesWithinTicks(context, 5, 1);
        context.getInput().pressKey(options -> options.keyUse);
        ClientWait.until(
                context,
                "the pilot back in and the hull clear",
                LimpetLonePilotScenario::clean,
                client -> "the crosshair is on " + client.hitResult);
        framesWithinTicks(context, 20, 1);
        screenshot(context, "limpet-alone-back-in");
    }

    private static void settle(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod =
                    TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
            PodLimpets.settle(pod, HullSpot.TOP);
        });
        ClientWait.until(context, "the limpet on the client", client -> !clean(client));
    }

    /** Records until the hull is clear. */
    private void untilClean(ClientGameTestContext context) {
        for (int ticks = 0; ticks < MOST_TICKS; ticks += 5) {
            if (context.computeOnClient(LimpetLonePilotScenario::clean)) {
                return;
            }
            framesWithinTicks(context, 5, 1);
        }
        throw new AssertionError("the limpet is still on the hull after " + MOST_TICKS + " ticks");
    }

    private static boolean clean(Minecraft client) {
        return client.player != null
                && client.player.getVehicle() instanceof PodEntity pod
                && PodLimpets.of(pod).grips().isEmpty();
    }
}
