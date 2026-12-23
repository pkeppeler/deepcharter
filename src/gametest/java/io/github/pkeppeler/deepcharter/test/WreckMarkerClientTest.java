package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.hangar.WreckMarkerHud;
import io.github.pkeppeler.deepcharter.client.market.AccountHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.ui.PlaceMarker;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.WreckMarkerScene;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Client GameTest for #2262: the marker toward the player's wrecked Mole is drawn on foot and in a pod, points at a
 * wreck behind them, says UP for one above, stays off the crosshair, the cockpit and the rest of the HUD at the
 * narrowest GUI, stays after a respawn, comes back after the world is reopened and goes when the Mole is restored.
 */
public class WreckMarkerClientTest implements FabricClientGameTest {
    private static final int NARROW_WIDTH = 320;
    private static final int NARROW_HEIGHT = 240;

    /** Blocks from the player south to the wreck, and down to it. */
    private static final int ACROSS = 20;

    private static final int DOWN = 40;

    /** The most GUI pixels between the icon and its label, so the two read as one thing. */
    private static final int LABEL_REACH = 30;

    private static final float SOUTH = 0f;
    private static final float NORTH = 180f;

    /** Degrees down to the wreck from the eye: atan of its drop over its distance, the eye counted in. */
    private static final float AT_WRECK = 63.5f;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        TestWorldSave save;
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(context, "the world", client -> client.player != null && client.level != null);
            BlockPos ground = WreckMarkerScene.platform(context, singleplayer);
            context.runOnClient(
                    client -> require(WreckMarkerHud.target(client).isEmpty(), "a Mole that works is not marked"));
            WreckMarkerScene.wreck(singleplayer, ground, ACROSS, DOWN);
            ClientWait.until(
                    context,
                    "the wreck's marker",
                    client -> WreckMarkerHud.target(client).isPresent());

            dieAndRespawn(context, singleplayer);

            look(context, singleplayer, ground, NORTH, 0f);
            context.runOnClient(client -> {
                PlaceMarker.Target target = WreckMarkerHud.target(client).orElseThrow();
                require(target.across() == ACROSS, "across is " + ACROSS + ", got " + target.across());
                require(Math.abs(target.rise() + DOWN) <= 1, "the wreck is " + DOWN + " down, got " + target.rise());
                require(marker(client).pointer(), "a wreck behind is shown by a pointer");
                checkClear(client, "behind");
            });
            context.takeScreenshot("wreck-marker-behind");

            look(context, singleplayer, ground, SOUTH, AT_WRECK - 14f);
            context.runOnClient(client -> {
                require(!marker(client).pointer(), "a wreck in view is marked where it is");
                checkClear(client, "in view");
            });
            context.takeScreenshot("wreck-marker-in-view");

            look(context, singleplayer, ground, SOUTH, AT_WRECK);
            context.runOnClient(client -> {
                require(marker(client).pointer(), "a wreck under the crosshair is pointed at from beside it");
                checkClear(client, "under the crosshair");
            });
            context.takeScreenshot("wreck-marker-crosshair");

            seatInAPod(context, singleplayer);
            context.runOnClient(client -> {
                require(CockpitHud.seated(client).isPresent(), "the cockpit is up");
                checkClear(client, "seated");
            });
            for (float yaw : new float[] {SOUTH, 90f, NORTH, 270f}) {
                for (float pitch : new float[] {-60f, 0f, 30f, AT_WRECK, 89f}) {
                    singleplayer.getServer().runOnServer(server -> {
                        ServerPlayer player = player(server);
                        player.setYRot(yaw);
                        player.setXRot(pitch);
                        player.connection.teleport(player.getX(), player.getY(), player.getZ(), yaw, pitch);
                    });
                    context.runOnClient(client -> {
                        ClientSession.player(client).setYRot(yaw);
                        ClientSession.player(client).setXRot(pitch);
                    });
                    context.waitTicks(3);
                    context.runOnClient(client -> checkClear(client, "seated, yaw " + yaw + " pitch " + pitch));
                }
            }
            context.takeScreenshot("wreck-marker-seated");

            BlockPos below = ground.below(DOWN * 2);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = player(server);
                player.stopRiding();
                room(player.level(), below);
                player.teleportTo(below.getX() + 0.5, below.getY(), below.getZ() + 0.5);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            context.waitTicks(10);
            context.runOnClient(client -> {
                PlaceMarker.Target target = WreckMarkerHud.target(client).orElseThrow();
                require(target.rise() > 0, "the wreck is above, got " + target.rise());
                require(
                        target.distance().getString().contains("UP " + target.rise() + " m"),
                        "it says UP: " + target.distance().getString());
                checkClear(client, "below the wreck");
            });
            context.takeScreenshot("wreck-marker-up");
            save = singleplayer.getWorldSave();
        }

        try (TestSingleplayerContext reopened = save.open()) {
            ClientWait.until(
                    context,
                    "the marker after a restart",
                    client -> WreckMarkerHud.target(client).isPresent());
            reopened.getServer().runOnServer(server -> {
                PodEntity mole = WreckMarkerScene.mole(server);
                Wrecks.restore(mole, mole.maxHull());
            });
            ClientWait.until(
                    context,
                    "the marker to go with the restore",
                    client -> WreckMarkerHud.target(client).isEmpty());
        }
    }

    /** The marker is still there after a death and a respawn; leaves the player in creative. */
    private static void dieAndRespawn(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            player.setGameMode(GameType.SURVIVAL);
            player.kill(player.level());
            require(player.isDeadOrDying(), "the player should be dead");
            player.connection.handleClientCommand(
                    new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        });
        ClientWait.until(
                context,
                "the player back, with the marker",
                client -> client.player != null
                        && client.player.isAlive()
                        && WreckMarkerHud.target(client).isPresent());
        context.runOnClient(client -> client.gui.setScreen(null));
        singleplayer.getServer().runOnServer(server -> player(server).setGameMode(GameType.CREATIVE));
    }

    private static void look(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos at, float yaw, float pitch) {
        singleplayer
                .getServer()
                .runOnServer(server -> player(server)
                        .teleportTo(
                                server.overworld(),
                                at.getX() + 0.5,
                                at.getY(),
                                at.getZ() + 0.5,
                                java.util.Set.of(),
                                yaw,
                                pitch,
                                true));
        ClientWait.arrived(context, singleplayer.getServer());
        context.waitTicks(5);
    }

    private static void seatInAPod(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            PodEntity pod = PodRegistry.POD.create(player.level(), EntitySpawnReason.COMMAND);
            if (pod == null) {
                throw new AssertionError("no pod to sit in");
            }
            pod.setPos(player.getX(), player.getY(), player.getZ());
            player.level().addFreshEntity(pod);
            player.startRiding(pod);
        });
        ClientWait.until(
                context,
                "the player to be seated",
                client -> CockpitHud.seated(client).isPresent());
    }

    private static void room(ServerLevel level, BlockPos floor) {
        for (BlockPos at : BlockPos.betweenClosed(floor.offset(-1, 0, -1), floor.offset(1, 2, 1))) {
            level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
        }
        level.setBlockAndUpdate(floor.below(), Blocks.STONE.defaultBlockState());
    }

    private static PlaceMarker.Placed marker(net.minecraft.client.Minecraft client) {
        return WreckMarkerHud.placed(
                        client,
                        client.getWindow().getGuiScaledWidth(),
                        client.getWindow().getGuiScaledHeight())
                .orElseThrow(() -> new AssertionError("no marker is drawn"));
    }

    /**
     * At the window's own GUI and at the narrowest one, the marker is drawn with its label, on the screen, and covers
     * neither the crosshair, the cockpit nor anything else of the HUD.
     */
    private static void checkClear(net.minecraft.client.Minecraft client, String when) {
        int[][] sizes = {
            {client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()},
            {NARROW_WIDTH, NARROW_HEIGHT}
        };
        for (int[] size : sizes) {
            String at = when + " at " + size[0] + "x" + size[1];
            PlaceMarker.Placed placed = WreckMarkerHud.placed(client, size[0], size[1])
                    .orElseThrow(() -> new AssertionError("no marker " + at));
            List<HudKeepClear.Rect> parts = new ArrayList<>(List.of(placed.icon()));
            parts.add(placed.label().orElseThrow(() -> new AssertionError("no label " + at)));
            require(
                    gap(placed.icon(), parts.getLast()) <= LABEL_REACH,
                    at + ": the label " + parts.getLast() + " strays from its icon " + placed.icon());
            List<HudKeepClear.Rect> avoid = new ArrayList<>(WreckMarkerHud.avoid(client, size[0], size[1]));
            avoid.add(AccountHud.crosshair(size[0], size[1]));
            avoid.addAll(CockpitHud.covers(client, size[0], size[1]));
            for (HudKeepClear.Rect part : parts) {
                require(
                        part.x() >= 0 && part.y() >= 0 && part.right() <= size[0] && part.bottom() <= size[1],
                        at + ": " + part + " runs off the screen");
                for (HudKeepClear.Rect other : avoid) {
                    require(!part.overlaps(other), at + ": " + part + " covers " + other);
                }
            }
        }
    }

    /** The pixels between two rects, on the worse axis; 0 when they touch or cross. */
    private static int gap(HudKeepClear.Rect a, HudKeepClear.Rect b) {
        int across = Math.max(a.x() - b.right(), b.x() - a.right());
        int down = Math.max(a.y() - b.bottom(), b.y() - a.bottom());
        return Math.max(0, Math.max(across, down));
    }

    private static ServerPlayer player(MinecraftServer server) {
        return WreckMarkerScene.player(server);
    }
}
