package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.LimpetScene;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "limpet-lone-pilot" (#921): one player alone in a Prospector with a tier 2 radiator, in the shipped
 * chase view and with real keys, rids the hull of limpets twice: a sprint round the cavern until it is too hot for
 * them, then a climb out of the water until they let go.
 */
public class LimpetLonePilotScenario extends EvidenceScenario {
    /** Rows of water on the floor; air over them. */
    private static final int WATER = 6;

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
                LimpetScene.drain(LimpetScene.level(server), WATER);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setPermanentlyInvulnerable(true);
                player.teleportTo(
                        LimpetScene.level(server),
                        LimpetScene.X + 0.5,
                        LimpetScene.FLOOR_Y,
                        LimpetScene.Z - 6.5,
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
                context.waitTicks(CHAT_FADE_TICKS); // tick-wait: the join lines fade from chat before the clip
                context.runOnClient(client -> {
                    TransmissionOverlay.reset();
                    client.gui.toastManager().clear();
                });
                hot(context, singleplayer);
                dry(context, singleplayer);
            } finally {
                PodChase.setAutomatic(false);
            }
        }
    }

    private void hot(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        settle(context, singleplayer, HullSpot.BACK);
        framesWithinTicks(context, 40, 1);
        screenshot(context, "limpet-alone-knocks");
        context.getInput().holdKey(options -> options.keySprint);
        context.getInput().holdKey(options -> options.keyUp);
        context.getInput().holdKey(options -> options.keyLeft);
        try {
            framesWithinTicks(context, 60, 1);
            screenshot(context, "limpet-alone-hull-heating");
            untilClean(context);
            framesWithinTicks(context, 20, 1);
            screenshot(context, "limpet-alone-hot-hull-off");
        } finally {
            context.getInput().releaseKey(options -> options.keyLeft);
            context.getInput().releaseKey(options -> options.keyUp);
            context.getInput().releaseKey(options -> options.keySprint);
        }
        framesWithinTicks(context, 30, 1);
    }

    private void dry(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        // Out from under the ledge the sprint may have ended at.
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod =
                    TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
            pod.setPos(LimpetScene.X, LimpetScene.FLOOR_Y, LimpetScene.Z);
            pod.setDeltaMovement(Vec3.ZERO);
        });
        context.waitTicks(20); // tick-wait: the camera catches up with the pod
        settle(context, singleplayer, HullSpot.BACK);
        framesWithinTicks(context, 30, 1);
        context.getInput().holdKey(options -> options.keyJump);
        try {
            untilClean(context);
            screenshot(context, "limpet-alone-out-of-the-water");
            framesWithinTicks(context, 30, 1);
        } finally {
            context.getInput().releaseKey(options -> options.keyJump);
        }
    }

    private static void settle(ClientGameTestContext context, TestSingleplayerContext singleplayer, HullSpot spot) {
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod =
                    TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
            PodLimpets.settle(pod, spot);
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
