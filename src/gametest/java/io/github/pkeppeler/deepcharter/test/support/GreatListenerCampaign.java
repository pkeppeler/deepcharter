package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.creature.greatlistener.LairData;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.CrystalSpireFeature;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/** The Great Listener's lair (#929) in a campaign world, laid as a crew comes near. */
public final class GreatListenerCampaign {
    /** Of a world whose first clearings hold a lair. */
    public static final String SEED = "deepcharter-great-listener";

    private static final int LAYER = 5;
    /** Chunks from the origin at which the crew arrives: nobody has been there. */
    private static final int FAR = 120;
    /** Clearings that the crew tries before it gives up: two in three make a lair. */
    private static final int TRIES = 6;

    private static final int LOOKS = 400;

    private GreatListenerCampaign() {}

    /** The crew comes near one clearing after another until a lair is laid. */
    public static LairData.Lair arrive(ClientGameTestContext context, TestServerContext server) {
        List<BlockPos> places = server.computeOnServer(GreatListenerCampaign::overClearings);
        for (BlockPos place : places) {
            server.runOnServer(running -> to(running, Vec3.atCenterOf(place), 0, 0));
            ClientWait.arrived(context, server);
            for (int look = 0; look < LOOKS; look += 20) {
                context.waitTicks(20);
                if (server.computeOnServer(running -> LairData.lair(running).isPresent())) {
                    return server.computeOnServer(
                            running -> LairData.lair(running).orElseThrow());
                }
            }
        }
        throw new AssertionError("no lair was laid by any of " + places);
    }

    /** In the rock over the middle of the first few clearings of the Halls far from the colony. */
    private static List<BlockPos> overClearings(MinecraftServer server) {
        ServerLevel level = server.overworld();
        Zones.Span halls = Zones.span(TestLayers.band(level, LAYER), 1);
        return ChunkPos.rangeClosed(new ChunkPos(FAR, FAR), new ChunkPos(FAR + 24, FAR + 24))
                .filter(chunk -> CrystalSpireFeature.clearing(level.getSeed(), chunk)
                        && CrystalSpireFeature.clearing(level.getSeed(), new ChunkPos(chunk.x() + 1, chunk.z() + 1)))
                .sorted(Comparator.comparingInt(chunk -> chunk.x() + chunk.z()))
                .limit(TRIES)
                .map(chunk -> new BlockPos(chunk.getMinBlockX() + 16, halls.high() + 30, chunk.getMinBlockZ() + 16))
                .toList();
    }

    public static void to(MinecraftServer server, Vec3 at, float yaw, float pitch) {
        server.getPlayerList()
                .getPlayers()
                .getFirst()
                .teleportTo(server.overworld(), at.x, at.y, at.z, Set.of(), yaw, pitch, true);
    }
}
