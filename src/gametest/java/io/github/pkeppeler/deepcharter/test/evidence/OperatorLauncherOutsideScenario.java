package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.test.support.ChargeUse;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.LauncherScene;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "operator-launcher-outside" (#923): a bystander watches a mock player, alone at the launcher of a
 * Badger at rest, fire dynamite down the hall and a blasting charge into the Densestone at its end.
 */
public class OperatorLauncherOutsideScenario extends EvidenceScenario {
    private static final int SETTLE_TICKS = 60;
    /** Ticks from a shot to past its blast. */
    private static final int SHOT_TICKS = 75;

    private static final double EYE = 1.62;

    @Override
    protected String name() {
        return "operator-launcher-outside";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            Vec3 stand = new Vec3(LauncherScene.X - 7.5, LauncherScene.FLOOR_Y + 3, LauncherScene.Z - 4);
            Vec3 target = LauncherScene.floor(1, 12);
            float[] look = LauncherScene.look(stand.add(0, EYE, 0), target);
            two.server().runOnServer(server -> {
                LauncherScene.build(server.overworld());
                ServerPlayer watcher = server.getPlayerList().getPlayers().stream()
                        .filter(player -> player != two.mock().player())
                        .findFirst()
                        .orElseThrow();
                LauncherScene.prepare(watcher);
                watcher.setGameMode(GameType.SPECTATOR);
                watcher.teleportTo(server.overworld(), stand.x, stand.y, stand.z, Set.of(), look[0], look[1], true);
                two.mock().teleportTo(server.overworld(), LauncherScene.beside(), 0f, 0f);
            });
            ClientWait.lightSettled(
                    context, two.server(), TestLayers.SURFACE, LauncherScene.X, LauncherScene.Z, LauncherScene.HALF);
            ClientWait.arrived(context, two.server());
            two.server()
                    .runOnServer(server ->
                            LauncherScene.badger(server.overworld(), two.mock().player()));
            context.waitTicks(SETTLE_TICKS); // tick-wait: the pod comes to rest and its model loads
            two.server().runOnServer(server -> {
                ServerPlayer operator = two.mock().player();
                if (!(operator.getVehicle() instanceof PodEntity pod)
                        || PodSeats.swap(pod, operator, PodSeat.OPERATOR) != PodSeats.Swap.TO_LAUNCHER) {
                    throw new AssertionError("the mock should take the launcher");
                }
            });
            ClientChecks.withHudHidden(context, () -> {
                framesWithinTicks(context, 10, 1);
                fire(two, Consumable.DYNAMITE, LauncherScene.floor(2, 15));
                framesWithinTicks(context, 6, 1);
                screenshot(context, "launcher-charge-in-flight");
                framesWithinTicks(context, SHOT_TICKS, 1);
                fire(two, Consumable.BLASTING_CHARGE, LauncherScene.overDensestone());
                framesWithinTicks(context, SHOT_TICKS, 1);
                screenshot(context, "launcher-after-both-shots");
            });
        }
    }

    private static void fire(TwoPlayerServer two, Consumable charge, Vec3 target) {
        two.server().runOnServer(server -> {
            ServerPlayer operator = two.mock().player();
            float[] look = LauncherScene.look(operator.getEyePosition(), target);
            operator.setYRot(look[0]);
            operator.setXRot(look[1]);
            if (!ChargeUse.use(operator, charge).consumesAction()) {
                throw new AssertionError(charge + " was refused: " + two.mock().actionBarMessages());
            }
        });
    }
}
