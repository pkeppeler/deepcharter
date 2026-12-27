package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.client.pod.SonarHud;
import io.github.pkeppeler.deepcharter.client.pod.SonarKeys;
import io.github.pkeppeler.deepcharter.client.theme.SonarLook;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.listener.Listener;
import io.github.pkeppeler.deepcharter.creature.listener.Listeners;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSonar;
import io.github.pkeppeler.deepcharter.pod.SonarBurstTuning;
import io.github.pkeppeler.deepcharter.pod.SonarKind;
import io.github.pkeppeler.deepcharter.pod.SonarTuning;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.LimpetScene;
import io.github.pkeppeler.deepcharter.test.support.ListenerScene;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "sonar-burst" (#928): the real client is the navigator of a Prospector in a geode. The first ping
 * has an Echo in it, contacts that moved where nothing is; the second does not, and says what to do. Those pings have
 * called what stood by the wall; the key held, the pod bursts, and it stands shaking.
 */
public class SonarBurstScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 2;

    @Override
    protected String name() {
        return "sonar-burst";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            two.server().runOnServer(server -> {
                ServerLevel level = ListenerScene.level(server);
                ListenerScene.build(level);
                Vec3 at = ListenerScene.at(0, 0, -5);
                real(two, level).teleportTo(level, at.x, at.y, at.z, Set.of(), 0f, 0f, true);
                two.mock().teleportTo(level, at, 0f, 0f);
            });
            ClientWait.chunksAround(context, ListenerScene.X, ListenerScene.Z, ListenerScene.HALF);
            ClientWait.lightSettled(
                    context, two.server(), ListenerScene.LAYER, ListenerScene.X, ListenerScene.Z, ListenerScene.HALF);
            ClientWait.arrived(context, two.server());
            two.server().runOnServer(server -> {
                ServerLevel level = ListenerScene.level(server);
                ServerPlayer real = real(two, level);
                Charters.found(server, two.mock().player().getUUID(), "Lattice Hands")
                        .ifPresent(refusal -> {
                            throw new AssertionError("no charter: " + refusal);
                        });
                LimpetScene.signOn(server, two.mock().player(), real);
                PodEntity pod = ListenerScene.pod(
                        level,
                        PodRegistry.PROSPECTOR,
                        Map.of(ComponentTrack.HULL, 3, ComponentTrack.SONAR_BURST, 1, ComponentTrack.LISTENER, 1),
                        two.mock().player(),
                        real);
                long seed = 0;
                while (RandomSource.create(seed).nextDouble() >= 0.2) {
                    seed++;
                }
                Listeners.seedEchoes(pod, RandomSource.create(seed));
                Listeners.stage(level, ListenerScene.at(3, 0, 10));
            });
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            ClientWait.until(
                    context,
                    "the sonar scope on the navigator's screen",
                    client -> SonarHud.frame(client).isPresent());
            context.runOnClient(client -> {
                Aim aim = Aim.from(ClientSession.player(client).getEyePosition(), ListenerScene.at(0, 1, 10));
                ClientSession.player(client).setYRot(aim.yaw());
                ClientSession.player(client).setXRot(aim.pitch());
            });
            context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
            film(context, 10);
            ClientChecks.requireNavigator(context);
            context.getInput().pressKey(SonarKeys.PING);
            ClientWait.until(context, "an Echo on the scope", client -> moved(client) > 0);
            film(context, 12);
            screenshot(context, "burst-1-contacts-that-moved");
            zoomScope(context, "burst-1-contacts-that-moved");
            film(context, SonarTuning.DEFAULT.cooldownTicks() / TICKS_PER_FRAME);
            long first = context.computeOnClient(
                    client -> PodSonar.reading(pod(client)).orElseThrow().pingedAt());
            context.getInput().pressKey(SonarKeys.PING);
            ClientWait.until(
                    context,
                    "the second ping",
                    client -> PodSonar.reading(pod(client)).orElseThrow().pingedAt() > first);
            film(context, 6);
            screenshot(context, "burst-2-gone-from-the-next-ping");
            zoomScope(context, "burst-2-gone-from-the-next-ping");
            film(context, 4);
            // From behind the pod: what the burst does to one that walks up to it.
            PodChase.setAutomatic(true);
            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
            two.server().runOnServer(server -> {
                ServerLevel level = ListenerScene.level(server);
                level.getEntities(CreatureRegistry.LISTENER, one -> true).forEach(Listener::discard);
                Listeners.stage(level, ListenerScene.at(-8, 0, 3));
            });
            film(context, SonarTuning.DEFAULT.cooldownTicks() / TICKS_PER_FRAME);
            context.getInput().pressKey(SonarKeys.PING);
            until(context, "one that walks to the ping", Listener.Phase.WALK);
            context.getInput().holdKey(SonarKeys.PING);
            // A frame takes a tick or two of its own, so the hold is about half over after these.
            film(context, 2);
            screenshot(context, "burst-held-half-way");
            zoomScope(context, "burst-held-half-way");
            film(context, SonarBurstTuning.DEFAULT.holdTicks() / TICKS_PER_FRAME / 2);
            context.getInput().releaseKey(SonarKeys.PING);
            until(context, "it is stunned", Listener.Phase.STUNNED);
            film(context, 4);
            screenshot(context, "burst-3-stunned");
            // The smallest GUI, 320 x 240, where the scope reaches the row of the line above the item bar.
            context.getInput().resizeWindow(640, 480);
            context.waitTicks(3); // tick-wait: the GUI takes the new window size on the next frame
            resizedStill(context, "burst-4-stunned-at-320");
            context.getInput().resizeWindow(854, 480);
            context.waitTicks(3); // tick-wait: as above
            film(context, 40);
        } finally {
            PodChase.setAutomatic(false);
        }
    }

    private void until(ClientGameTestContext context, String what, Listener.Phase phase) {
        for (int n = 0; n < 100; n++) {
            if (context.computeOnClient(client -> ClientSession.player(client)
                    .level()
                    .getEntitiesOfClass(
                            Listener.class,
                            ClientSession.player(client).getBoundingBox().inflate(30))
                    .stream()
                    .anyMatch(listener -> listener.phase() == phase))) {
                return;
            }
            film(context, 1);
        }
        throw new AssertionError("never saw " + what);
    }

    private void film(ClientGameTestContext context, int frames) {
        for (int n = 0; n < frames; n++) {
            context.waitTicks(TICKS_PER_FRAME);
            quiet(context);
            frame(context);
        }
    }

    /** The still {@code name}, cut to the scope. */
    private void zoomScope(ClientGameTestContext context, String name) {
        int[] scope = context.computeOnClient(client -> new int[] {
            SonarLook.current().margin(),
            (client.getWindow().getGuiScaledHeight() - SonarLook.current().scopePixels()) / 2,
            SonarLook.current().scopePixels()
        });
        zoomStill(context, name, name + "-zoom", scope[0] - 2, scope[1] - 12, scope[2] + 4, scope[2] + 24);
    }

    /** Takes the radio, the step slips and the lines of the first minutes out of the picture. */
    private static void quiet(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
    }

    private static PodEntity pod(Minecraft client) {
        return (PodEntity) Objects.requireNonNull(ClientSession.player(client).getVehicle(), "aboard");
    }

    private static long moved(Minecraft client) {
        return PodSonar.reading(pod(client)).orElseThrow().echoes().stream()
                .filter(echo -> echo.kind() == SonarKind.MOVED)
                .count();
    }

    private static ServerPlayer real(TwoPlayerServer two, ServerLevel level) {
        return level.getServer().getPlayerList().getPlayers().stream()
                .filter(player -> player != two.mock().player())
                .findFirst()
                .orElseThrow();
    }
}
