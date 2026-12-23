package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.hangar.WreckMarkerHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.WaypointsScreen;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.WreckMarkerScene;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "wreck-marker" (#2262): the player's Mole lies wrecked 80 blocks under the town and 30 south. The
 * line under the objective line points the way facing toward it, away from it and sideways, and through a full turn on
 * the spot; then from a pod's seat, from under the wreck, over the last ten blocks with the wreck in the light, and
 * inside layer 1.
 */
public class WreckMarkerScenario extends EvidenceScenario {
    private static final int SOUTH_OF_PLAYER = 30;
    private static final int DOWN = 80;
    private static final int IN_LAYER_ACROSS = 20;

    /** How far off the wreck the player stands for its last blocks. */
    private static final int LAST_BLOCKS = 8;

    /** How far under the wreck the player stands to see it above. */
    private static final int UNDER = 30;

    private static final float SOUTH = 0f;
    private static final float WEST = 90f;
    private static final float NORTH = 180f;
    private static final int TURN_FRAMES = 48;

    @Override
    protected String name() {
        return "wreck-marker";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            WreckMarkerScene.platform(context, singleplayer);
            BlockPos town = singleplayer
                    .getServer()
                    .computeOnServer(server -> Colony.anchor(server, ColonyAnchor.CONTRACT_TERMINAL)
                            .orElseThrow()
                            .south(10));
            stand(context, singleplayer, town, SOUTH, 0f);
            WreckMarkerScene.wreck(singleplayer, town, SOUTH_OF_PLAYER, DOWN);
            ClientWait.until(
                    context,
                    "the wreck's marker",
                    client -> WreckMarkerHud.target(client).isPresent());
            quiet(context);

            still(context, "wreck-marker-toward", SOUTH);
            still(context, "wreck-marker-away", NORTH);
            still(context, "wreck-marker-sideways", WEST);
            list(context);
            for (int step = 0; step <= TURN_FRAMES; step++) {
                look(context, WEST + 360f * step / TURN_FRAMES, 0f);
                tickFrames(context, 1);
            }

            seat(context, singleplayer);
            still(context, "wreck-marker-seated", WEST);
            singleplayer
                    .getServer()
                    .runOnServer(server -> WreckMarkerScene.player(server).stopRiding());

            BlockPos wreck = town.offset(0, -DOWN, SOUTH_OF_PLAYER);
            room(singleplayer, wreck.north(LAST_BLOCKS), wreck);
            // Level, so the wreck lies under the crosshair and its cross stands on it.
            stand(context, singleplayer, wreck.north(LAST_BLOCKS), SOUTH, 0f);
            still(context, "wreck-marker-last-blocks", SOUTH);

            BlockPos under = wreck.below(UNDER).north(IN_LAYER_ACROSS);
            room(singleplayer, under, under);
            stand(context, singleplayer, under, SOUTH, 0f);
            still(context, "wreck-marker-above", SOUTH);

            BlockPos layer = new BlockPos(town.getX(), LAYER_ROOM_Y, town.getZ());
            room(singleplayer, layer, layer.south(IN_LAYER_ACROSS));
            stand(context, singleplayer, layer, SOUTH, 0f);
            singleplayer.getServer().runOnServer(server -> {
                BlockPos at = layer.south(IN_LAYER_ACROSS);
                WreckMarkerScene.mole(server).setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            });
            ClientWait.until(
                    context,
                    "the marker to the wreck in the layer",
                    client -> WreckMarkerHud.target(client)
                            .filter(target -> target.level())
                            .isPresent());
            // Coming down into a layer is radioed: wait it out, then face across the way to the wreck.
            quiet(context);
            still(context, "wreck-marker-in-layer", WEST);
        }
    }

    /** The waypoint list from where the player stands: shown, switched off, the view without the line, and on again. */
    private void list(ClientGameTestContext context) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, WaypointsScreen.class);
        context.waitTicks(10); // tick-wait: the screen draws
        screenshot(context, "waypoints-shown");
        context.clickScreenButton("screen.deepcharter.waypoints.hide");
        ClientWait.until(
                context,
                "the row switched off",
                client -> !WreckMarkerHud.waypoints().getFirst().shown());
        context.waitTicks(3); // tick-wait: the switch is laid out again
        screenshot(context, "waypoints-hidden");
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the list closed", client -> client.gui.screen() == null);
        still(context, "wreck-marker-switched-off", WEST);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, WaypointsScreen.class);
        context.clickScreenButton("screen.deepcharter.waypoints.show");
        ClientWait.until(
                context,
                "the row switched on",
                client -> WreckMarkerHud.waypoints().getFirst().shown());
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the list closed", client -> client.gui.screen() == null);
    }

    private void still(ClientGameTestContext context, String name, float yaw) {
        float pitch =
                context.computeOnClient(client -> ClientSession.player(client).getXRot());
        look(context, yaw, pitch);
        clearText(context);
        tickFrames(context, 4);
        screenshot(context, name);
    }

    private static void stand(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos at, float yaw, float pitch) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = WreckMarkerScene.player(server);
            player.teleportTo(
                    server.overworld(),
                    at.getX() + 0.5,
                    at.getY(),
                    at.getZ() + 0.5,
                    java.util.Set.of(),
                    yaw,
                    pitch,
                    true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        context.waitTicks(20); // tick-wait: the light and the blocks round the new place reach the frame
    }

    /** Carves a lit room that holds both places, with a floor under them. */
    private static void room(TestSingleplayerContext singleplayer, BlockPos from, BlockPos to) {
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel level = server.overworld();
            int minZ = Math.min(from.getZ(), to.getZ()) - 3;
            int maxZ = Math.max(from.getZ(), to.getZ()) + 3;
            RoomCarver.carve(
                    level, from.getX() - 4, from.getX() + 4, from.getY(), from.getY() + 5, minZ, maxZ, Blocks.AIR);
            for (BlockPos at : BlockPos.betweenClosed(
                    from.getX() - 4, from.getY() - 1, minZ, from.getX() + 4, from.getY() - 1, maxZ)) {
                level.setBlockAndUpdate(at, Blocks.STONE.defaultBlockState());
            }
            for (int z = minZ; z <= maxZ; z += 4) {
                level.setBlockAndUpdate(
                        new BlockPos(from.getX() - 4, from.getY() + 2, z), Blocks.GLOWSTONE.defaultBlockState());
                level.setBlockAndUpdate(
                        new BlockPos(from.getX() + 4, from.getY() + 2, z), Blocks.GLOWSTONE.defaultBlockState());
            }
        });
    }

    private static void seat(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = WreckMarkerScene.player(server);
            PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
            pod.setPos(player.getX(), player.getY(), player.getZ());
            player.level().addFreshEntity(pod);
            player.startRiding(pod);
        });
        ClientWait.until(
                context,
                "the player to be seated",
                client -> CockpitHud.seated(client).isPresent());
        quiet(context);
    }

    private static void look(ClientGameTestContext context, float yaw, float pitch) {
        context.runOnClient(client -> {
            ClientSession.player(client).setYRot(yaw);
            ClientSession.player(client).setXRot(pitch);
        });
    }

    /** Waits out the transmissions that founding and boarding fire, then clears the text on screen. */
    private static void quiet(ClientGameTestContext context) {
        for (int round = 0; round < 10; round++) {
            context.runOnClient(client -> TransmissionOverlay.reset());
            context.waitTicks(20); // tick-wait: the transmissions arrive over several seconds
        }
        clearText(context);
    }

    private static void clearText(ClientGameTestContext context) {
        context.runOnClient(client -> {
            client.gui.toastManager().clear();
            client.gui.hud.getChat().clearMessages(false);
            client.gui.hud.setOverlayMessage(Component.empty(), false);
        });
    }
}
