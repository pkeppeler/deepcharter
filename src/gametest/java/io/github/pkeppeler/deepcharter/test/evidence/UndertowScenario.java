package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.undertow.Undertow;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns.Does;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.UndertowScene;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "undertow" (#922): one pilot in the real Basin, from the seat, by the game's own light. The deep
 * water stirs, the silt begins to stream one way, the pod is drawn after it, the coils close, and the drill key cuts
 * them. Set up by hand: the pod and its parts, and the waking, which a hand on the Lymphium does.
 */
public class UndertowScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 4;
    private static final int LONGEST_TICKS = 900;
    private static final int LIGHT_RADIUS = 16;

    @Override
    protected String name() {
        return "undertow";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext game = context.worldBuilder().create()) {
            awaitWorld(context);
            Vec3 place = game.getServer()
                    .computeOnServer(server -> UndertowScene.place(TestLayers.level(server, Undertow.LAYER)));
            game.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setPermanentlyInvulnerable(true);
                player.teleportTo(
                        TestLayers.level(server, Undertow.LAYER),
                        place.x,
                        place.y,
                        place.z + 4,
                        Set.of(),
                        180f,
                        0f,
                        true);
            });
            ClientWait.arrived(context, game.getServer());
            ClientWait.lightSettled(
                    context, game.getServer(), Undertow.LAYER, (int) place.x, (int) place.z, LIGHT_RADIUS);
            game.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                ServerLevel level = TestLayers.level(server, Undertow.LAYER);
                player.setGameMode(GameType.SURVIVAL);
                UndertowScene.pod(
                        level,
                        PodRegistry.PROSPECTOR,
                        place,
                        Map.of(
                                ComponentTrack.HULL,
                                3,
                                ComponentTrack.LIGHTS,
                                3,
                                ComponentTrack.SCANNER,
                                3,
                                ComponentTrack.CONSOLE,
                                3),
                        player);
            });
            ClientWait.until(
                    context,
                    "the client aboard",
                    client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
            PodChase.setAutomatic(true);
            try {
                context.runOnClient(client -> {
                    ObjectiveHud.toggle();
                    client.gui.toastManager().clear();
                });
                context.waitTicks(100); // tick-wait: the join lines fade
                context.runOnClient(client -> client.gui.hud.getChat().clearMessages(true));
                game.getServer()
                        .runOnServer(server ->
                                Undertow.wake(TestLayers.level(server, Undertow.LAYER), BlockPos.containing(place)));
                film(context, 60);
                screenshot(context, "undertow-1-it-stirs");
                until(context, Does.DRIFTS, false);
                film(context, 30);
                screenshot(context, "undertow-2-the-silt-goes");
                until(context, Does.PULLS, true);
                film(context, 30);
                screenshot(context, "undertow-3-the-pull");
                until(context, Does.COILS, true);
                film(context, 12);
                screenshot(context, "undertow-4-it-coils");
                film(context, 60);
                screenshot(context, "undertow-5-it-crushes");
                context.getInput().holdKey(options -> options.keySprint);
                until(context, Does.NOTHING, true);
                context.getInput().releaseKey(options -> options.keySprint);
                film(context, 8);
                screenshot(context, "undertow-6-cut-free");
                film(context, 40);
            } finally {
                PodChase.setAutomatic(false);
            }
        }
    }

    private void film(ClientGameTestContext context, int ticks) {
        for (int tick = 0; tick < ticks; tick += TICKS_PER_FRAME) {
            // The founding's transmissions would cover the view.
            context.runOnClient(client -> TransmissionOverlay.reset());
            context.waitTicks(TICKS_PER_FRAME); // tick-wait: the recording's pace
            frame(context);
        }
    }

    /** Waits until it {@code does} that to the client's pod, filming the wait or not. */
    private void until(ClientGameTestContext context, Does does, boolean filmed) {
        for (int tick = 0; tick < LONGEST_TICKS; tick += TICKS_PER_FRAME) {
            boolean there = context.computeOnClient(client -> client.player != null
                    && client.player.getVehicle() instanceof PodEntity pod
                    && UndertowSigns.of(pod).does() == does);
            if (there) {
                return;
            }
            if (filmed) {
                film(context, TICKS_PER_FRAME);
            } else {
                context.waitTicks(TICKS_PER_FRAME); // tick-wait: nothing happens to the pod yet
            }
        }
        throw new AssertionError("waited " + LONGEST_TICKS + " ticks in vain for " + does);
    }
}
