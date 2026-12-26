package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.pod.HullArm;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.suit.SuitLimpet;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.LauncherScene;
import io.github.pkeppeler.deepcharter.test.support.LimpetScene;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "operator-arm" (#921): a limpet on a person's suit; then the arm of a Badger with limpets on its
 * hull, from outside; then from the operator's seat, in the shipped chase view and with the real attack button, a mock
 * pilot and a mock navigator aboard: the panel and the mark, at the narrowest GUI too, and all three limpets pried off.
 */
public class OperatorArmScenario extends EvidenceScenario {
    private static final List<HullSpot> SPOTS = List.of(HullSpot.BACK, HullSpot.TOP, HullSpot.LEFT);
    private static final int SETTLE_TICKS = 30;
    /** Chat lines (the join messages) stay on screen for 10 seconds. */
    private static final int CHAT_FADE_TICKS = 220;

    private static final Vec3 MIDDLE = new Vec3(LimpetScene.X, LimpetScene.FLOOR_Y + 1.4, LimpetScene.Z);

    @Override
    protected String name() {
        return "operator-arm";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            MockPlayer[] navigator = {null};
            try {
                Vec3 at = new Vec3(LimpetScene.X + 5.5, LimpetScene.FLOOR_Y, LimpetScene.Z + 5.5);
                two.server().runOnServer(server -> {
                    ServerLevel level = LimpetScene.level(server);
                    LimpetScene.build(level);
                    navigator[0] = MockPlayers.join(server, "MockNavigator", level, at);
                    navigator[0].player().setPermanentlyInvulnerable(true);
                    two.mock().player().setPermanentlyInvulnerable(true);
                    two.mock().teleportTo(level, at, 0f, 0f);
                    ServerPlayer real = real(server, two, navigator[0]);
                    real.setPermanentlyInvulnerable(true);
                    real.setGameMode(GameType.SPECTATOR);
                    real.teleportTo(level, at.x, at.y, at.z, Set.of(), 0f, 0f, true);
                });
                ClientWait.lightSettled(
                        context, two.server(), LimpetScene.LAYER, LimpetScene.X, LimpetScene.Z, LimpetScene.HALF);
                ClientWait.arrived(context, two.server());
                int podId = two.server()
                        .computeOnServer(server -> LimpetScene.pod(
                                        LimpetScene.level(server),
                                        PodRegistry.BADGER,
                                        Map.of(ComponentTrack.LIGHTS, 4, ComponentTrack.HULL, 4),
                                        two.mock().player())
                                .getId());
                ClientChecks.withHudHidden(context, () -> {
                    onASuit(context, two, navigator[0]);
                    outside(context, two, navigator[0], podId);
                });
                fromTheSeat(context, two, navigator[0], podId);
            } finally {
                PodChase.setAutomatic(false);
                EvidencePins.reset();
                two.server().runOnServer(server -> {
                    if (navigator[0] != null) {
                        navigator[0].leave();
                    }
                });
            }
        }
    }

    /** The navigator stands ahead of the pod, in its lamps, with one on the chest. */
    private void onASuit(ClientGameTestContext context, TwoPlayerServer two, MockPlayer navigator) {
        Vec3 feet = new Vec3(LimpetScene.X, LimpetScene.FLOOR_Y, LimpetScene.Z + 6);
        two.server().runOnServer(server -> {
            // arrived-ok: a few blocks inside the room they already hold
            navigator.teleportTo(LimpetScene.level(server), feet, 180f, 0f);
            SuitLimpet.settle(navigator.player());
        });
        look(context, two, navigator, feet.add(1.7, 1.5, -2.1), feet.add(0, 1.05, 0));
        still(context, "limpet-on-a-suit");
        two.server().runOnServer(server -> {
            for (int pull = 0; pull < 2 && SuitLimpet.on(navigator.player()); pull++) {
                SuitLimpet.pull(navigator.player(), two.mock().player());
            }
        });
    }

    private void outside(ClientGameTestContext context, TwoPlayerServer two, MockPlayer navigator, int podId) {
        two.server().runOnServer(server -> {
            LimpetScene.signOn(server, two.mock().player(), navigator.player());
            PodEntity pod = podOnServer(server, podId);
            PodLimpets.settle(pod, HullSpot.LEFT);
            PodLimpets.settle(pod, HullSpot.BACK);
        });
        look(context, two, navigator, MIDDLE.add(5, 2.2, -4.5), MIDDLE.add(0.4, 0.2, -0.8));
        framesWithinTicks(context, 10, 1);
        for (int swing = 0; swing < 2; swing++) {
            two.server().runOnServer(server -> HullArm.press(podOnServer(server, podId)));
            framesWithinTicks(context, 18, 1);
            screenshot(context, swing == 0 ? "operator-arm" : "operator-arm-at-the-back");
            framesWithinTicks(context, 40, 1);
        }
    }

    private void fromTheSeat(ClientGameTestContext context, TwoPlayerServer two, MockPlayer navigator, int podId) {
        PodChase.setAutomatic(true);
        EvidencePins.handsHidden = true;
        two.server().runOnServer(server -> {
            PodEntity pod = podOnServer(server, podId);
            ServerPlayer real = real(server, two, navigator);
            LimpetScene.signOn(server, two.mock().player(), real);
            real.setGameMode(GameType.SURVIVAL);
            if (!navigator.player().startRiding(pod) || !real.startRiding(pod)) {
                throw new AssertionError("the crew could not board");
            }
        });
        ClientWait.until(
                context,
                "the client at the launcher",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && PodSeat.isOperator(pod, client.player));
        context.waitTicks(CHAT_FADE_TICKS); // tick-wait: the join lines fade from chat before the stills
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
        two.server().runOnServer(server -> {
            PodEntity pod = podOnServer(server, podId);
            for (HullSpot spot : SPOTS) {
                PodLimpets.settle(pod, spot);
            }
        });
        framesWithinTicks(context, 30, 1);
        // Down on the pod, turned so that its back and both sides show.
        turn(context, 140f, 55f);
        context.runOnClient(client -> client.gui.hud.getChat().clearMessages(true));
        framesWithinTicks(context, 20, 1);
        screenshot(context, "operator-arm-panel");
        context.getInput().resizeWindow(640, 480);
        try {
            context.waitTicks(SETTLE_TICKS); // tick-wait: the GUI and the camera take the window's size
            resizedStill(context, "operator-arm-panel-320x240");
        } finally {
            context.getInput().resizeWindow(854, 480);
            context.waitTicks(2); // tick-wait: the GUI takes the window's size on the next frame
        }
        for (HullSpot spot : SPOTS) {
            context.getInput().pressKey(options -> options.keyAttack);
            framesWithinTicks(context, 17, 1);
            if (spot == HullSpot.BACK) {
                screenshot(context, "operator-arm-from-the-seat");
            }
            framesWithinTicks(context, 33, 1);
        }
        screenshot(context, "operator-arm-hull-clear");
        ClientWait.until(
                context,
                "a clear hull",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && PodLimpets.of(pod).grips().isEmpty());
    }

    private static void turn(ClientGameTestContext context, float yaw, float pitch) {
        context.runOnClient(client -> {
            LocalPlayer player = ClientSession.player(client);
            player.setYRot(yaw);
            player.setXRot(pitch);
        });
        context.waitTicks(SETTLE_TICKS); // tick-wait: the camera takes the look
    }

    private static void look(
            ClientGameTestContext context, TwoPlayerServer two, MockPlayer navigator, Vec3 eye, Vec3 target) {
        two.server().runOnServer(server -> {
            ServerPlayer real = real(server, two, navigator);
            Vec3 feet = eye.subtract(0, real.getEyeHeight(), 0);
            float[] look = LauncherScene.look(eye, target);
            // arrived-ok: a few blocks inside the room the client already holds
            real.teleportTo(LimpetScene.level(server), feet.x, feet.y, feet.z, Set.of(), look[0], look[1], true);
        });
        context.waitTicks(SETTLE_TICKS); // tick-wait: the camera and the pod's light settle
    }

    private static ServerPlayer real(MinecraftServer server, TwoPlayerServer two, MockPlayer other) {
        return server.getPlayerList().getPlayers().stream()
                .filter(player -> player != two.mock().player() && player != other.player())
                .findFirst()
                .orElseThrow();
    }
}
