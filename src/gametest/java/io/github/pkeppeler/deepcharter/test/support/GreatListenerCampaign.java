package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.creature.greatlistener.LairData;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/** The Great Listener's lair (#929) in a campaign world, laid as a crew comes near. */
public final class GreatListenerCampaign {
    /** Of a world whose clearing at {@link #CLEARING} makes a lair. */
    public static final String SEED = "deepcharter-great-listener";

    private static final int LAYER = 5;
    /** The low corner chunk of a clearing of the Halls, far from the colony, that makes one. */
    private static final ChunkPos CLEARING = new ChunkPos(134, 121);
    /** Rows under the layer's top at which the crew arrives. */
    private static final int DEEP = 12;

    private GreatListenerCampaign() {}

    /**
     * The crew comes into the layer over the clearing, and its lair is laid at the first look that has its chunks. They
     * are set down once, and so high that they have not been near it: a hall that they have been in goes last.
     */
    public static LairData.Lair arrive(ClientGameTestContext context, TestServerContext server) {
        BlockPos middle = CLEARING.getWorldPosition().offset(16, 0, 16);
        server.runOnServer(running -> {
            int top = TestLayers.band(running.overworld(), LAYER).maxY();
            to(running, Vec3.atCenterOf(middle.atY(top - DEEP)), 0, 0);
        });
        ClientWait.arrived(context, server);
        ClientWait.until(
                context,
                "a lair in the clearing at chunk " + CLEARING,
                () -> server.computeOnServer(running -> LairData.lair(running).isPresent()),
                () -> "none: the log says why for each clearing that was looked at");
        LairData.Lair lair =
                server.computeOnServer(running -> LairData.lair(running).orElseThrow());
        ClientChecks.require(
                lair.middle().pos().atY(middle.getY()).equals(middle),
                "the lair should be in that clearing, not at " + lair);
        return lair;
    }

    public static void to(MinecraftServer server, Vec3 at, float yaw, float pitch) {
        server.getPlayerList()
                .getPlayers()
                .getFirst()
                .teleportTo(server.overworld(), at.x, at.y, at.z, Set.of(), yaw, pitch, true);
    }
}
