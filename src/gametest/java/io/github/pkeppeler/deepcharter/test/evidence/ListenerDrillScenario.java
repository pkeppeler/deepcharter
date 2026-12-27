package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.listener.Listener;
import io.github.pkeppeler.deepcharter.creature.listener.Listener.Phase;
import io.github.pkeppeler.deepcharter.creature.listener.Listeners;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ListenerScene;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "listener-drill" (#928): one player alone drills a geode's crystal floor with the real key. A
 * cluster across the room lifts itself, walks over, and cuts the hull; the pilot lets go of the key and it stands
 * still where it is; and after ten seconds it goes. Then the same with a damped head: it never hears.
 */
public class ListenerDrillScenario extends EvidenceScenario {
    private static final int CHAT_FADE_TICKS = 220;
    private static final Vec3 STAND = ListenerScene.at(-8, 0, 5);

    private int id;

    @Override
    protected String name() {
        return "listener-drill";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getServer().runOnServer(server -> {
                ListenerScene.build(ListenerScene.level(server));
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setPermanentlyInvulnerable(true);
                Vec3 at = ListenerScene.at(0, 0, -5);
                player.teleportTo(ListenerScene.level(server), at.x, at.y, at.z, Set.of(), 0f, 0f, true);
            });
            ClientWait.lightSettled(
                    context,
                    world.getServer(),
                    ListenerScene.LAYER,
                    ListenerScene.X,
                    ListenerScene.Z,
                    ListenerScene.HALF);
            ClientWait.arrived(context, world.getServer());
            int pod = world.getServer()
                    .computeOnServer(server -> ListenerScene.pod(
                                    ListenerScene.level(server),
                                    PodRegistry.PROSPECTOR,
                                    Map.of(ComponentTrack.HULL, 3, ComponentTrack.LIGHTS, 3),
                                    server.getPlayerList().getPlayers().getFirst())
                            .getId());
            id = world.getServer()
                    .computeOnServer(server ->
                            Listeners.stage(ListenerScene.level(server), STAND).getId());
            ClientWait.until(
                    context,
                    "the client aboard",
                    client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
            PodChase.setAutomatic(true);
            context.runOnClient(client -> client.options.showSubtitles().set(true));
            try {
                context.runOnClient(client -> ObjectiveHud.toggle());
                context.waitTicks(CHAT_FADE_TICKS); // tick-wait: the join lines fade from chat before the clip
                context.runOnClient(client -> {
                    TransmissionOverlay.reset();
                    client.gui.toastManager().clear();
                });
                film(context, world, pod);
            } finally {
                context.getInput().releaseKey(options -> options.keySprint);
                context.runOnClient(client -> client.options.showSubtitles().set(false));
                PodChase.setAutomatic(false);
            }
        }
    }

    private void film(ClientGameTestContext context, TestSingleplayerContext world, int pod) {
        film(context, 20);
        screenshot(context, "drill-1-one-more-cluster");
        // The first run of crystal after the crossing goes unheard.
        context.getInput().holdKey(options -> options.keySprint);
        film(context, 20);
        context.getInput().releaseKey(options -> options.keySprint);
        context.waitTicks(205); // tick-wait: the first run of crystal ends after ten seconds without any
        context.getInput().holdKey(options -> options.keySprint);
        until(context, Phase.WAKE);
        film(context, 45);
        screenshot(context, "drill-2-it-wakes");
        until(context, Phase.CUT);
        film(context, 18);
        screenshot(context, "drill-3-it-cuts");
        film(context, 30);
        context.getInput().releaseKey(options -> options.keySprint);
        until(context, Phase.FREEZE);
        film(context, 40);
        screenshot(context, "drill-4-silence-and-it-stands-still");
        ClientWait.until(
                context,
                "it gave up",
                client -> !(ClientSession.player(client).level().getEntity(id) instanceof Listener listener)
                        || listener.phase() == Phase.HOME
                        || listener.phase() == Phase.DUST);
        film(context, 8);
        screenshot(context, "drill-5-it-gives-up");
        film(context, 22);
        id = world.getServer().computeOnServer(server -> {
            PodEntity ship = (PodEntity)
                    Objects.requireNonNull(ListenerScene.level(server).getEntity(pod), "the pod");
            ScannerPods.fit(
                    server, server.getPlayerList().getPlayers().getFirst(), ship, ComponentTrack.DAMPED_HEAD, 1);
            ListenerScene.level(server)
                    .getEntities(CreatureRegistry.LISTENER, one -> true)
                    .forEach(Listener::discard);
            return Listeners.stage(ListenerScene.level(server), ListenerScene.at(-9, 0, 11))
                    .getId();
        });
        context.getInput().holdKey(options -> options.keySprint);
        film(context, 80);
        screenshot(context, "drill-6-a-damped-head-goes-unheard");
    }

    private void until(ClientGameTestContext context, Phase phase) {
        for (int ticks = 0; ticks < 400; ticks += 2) {
            if (context.computeOnClient(
                    client -> ClientSession.player(client).level().getEntity(id) instanceof Listener listener
                            && listener.phase() == phase)) {
                return;
            }
            film(context, 2);
        }
        throw new AssertionError("it never came to " + phase);
    }

    /** {@code ticks} of the recording, with the pod's radio and the step slips kept out of the picture. */
    private void film(ClientGameTestContext context, int ticks) {
        for (int n = 0; n < ticks; n += 2) {
            context.runOnClient(client -> {
                TransmissionOverlay.reset();
                client.gui.toastManager().clear();
            });
            framesWithinTicks(context, 2, 1);
        }
    }
}
