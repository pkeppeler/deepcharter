package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.creature.hush.HushRenderer;
import io.github.pkeppeler.deepcharter.creature.hush.HushShape;
import io.github.pkeppeler.deepcharter.layer.BadgerShrine;
import io.github.pkeppeler.deepcharter.layer.BadgerWreck;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;

/** PROTOTYPE: the resting membrane over the Badger's shrine, in the game's own light, in three looks. */
public class HushLookScenario extends EvidenceScenario {
    private static final int SETTLE_TICKS = 25;

    @Override
    protected String name() {
        return "hush-look";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            Vec3 middle = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setPermanentlyInvulnerable(true);
                player.getInventory().clearContent();
                ServerLevel level = TestLayers.level(server, BadgerShrine.LAYER);
                ChunkPos site = BadgerShrine.chunk(level.getSeed());
                for (int dx = -4; dx <= 4; dx++) {
                    for (int dz = -4; dz <= 4; dz++) {
                        level.getChunk(site.x() + dx, site.z() + dz, ChunkStatus.FULL);
                    }
                }
                int floor = BadgerWreck.floor(
                                level.getChunk(site.x(), site.z()), TestLayers.band(level, BadgerShrine.LAYER))
                        .orElseThrow();
                return Vec3.atLowerCornerOf(BadgerShrine.at(site, 0, floor, 0));
            });
            double rest = singleplayer.getServer().computeOnServer(server -> HushShape.restHeight(
                    TestLayers.band(TestLayers.level(server, BadgerShrine.LAYER), BadgerShrine.LAYER)));
            System.out.println("HUSH floor " + middle + " rest " + rest);
            ClientChecks.withHudHidden(context, () -> {
                for (int mode = 0; mode < 3; mode++) {
                    HushRenderer.look = 0;
                    HushRenderer.glowMode = mode;
                    HushRenderer.lobe = HushShape.Lobe.NONE;
                    shot(context, singleplayer, middle.add(-9, 1.6, 9), middle.add(3, 26, -3), "mode" + mode + "-rest");
                    HushRenderer.lobe = new HushShape.Lobe(middle.x + 6, middle.z - 6, rest - middle.y - 9);
                    shot(context, singleplayer, middle.add(-9, 1.6, 9), middle.add(3, 14, -3), "mode" + mode + "-low");
                }
            });
        }
    }

    private void shot(ClientGameTestContext context, TestSingleplayerContext game, Vec3 at, Vec3 target, String name) {
        Vec3 d = target.subtract(at);
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float pitch = (float) Math.toDegrees(Math.atan2(-d.y, Math.hypot(d.x, d.z)));
        game.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.SPECTATOR);
            player.teleportTo(
                    TestLayers.level(server, BadgerShrine.LAYER),
                    at.x,
                    at.y - 1.62,
                    at.z,
                    Set.of(),
                    yaw,
                    pitch,
                    true);
        });
        context.waitTicks(SETTLE_TICKS);
        screenshot(context, name);
        frame(context);
    }
}
