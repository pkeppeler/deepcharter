package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.client.pod.SonarHud;
import io.github.pkeppeler.deepcharter.client.pod.SonarKeys;
import io.github.pkeppeler.deepcharter.client.theme.SonarLook;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.undertow.Undertow;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns.Does;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSonar;
import io.github.pkeppeler.deepcharter.pod.SonarKind;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import io.github.pkeppeler.deepcharter.test.support.UndertowScene;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "undertow-scope" (#922): the navigator of a Prospector in the real Basin, a crewmate at the
 * controls. The first ping finds the shape as it circles; the second finds it farther on, with the first's outline
 * faint behind it; the third, as it draws, shows it still, with brackets round its mouth, and the navigator marks it.
 */
public class UndertowScopeScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 4;
    private static final int LONGEST_TICKS = 900;
    private static final int LIGHT_RADIUS = 16;
    private static final int PING_AGAIN_TICKS = 90;
    private static final int ZOOM_MARGIN = 14;

    @Override
    protected String name() {
        return "undertow-scope";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            Vec3 place = two.server()
                    .computeOnServer(server -> UndertowScene.place(TestLayers.level(server, Undertow.LAYER)));
            two.server().runOnServer(server -> {
                ServerLevel level = TestLayers.level(server, Undertow.LAYER);
                ServerPlayer real = real(server, two);
                real.setPermanentlyInvulnerable(true);
                two.mock().player().setPermanentlyInvulnerable(true);
                real.teleportTo(level, place.x, place.y, place.z + 4, Set.of(), 180f, 0f, true);
                two.mock().teleportTo(level, place.add(0, 0, 4), 180f, 0f);
            });
            ClientWait.arrived(context, two.server());
            ClientWait.lightSettled(context, two.server(), Undertow.LAYER, (int) place.x, (int) place.z, LIGHT_RADIUS);
            two.server().runOnServer(server -> board(server, two, place));
            ClientWait.until(
                    context,
                    "the sonar scope on the navigator's screen",
                    client -> SonarHud.frame(client).isPresent());
            PodChase.setAutomatic(true);
            try {
                context.runOnClient(client -> ObjectiveHud.toggle());
                context.waitTicks(100); // tick-wait: the join lines fade
                two.server()
                        .runOnServer(server ->
                                Undertow.wake(TestLayers.level(server, Undertow.LAYER), BlockPos.containing(place)));
                context.waitTicks(230); // tick-wait: it has stirred, and circles
                ping(context);
                film(context, 8);
                scopeStill(context, "undertow-scope-1-it-circles");
                film(context, PING_AGAIN_TICKS);
                ping(context);
                film(context, 8);
                scopeStill(context, "undertow-scope-2-where-it-went");
                until(context, Does.DRIFTS);
                film(context, 20);
                ping(context);
                film(context, 8);
                scopeStill(context, "undertow-scope-3-it-lies-still");
                context.runOnClient(UndertowScopeScenario::lookAtIt);
                film(context, 8);
                context.getInput().pressKey(SonarKeys.MARK);
                film(context, 12);
                scopeStill(context, "undertow-scope-4-marked");
                film(context, 60);
            } finally {
                PodChase.setAutomatic(false);
            }
        }
    }

    private static ServerPlayer real(MinecraftServer server, TwoPlayerServer two) {
        return server.getPlayerList().getPlayers().stream()
                .filter(player -> player != two.mock().player())
                .findFirst()
                .orElseThrow();
    }

    private static void board(MinecraftServer server, TwoPlayerServer two, Vec3 place) {
        ServerPlayer real = real(server, two);
        real.setGameMode(GameType.SURVIVAL);
        two.mock().player().setGameMode(GameType.SURVIVAL);
        UndertowScene.found(server, two.mock().player());
        UndertowScene.signOn(server, two.mock().player(), real);
        UndertowScene.pod(
                TestLayers.level(server, Undertow.LAYER),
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
                two.mock().player(),
                real);
    }

    private void ping(ClientGameTestContext context) {
        context.getInput().pressKey(SonarKeys.PING);
    }

    /** Turns the navigator to the one echo that moved. */
    private static void lookAtIt(Minecraft client) {
        LocalPlayer player = ClientSession.player(client);
        PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
        BlockPos echo = PodSonar.reading(pod).orElseThrow().echoes().stream()
                .filter(e -> e.kind() == SonarKind.MOVED)
                .findFirst()
                .orElseThrow(() -> new AssertionError("the ping found nothing that moved"))
                .pos();
        Aim aim = Aim.from(player.getEyePosition(), Vec3.atCenterOf(echo));
        player.setYRot(aim.yaw());
        player.setXRot(aim.pitch());
    }

    private void film(ClientGameTestContext context, int ticks) {
        for (int tick = 0; tick < ticks; tick += TICKS_PER_FRAME) {
            context.runOnClient(client -> {
                TransmissionOverlay.reset();
                client.gui.toastManager().clear();
            });
            context.waitTicks(TICKS_PER_FRAME); // tick-wait: the recording's pace
            frame(context);
        }
    }

    private void until(ClientGameTestContext context, Does does) {
        for (int tick = 0; tick < LONGEST_TICKS; tick += TICKS_PER_FRAME) {
            boolean there = context.computeOnClient(
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && UndertowSigns.of(pod).does() == does);
            if (there) {
                return;
            }
            film(context, TICKS_PER_FRAME);
        }
        throw new AssertionError("waited " + LONGEST_TICKS + " ticks in vain for " + does);
    }

    /** A still of the whole screen and its zoom on the scope, as the navigator reads it. */
    private void scopeStill(ClientGameTestContext context, String name) {
        screenshot(context, name);
        int[] scope = context.computeOnClient(client -> new int[] {
            SonarLook.current().margin(),
            (client.getWindow().getGuiScaledHeight() - SonarLook.current().scopePixels()) / 2,
            SonarLook.current().scopePixels()
        });
        zoomStill(
                context,
                name,
                name + "-zoom",
                Math.max(0, scope[0] - 2),
                Math.max(0, scope[1] - ZOOM_MARGIN),
                scope[2] + 4,
                scope[2] + 2 * ZOOM_MARGIN);
    }
}
