package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "crew-below-line" (#2743): the upper pilot's two lines about lava over a crew, left open by the
 * liner and boiled off by the coolant, seen from the cockpit. A still of each line's place only: it is sent to the
 * seated pilot as the game sends it, with no crew staged below, since a client test has no second player.
 * {@code CrewBelowTest} holds when it is sent.
 */
public class CrewBelowLineScenario extends EvidenceScenario {
    private static final int X = 5900;
    private static final int Z = 5900;
    private static final int FLOOR_Y = LIVE_GAUGES_FLOOR_Y;

    @Override
    protected String name() {
        return "crew-below-line";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                RoomCarver.carve(
                        one,
                        new BlockPos(X - 4, FLOOR_Y - 1, Z - 4),
                        new BlockPos(X + 4, FLOOR_Y, Z + 4),
                        Blocks.STONE.defaultBlockState());
                RoomCarver.carve(
                        one,
                        new BlockPos(X - 4, FLOOR_Y + 1, Z - 4),
                        new BlockPos(X + 4, FLOOR_Y + 5, Z + 4),
                        Blocks.AIR.defaultBlockState());
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(one, X + 0.5, FLOOR_Y + 1, Z + 0.5, Set.of(), 0, 0, true);
            });
            ClientWait.until(
                    context,
                    "the player in layer 1",
                    client -> client.player != null && TestLayers.clientIsIn(client, 1));
            ClientWait.arrived(context, singleplayer.getServer());
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, X, Z, 4);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(X + 0.5, FLOOR_Y + 1, Z + 0.5);
                one.addFreshEntity(pod);
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(
                    context,
                    "the player in the pod",
                    client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
            context.waitTicks(40);
            // The beside lines take no number (#2785).
            for (String line : List.of("crew_below", "crew_below_boiled", "crew_beside", "crew_beside_boiled")) {
                singleplayer
                        .getServer()
                        .runOnServer(server -> server.getPlayerList()
                                .getPlayers()
                                .getFirst()
                                .sendOverlayMessage(Component.translatable("deepcharter.pod.lining." + line, 34)));
                context.waitTicks(10); // tick-wait: the line reaches the client and its fade-in is over
                screenshot(context, line.replace('_', '-'));
                frame(context);
            }
        }
    }
}
