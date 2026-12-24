package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredMaps;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.scanner.explored.MapFeatures;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * The scene of the crew map (#2290) for the client test and the recording: a second player on the client player's
 * charter, with ground of their own. Call on the test thread.
 */
public final class CrewMapScene {
    /** The map's parts, each over the one before it. */
    public static final List<ComponentTrack> PARTS = List.of(
            ComponentTrack.MAP_MEMORY,
            ComponentTrack.MAP_ABOVE,
            ComponentTrack.MAP_OUTLINES,
            ComponentTrack.MAP_CREW);

    private CrewMapScene() {}

    /** Joins {@code name} to the client player's charter, in creative, on a block at {@code spot}. */
    public static MockPlayer mate(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, String name, BlockPos spot) {
        MockPlayer mate = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = WreckMarkerScene.player(server);
            player.level().setBlockAndUpdate(spot.below(), Blocks.STONE.defaultBlockState());
            player.level().setBlockAndUpdate(spot, Blocks.AIR.defaultBlockState());
            player.level().setBlockAndUpdate(spot.above(), Blocks.AIR.defaultBlockState());
            MockPlayer joined = MockPlayers.join(server, name, player.level(), Vec3.atBottomCenterOf(spot));
            joined.player().setGameMode(GameType.CREATIVE);
            join(server, player.getUUID(), joined.player().getUUID());
            return joined;
        });
        ClientWait.until(
                context,
                "the map of " + name + " read",
                () -> singleplayer
                        .getServer()
                        .computeOnServer(
                                server -> ExploredMaps.readable(server, mate.player().getUUID())
                                        .isPresent()),
                () -> "not yet");
        return mate;
    }

    private static void join(MinecraftServer server, UUID director, UUID mate) {
        CharterId charter =
                Charters.charterOfOrThrow(server, director).orElseThrow().id();
        if (Charters.apply(server, mate, charter).isPresent()
                || Charters.approve(server, director, mate).isPresent()) {
            throw new AssertionError("the mate should become crew");
        }
    }

    /** Waits until the client's pod shows {@code features}: a part reaches the client some ticks after it is fitted. */
    public static void awaitFitted(ClientGameTestContext context, MapFeatures features) {
        ClientWait.until(
                context,
                "the pod to show " + features,
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                        && MapFeatures.of(pod).equals(features));
    }

    /** Puts the boxes, each by two corners, in {@code mate}'s map as space they have been in. */
    public static void dug(TestSingleplayerContext singleplayer, MockPlayer mate, List<BlockPos[]> boxes) {
        singleplayer
                .getServer()
                .runOnServer(server -> boxes.forEach(
                        box -> ExploredProbe.dug(mate.player(), BlockPos.betweenClosed(box[0], box[1]))));
    }
}
