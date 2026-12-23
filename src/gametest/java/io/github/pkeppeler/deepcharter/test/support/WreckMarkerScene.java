package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The scene of the wreck marker (#2262) for the client test and the recording: a player with their Mole, on a slab of
 * stone far from the colony, and the Mole wrecked somewhere under them. Call on the test thread.
 */
public final class WreckMarkerScene {
    /** Far enough from the colony that the wreck is not home. */
    private static final int FROM_HANGAR = 200;

    /** Half the slab's side, so there is room to walk. */
    private static final int HALF_SLAB = 6;

    private WreckMarkerScene() {}

    public static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    /** The player's own Mole, which must be loaded. */
    public static PodEntity mole(MinecraftServer server) {
        return Hangar.moleOf(server, player(server).getUUID())
                .orElseThrow(() -> new AssertionError("the player's Mole is not loaded"));
    }

    /**
     * Signs the player on, waits for their Mole, and stands them in creative on the middle of a slab, facing south;
     * returns the block their feet are in.
     */
    public static BlockPos platform(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        BlockPos hangar = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = player(server);
            player.setGameMode(GameType.CREATIVE);
            String name = "Marked " + UUID.randomUUID().toString().substring(0, 8);
            if (Charters.found(server, player.getUUID(), name).isPresent()) {
                throw new AssertionError("founding a charter should succeed");
            }
            BlockPos anchor = Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow();
            player.teleportTo(anchor.getX() + 0.5, anchor.getY() + 4, anchor.getZ() + 0.5);
            return anchor;
        });
        ClientWait.arrived(context, singleplayer.getServer());
        ClientWait.until(
                context,
                "the player's Mole",
                () -> singleplayer
                        .getServer()
                        .computeOnServer(server ->
                                Hangar.moleOf(server, player(server).getUUID()).isPresent()),
                () -> "none");
        BlockPos spot = hangar.offset(FROM_HANGAR, 0, 0);
        BlockPos feet = singleplayer.getServer().computeOnServer(server -> {
            ServerLevel level = server.overworld();
            level.getChunk(spot); // sync-load: a client test has one world and no batch to stall
            BlockPos top =
                    level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, spot).above(2);
            BlockPos.betweenClosed(top.offset(-HALF_SLAB, -1, -HALF_SLAB), top.offset(HALF_SLAB, -1, HALF_SLAB))
                    .forEach(at -> level.setBlockAndUpdate(at, Blocks.STONE.defaultBlockState()));
            return top;
        });
        singleplayer
                .getServer()
                .runOnServer(server -> player(server).teleportTo(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5));
        ClientWait.arrived(context, singleplayer.getServer());
        ClientWait.chunksAround(context, feet.getX(), feet.getZ(), 2);
        return feet;
    }

    /** Puts the Mole {@code down} blocks under {@code feet} and {@code south} of it, and wrecks it. */
    public static void wreck(TestSingleplayerContext singleplayer, BlockPos feet, int south, int down) {
        singleplayer.getServer().runOnServer(server -> {
            PodEntity mole = mole(server);
            mole.setPos(feet.getX() + 0.5, feet.getY() - down, feet.getZ() + 0.5 + south);
            mole.damageHull(mole.maxHull());
        });
    }
}
