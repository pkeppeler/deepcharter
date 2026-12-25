package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.Limpet;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.LauncherScene;
import io.github.pkeppeler.deepcharter.test.support.LimpetScene;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "limpet-looks" (#921): the limpet's look in layer 4's own water and light, a pod's lamps the only
 * others: on the rock, coming with its foot ahead of it, sealed on a Badger from outside, and from inside its cab. The
 * other looks of {@code tools/limpet.py} are shot by writing one and running this again.
 */
public class LimpetLooksScenario extends EvidenceScenario {
    private static final int SETTLE_TICKS = 30;
    private static final Vec3 ON_THE_WALL =
            new Vec3(LimpetScene.X + 5 - 0.35, LimpetScene.FLOOR_Y + 1.8, LimpetScene.Z + 1.5);

    @Override
    protected String name() {
        return "limpet-looks";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            two.server().runOnServer(server -> {
                ServerLevel level = LimpetScene.level(server);
                LimpetScene.build(level);
                Vec3 at = new Vec3(LimpetScene.X + 5, LimpetScene.FLOOR_Y + 1, LimpetScene.Z);
                two.mock().teleportTo(level, at, 0f, 0f);
                ServerPlayer real = real(server, two);
                real.setGameMode(GameType.SPECTATOR);
                real.teleportTo(level, at.x, at.y, at.z, Set.of(), 0f, 0f, true);
            });
            ClientWait.lightSettled(
                    context, two.server(), LimpetScene.LAYER, LimpetScene.X, LimpetScene.Z, LimpetScene.HALF);
            ClientWait.arrived(context, two.server());
            int[] ids = two.server().computeOnServer(server -> {
                ServerLevel level = LimpetScene.level(server);
                PodEntity pod = LimpetScene.pod(
                        level,
                        PodRegistry.BADGER,
                        Map.of(ComponentTrack.LIGHTS, 4, ComponentTrack.HULL, 4),
                        two.mock().player());
                Limpet wall = LimpetScene.still(level, ON_THE_WALL, Direction.WEST, pod);
                return new int[] {pod.getId(), wall.getId()};
            });
            ClientWait.until(
                    context,
                    "the pod and the limpet on the client",
                    client -> client.level != null
                            && client.level.getEntity(ids[0]) != null
                            && client.level.getEntity(ids[1]) != null);
            ClientChecks.withHudHidden(context, () -> {
                look(context, two, ON_THE_WALL.add(-1.9, 0.7, 1.4), ON_THE_WALL);
                still(context, "limpet-on-the-rock");
                look(context, two, ON_THE_WALL.add(-3, 1, 5), ON_THE_WALL);
                still(context, "limpet-on-the-rock-from-the-pod");
                coming(context, two, ids);
                sealed(context, two, ids[0]);
            });
            cab(context, two, ids[0]);
        }
    }

    /** It lets go of the rock and swims at the camera, which stands where the hull is. */
    private void coming(ClientGameTestContext context, TwoPlayerServer two, int[] ids) {
        Vec3 from = ON_THE_WALL.add(-0.2, 0.4, 0);
        Vec3 eye = new Vec3(LimpetScene.X + 2, LimpetScene.FLOOR_Y + 2.6, LimpetScene.Z + 1.5);
        Vec3 way = eye.subtract(from).normalize();
        look(context, two, eye, from);
        for (int tick = 0; tick < 12; tick++) {
            Vec3 at = from.add(way.scale(0.07 * tick));
            two.server().runOnServer(server -> {
                Limpet limpet = (Limpet) LimpetScene.level(server).getEntity(ids[1]);
                if (limpet == null) {
                    throw new AssertionError("the limpet is gone");
                }
                limpet.swim();
                limpet.setPos(at);
            });
            context.waitTicks(1); // tick-wait: one step of its swim
        }
        still(context, "limpet-coming");
    }

    private void sealed(ClientGameTestContext context, TwoPlayerServer two, int podId) {
        two.server().runOnServer(server -> {
            PodEntity pod = podOnServer(server, podId);
            PodLimpets.settle(pod, HullSpot.LEFT);
            PodLimpets.settle(pod, HullSpot.BACK);
        });
        Vec3 middle = new Vec3(LimpetScene.X, LimpetScene.FLOOR_Y + 1.4, LimpetScene.Z);
        look(context, two, middle.add(5, 1.2, -4.5), middle.add(0.6, 0, -0.8));
        still(context, "limpet-sealed-outside");
        look(context, two, middle.add(3.6, 0.6, -2.6), middle.add(1.7, 0.1, -1.1));
        still(context, "limpet-sealed-close");
    }

    /** As the crew sees them: from the navigator's seat, by the window, and in the chase view. */
    private void cab(ClientGameTestContext context, TwoPlayerServer two, int podId) {
        two.server().runOnServer(server -> {
            ServerPlayer real = real(server, two);
            LimpetScene.signOn(server, two.mock().player(), real);
            real.setGameMode(GameType.SURVIVAL);
            if (!real.startRiding(podOnServer(server, podId))) {
                throw new AssertionError("the client could not board");
            }
        });
        ClientWait.until(
                context,
                "the client aboard",
                client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
        two.server().runOnServer(server -> PodLimpets.settle(podOnServer(server, podId), HullSpot.RIGHT));
        context.waitTicks(SETTLE_TICKS); // tick-wait: the welcome comes in, to be cleared
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
            client.gui.hud.getChat().clearMessages(true);
            client.options.setCameraType(CameraType.FIRST_PERSON);
            // The navigator's window is on the pod's right, which is where this one sits.
            face(ClientSession.player(client), 115f, -4f);
        });
        context.waitTicks(SETTLE_TICKS); // tick-wait: the view turns
        still(context, "limpet-from-the-seat");
        PodChase.setAutomatic(true);
        try {
            context.runOnClient(client -> {
                client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                face(ClientSession.player(client), 40f, 28f);
            });
            context.waitTicks(SETTLE_TICKS); // tick-wait: the view turns
            still(context, "limpet-from-the-chase-view");
        } finally {
            PodChase.setAutomatic(false);
        }
    }

    private static void face(LocalPlayer player, float yaw, float pitch) {
        player.setYRot(yaw);
        player.setXRot(pitch);
    }

    private static void look(ClientGameTestContext context, TwoPlayerServer two, Vec3 eye, Vec3 target) {
        two.server().runOnServer(server -> {
            ServerPlayer real = real(server, two);
            Vec3 feet = eye.subtract(0, real.getEyeHeight(), 0);
            float[] look = LauncherScene.look(eye, target);
            // arrived-ok: a few blocks inside the room the client already holds
            real.teleportTo(LimpetScene.level(server), feet.x, feet.y, feet.z, Set.of(), look[0], look[1], true);
        });
        context.waitTicks(SETTLE_TICKS); // tick-wait: the camera and the pod's light settle
    }

    private static ServerPlayer real(MinecraftServer server, TwoPlayerServer two) {
        return server.getPlayerList().getPlayers().stream()
                .filter(player -> player != two.mock().player())
                .findFirst()
                .orElseThrow();
    }
}
