package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.Limpet;
import io.github.pkeppeler.deepcharter.creature.Limpets;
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
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Evidence scenario "limpet-comes" (#921): one player alone drills down with the real key and looks ahead, subtitles
 * on, while a limpet stirs on the rock behind them, comes, and seals on: what a crew that never saw it is told.
 */
public class LimpetComesScenario extends EvidenceScenario {
    private static final int CHAT_FADE_TICKS = 220;
    private static final int MOST_TICKS = 400;

    @Override
    protected String name() {
        return "limpet-comes";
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
            context.runOnClient(client -> client.options.showSubtitles().set(true));
            try {
                context.runOnClient(client -> ObjectiveHud.toggle());
                context.waitTicks(CHAT_FADE_TICKS); // tick-wait: the join lines fade from chat before the clip
                context.runOnClient(client -> {
                    TransmissionOverlay.reset();
                    client.gui.toastManager().clear();
                });
                context.getInput().holdKey(options -> options.keySprint);
                framesWithinTicks(context, 30, 1);
                singleplayer.getServer().runOnServer(LimpetComesScenario::stirBehind);
                framesWithinTicks(context, 30, 1);
                screenshot(context, "limpet-stirs-behind");
                untilSealed(context);
                screenshot(context, "limpet-has-come");
                framesWithinTicks(context, 40, 1);
            } finally {
                context.getInput().releaseKey(options -> options.keySprint);
                context.runOnClient(client -> client.options.showSubtitles().set(false));
                PodChase.setAutomatic(false);
            }
        }
    }

    /** Sends one as the drilling does, and has it stir on the wall behind the pod. */
    private static void stirBehind(MinecraftServer server) {
        ServerLevel level = LimpetScene.level(server);
        PodEntity pod = TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
        Limpets.send(level, pod, level.getRandom());
        Limpet limpet = level.getEntities(CreatureRegistry.LIMPET, one -> true).stream()
                .findFirst()
                .orElseThrow(() -> new AssertionError("none was sent"));
        limpet.setPos(LimpetScene.X + 0.5, LimpetScene.FLOOR_Y + 2, LimpetScene.Z - LimpetScene.BACK + 0.35);
        limpet.stir(Direction.SOUTH, pod);
    }

    private void untilSealed(ClientGameTestContext context) {
        for (int ticks = 0; ticks < MOST_TICKS; ticks += 5) {
            if (context.computeOnClient(client -> client.player != null
                    && client.player.getVehicle() instanceof PodEntity pod
                    && !PodLimpets.of(pod).grips().isEmpty())) {
                return;
            }
            framesWithinTicks(context, 5, 1);
        }
        throw new AssertionError("the limpet never sealed on");
    }
}
