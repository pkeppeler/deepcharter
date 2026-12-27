package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.listener.Listener;
import io.github.pkeppeler.deepcharter.creature.listener.Listener.Phase;
import io.github.pkeppeler.deepcharter.creature.listener.Listeners;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
import io.github.pkeppeler.deepcharter.test.support.ListenerScene;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "listener-looks" (#928): one Listener among the points of a geode, by the crystal's own light:
 * standing, lifting itself, with its arms up, and still in mid-step.
 */
public class ListenerLooksScenario extends EvidenceScenario {
    private static final double EYE = 1.62;
    private static final Vec3 STAND = ListenerScene.at(-3, 0, 5);
    private static final Vec3 RING = ListenerScene.at(-1, 0, 3);
    private static final Vec3 CAMERA = ListenerScene.at(0.2, EYE, 1.2);

    private int id;

    @Override
    protected String name() {
        return "listener-looks";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        ClientChecks.withHudHidden(context, () -> {
            try (TestSingleplayerContext world = context.worldBuilder().create()) {
                ClientWait.until(context, "the world", client -> client.player != null && client.level != null);
                EvidenceWorld.pin(context, world);
                EvidencePins.vignetteHidden = true;
                EvidencePins.handsHidden = true;
                shoot(context, world);
            } finally {
                EvidencePins.reset();
            }
        });
    }

    private void shoot(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            ListenerScene.build(ListenerScene.level(server));
            ServerPlayer player = player(server);
            player.setGameMode(GameType.CREATIVE);
            player.getInventory().clearContent();
            player.getAbilities().mayfly = true;
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            look(server, CAMERA, STAND.add(0, 1, 0));
        });
        ClientWait.lightSettled(
                context, world.getServer(), ListenerScene.LAYER, ListenerScene.X, ListenerScene.Z, ListenerScene.HALF);
        ClientWait.arrived(context, world.getServer());
        id = world.getServer().computeOnServer(server -> {
            Listener listener = Listeners.stage(ListenerScene.level(server), STAND);
            listener.setYRot(-140f);
            return listener.getId();
        });
        ClientWait.until(
                context,
                "the Listener drawn",
                client -> ClientSession.player(client).level().getEntity(id) != null);
        ClientWait.until(context, "the world drawn", ClientWait::isWorldDrawn);
        framesWithinTicks(context, 30, 1);
        screenshot(context, "1-standing");
        world.getServer().runOnServer(server -> {
            ServerLevel level = ListenerScene.level(server);
            DrawSources.addDecoy(level, RING, 40, level.getGameTime() + 2000);
        });
        until(context, Phase.WAKE);
        framesWithinTicks(context, 40, 1);
        screenshot(context, "2-waking");
        until(context, Phase.WALK);
        framesWithinTicks(context, 14, 1);
        screenshot(context, "3-walking");
        world.getServer().runOnServer(server -> look(server, CAMERA, RING.add(0, 1, 0)));
        framesWithinTicks(context, 40, 1);
        world.getServer().runOnServer(server -> DrawSources.removeDecoy(ListenerScene.level(server), RING));
        until(context, Phase.FREEZE);
        framesWithinTicks(context, 20, 1);
        screenshot(context, "4-still-in-mid-step");
    }

    private void until(ClientGameTestContext context, Phase phase) {
        for (int ticks = 0; ticks < 300; ticks++) {
            if (context.computeOnClient(
                    client -> ClientSession.player(client).level().getEntity(id) instanceof Listener listener
                            && listener.phase() == phase)) {
                return;
            }
            framesWithinTicks(context, 1, 1);
        }
        throw new AssertionError("it never came to " + phase);
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static void look(MinecraftServer server, Vec3 eye, Vec3 at) {
        Aim aim = Aim.from(eye, at);
        player(server)
                .teleportTo(
                        ListenerScene.level(server), eye.x, eye.y - EYE, eye.z, Set.of(), aim.yaw(), aim.pitch(), true);
    }
}
