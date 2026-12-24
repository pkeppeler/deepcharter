package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.hangar.WreckMarkerHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.ui.WaypointsScreen;
import io.github.pkeppeler.deepcharter.client.waypoint.ClientWaypoints;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveLine;
import io.github.pkeppeler.deepcharter.handbook.ObjectivePayload;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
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

    /** Kills the player and brings them back, in creative as they were. */
    public static void dieAndRespawn(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        LocalPlayer dead = context.computeOnClient(ClientSession::player);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            player.setGameMode(GameType.SURVIVAL);
            player.kill(player.level());
            if (!player.isDeadOrDying()) {
                throw new AssertionError("the player should be dead");
            }
            player.connection.handleClientCommand(
                    new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        });
        ClientWait.until(
                context,
                "the player back",
                client -> client.player != null && client.player != dead && client.player.isAlive());
        context.runOnClient(client -> client.gui.setScreen(null));
        singleplayer.getServer().runOnServer(server -> player(server).setGameMode(GameType.CREATIVE));
    }

    /** Teleports the player to the middle of the block {@code at}, facing {@code yaw} and {@code pitch}. */
    public static void face(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos at, float yaw, float pitch) {
        singleplayer
                .getServer()
                .runOnServer(server -> player(server)
                        .teleportTo(
                                server.overworld(),
                                at.getX() + 0.5,
                                at.getY(),
                                at.getZ() + 0.5,
                                Set.of(),
                                yaw,
                                pitch,
                                true));
        ClientWait.arrived(context, singleplayer.getServer());
    }

    /**
     * Sends the player an objective line that points at {@code target}, as the lines of a hook-up do at their wreck.
     * It stands until the server's own line changes.
     */
    public static void objectiveAt(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, String words, BlockPos target) {
        singleplayer
                .getServer()
                .runOnServer(server -> ServerPlayNetworking.send(
                        player(server),
                        new ObjectivePayload(
                                Optional.of(new ObjectiveLine(Component.literal(words), Optional.of(target))))));
        ClientWait.until(
                context,
                "the objective line saying " + words,
                client -> ObjectiveHud.shown(client)
                        .filter(line -> line.getString().endsWith(words))
                        .isPresent());
    }

    /** Moves the wrecked Mole to {@code to}, and waits until its marker is there. */
    public static void move(ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos to) {
        singleplayer.getServer().runOnServer(server -> {
            PodEntity mole = mole(server);
            // Something to rest on: a wreck falls, and would end up below the place asked for.
            mole.level().setBlockAndUpdate(to.below(), Blocks.STONE.defaultBlockState());
            mole.setPos(to.getX() + 0.5, to.getY(), to.getZ() + 0.5);
        });
        ClientWait.until(
                context,
                "the marker at " + to.toShortString(),
                client -> WreckMarkerHud.target(client)
                        .filter(target -> BlockPos.containing(target.at()).equals(to))
                        .isPresent());
    }

    /** Where the player's loaded Mole is. */
    public static BlockPos molePos(TestSingleplayerContext singleplayer) {
        return singleplayer.getServer().computeOnServer(server -> mole(server).blockPosition());
    }

    /** Seats the player in a new pod where they stand, and waits for the cockpit. */
    // seats-pod: the client test and the recording board a pod that is nobody's Mole
    public static void seat(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
            pod.setPos(player.getX(), player.getY(), player.getZ());
            player.level().addFreshEntity(pod);
            player.startRiding(pod);
        });
        ClientWait.until(
                context,
                "the player to be seated",
                client -> CockpitHud.seated(client).isPresent());
    }

    /** Presses the key that opens the waypoint list where there is no scan, and waits for it. */
    public static void openList(ClientGameTestContext context) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, WaypointsScreen.class);
    }

    /** Presses the same key to close the list. */
    public static void closeList(ClientGameTestContext context) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the key to close the list", client -> client.gui.screen() == null);
    }

    /** Clicks the wreck's switch in the open list, and waits until its row is {@code shown} or hidden. */
    public static void clickSwitch(ClientGameTestContext context, boolean shown) {
        context.clickScreenButton("screen.deepcharter.waypoints." + (shown ? "show" : "hide"));
        ClientWait.until(
                context,
                shown ? "the row switched on" : "the row switched off",
                client -> ClientWaypoints.rows(client).getFirst().shown() == shown);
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
