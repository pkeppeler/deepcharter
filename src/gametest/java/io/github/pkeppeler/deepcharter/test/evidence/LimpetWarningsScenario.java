package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLimpetTuning;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitLimpet;
import io.github.pkeppeler.deepcharter.suit.SuitLimpetTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.LimpetScene;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.server.level.ServerPlayer;

/**
 * Evidence scenario "limpet-warnings" (#921): the stills of what a lone pilot reads as a limpet is left on, from the
 * first line and its chat line at the narrowest GUI to the water that eats the hull, on the Prospector whose seals the
 * depth takes whole; then one on their own suit in first person, before and after it cracks the seal.
 */
public class LimpetWarningsScenario extends EvidenceScenario {
    private static final int CHAT_FADE_TICKS = 220;
    private static final int SETTLE_TICKS = 24;

    @Override
    protected String name() {
        return "limpet-warnings";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            singleplayer.getServer().runOnServer(server -> {
                LimpetScene.build(LimpetScene.level(server));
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
                            Map.of(ComponentTrack.HULL, 3, ComponentTrack.LIGHTS, 3),
                            server.getPlayerList().getPlayers().getFirst()));
            ClientWait.until(
                    context,
                    "the client aboard",
                    client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
            PodChase.setAutomatic(true);
            try {
                context.runOnClient(client -> ObjectiveHud.toggle());
                context.waitTicks(CHAT_FADE_TICKS); // tick-wait: the join lines fade from chat before the stills
                context.runOnClient(client -> {
                    TransmissionOverlay.reset();
                    client.gui.toastManager().clear();
                });
                onTheHull(context, singleplayer);
            } finally {
                PodChase.setAutomatic(false);
            }
            onTheSuit(context, singleplayer);
        }
    }

    private void onTheHull(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        onPod(singleplayer, pod -> PodLimpets.settle(pod, HullSpot.BACK));
        context.waitTicks(SETTLE_TICKS); // tick-wait: the line, the chat and the body reach the client
        frame(context);
        screenshot(context, "limpet-warning-first");
        context.getInput().resizeWindow(640, 480);
        try {
            context.waitTicks(3); // tick-wait: the GUI takes the new window size on the next frame
            resizedStill(context, "limpet-warning-first-320x240");
        } finally {
            context.getInput().resizeWindow(854, 480);
            context.waitTicks(2); // tick-wait: the GUI takes the window's size on the next frame
        }
        context.runOnClient(client -> client.gui.hud.getChat().clearMessages(true));
        int crack = PodLimpetTuning.DEFAULT.crackSeconds();
        PodLimpets.Grip old = new PodLimpets.Grip(HullSpot.BACK, crack + 1, crack);
        PodLimpets.Grip fresh = new PodLimpets.Grip(HullSpot.LEFT, 4, crack);
        int press = PodLimpetTuning.DEFAULT.pressSeconds();
        set(context, singleplayer, new PodLimpets.State(List.of(old), 0, 0, 2), "limpet-warning-cab-leaks");
        set(context, singleplayer, new PodLimpets.State(List.of(old, fresh), 0, 0, 1), "limpet-warning-next-crack");
        set(
                context,
                singleplayer,
                new PodLimpets.State(List.of(old, fresh), 0, 0, press - 1),
                "limpet-warning-hull-eaten");
        // The pod bores on with one on its side: the rock shuts it in, and the way off changes.
        singleplayer.getServer().runOnServer(server -> LimpetScene.bore(LimpetScene.level(server)));
        set(context, singleplayer, new PodLimpets.State(List.of(fresh), 0, 0, 0), "limpet-warning-shut-in");
        singleplayer.getServer().runOnServer(server -> LimpetScene.build(LimpetScene.level(server)));
        set(context, singleplayer, new PodLimpets.State(List.of(old), 0, 0, 2), "limpet-warning-last-one");
        onPod(singleplayer, pod -> PodLimpets.pry(pod, HullSpot.BACK));
        context.waitTicks(SETTLE_TICKS / 2); // tick-wait: the last line shows
        screenshot(context, "limpet-warning-seals-hold-again");
    }

    private void set(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodLimpets.State state, String name) {
        onPod(singleplayer, pod -> pod.setAttached(PodLimpets.STATE, Versioned.of(state)));
        context.waitTicks(SETTLE_TICKS); // tick-wait: a second of it, and its bodies
        frame(context);
        screenshot(context, name);
    }

    private void onTheSuit(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.stopRiding();
            // arrived-ok: a few blocks inside the room the client already holds
            player.teleportTo(
                    LimpetScene.level(server),
                    LimpetScene.X + 0.5,
                    LimpetScene.FLOOR_Y,
                    LimpetScene.Z + 6.5,
                    Set.of(),
                    180f,
                    55f,
                    true);
            SuitLimpet.settle(player);
        });
        context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        context.waitTicks(SETTLE_TICKS); // tick-wait: the body comes to the chest
        frame(context);
        screenshot(context, "limpet-on-your-own-suit");
        // tick-wait: it works at the seal
        context.waitTicks(SuitLimpetTuning.DEFAULT.crackSeconds() * 20);
        frame(context);
        screenshot(context, "limpet-suit-cracked");
        context.getInput().pressKey(options -> options.keyAttack);
        context.waitTicks(SETTLE_TICKS / 3); // tick-wait: the pull answers
        screenshot(context, "limpet-suit-gives");
    }

    private static void onPod(TestSingleplayerContext singleplayer, Consumer<PodEntity> action) {
        singleplayer
                .getServer()
                .runOnServer(server -> action.accept(
                        TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class)));
    }
}
