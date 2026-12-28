package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.ore.SlagBrickBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.UpgradeTerminalClientTest;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "fused-lining" (#715): the liner's page on the upgrade terminal, with what lava does to a lining
 * deep down, and a wall in layer 5 of which the left half is plain slag brick and the right half fused.
 */
public class FusedLiningScenario extends EvidenceScenario {
    private static final int[] WIDE = {854, 480};
    /** A window whose GUI is 320 x 240. */
    private static final int[] NARROW = {640, 480};

    private static final int LAYER = 5;
    private static final int X = 4500;
    private static final int Z = 4800;
    private static final int FLOOR_Y = TestLayers.worldY(LAYER, 60);
    private static final int RADIUS = 4;
    private static final int HEIGHT = 4;
    private static final float FACING_NORTH = 180f;

    @Override
    protected String name() {
        return "fused-lining";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            UpgradeTerminalClientTest.Scene scene =
                    singleplayer.getServer().computeOnServer(UpgradeTerminalClientTest::setUp);
            linerPage(context, scene, WIDE, "fused-lining-terminal");
            linerPage(context, scene, NARROW, "fused-lining-terminal-320");
            context.getInput().resizeWindow(WIDE[0], WIDE[1]);

            singleplayer.getServer().runOnServer(server -> {
                ServerLevel level = TestLayers.level(server, LAYER);
                build(level);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.CREATIVE);
                player.teleportTo(level, X, FLOOR_Y, Z + 0.5, Set.of(), FACING_NORTH, 0f, true);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), LAYER, X, Z, RADIUS);
            ClientWait.arrived(context, singleplayer.getServer());
            context.waitTicks(40);
            context.runOnClient(client -> {
                TransmissionOverlay.reset();
                client.gui.toastManager().clear();
                client.gui.hud.getChat().clearMessages(false);
                if (ObjectiveHud.shown(client).isPresent()) {
                    ObjectiveHud.toggle();
                }
            });
            context.waitTicks(5);
            frame(context);
            screenshot(context, "fused-lining-wall");
        }
    }

    private void linerPage(
            ClientGameTestContext context, UpgradeTerminalClientTest.Scene scene, int[] window, String still) {
        context.getInput().resizeWindow(window[0], window[1]);
        context.waitTicks(3);
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.terminal())));
        ClientWait.screen(context, UpgradeScreen.class);
        UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
        context.runOnClient(client -> UpgradeShown.reveal(screen, ComponentTrack.LINER));
        context.clickScreenButton("LINER  T0");
        ClientWait.until(
                context,
                "the liner's page",
                client -> UpgradeShown.isChosen(screen, ComponentTrack.LINER)
                        && screen.typewriter().done());
        context.runOnClient(client -> client.gui.toastManager().clear());
        if (window == WIDE) {
            screenshot(context, still);
        } else {
            resizedStill(context, still);
        }
        context.runOnClient(client -> client.gui.setScreen(null));
        ClientWait.until(context, "the terminal closed", client -> client.gui.screen() == null);
    }

    /** A lit room whose north wall is plain brick west of the middle and fused brick east of it. */
    private static void build(ServerLevel level) {
        BlockPos feet = new BlockPos(X, FLOOR_Y, Z);
        RoomCarver.carve(
                level,
                feet.offset(-RADIUS - 1, -1, -RADIUS - 1),
                feet.offset(RADIUS, HEIGHT + 1, RADIUS + 1),
                Blocks.STONE.defaultBlockState());
        RoomCarver.carve(
                level,
                feet.offset(-RADIUS, 0, -RADIUS),
                feet.offset(RADIUS - 1, HEIGHT, RADIUS),
                Blocks.AIR.defaultBlockState());
        for (BlockPos pos :
                BlockPos.betweenClosed(feet.offset(-RADIUS, 0, -RADIUS), feet.offset(RADIUS - 1, HEIGHT, -RADIUS))) {
            level.setBlock(
                    pos,
                    SlagBrick.BLOCK.defaultBlockState().setValue(SlagBrickBlock.FUSED, pos.getX() >= X),
                    Block.UPDATE_CLIENTS);
        }
        for (int x : new int[] {-3, 2}) {
            level.setBlock(feet.offset(x, 2, -1), Blocks.LIGHT.defaultBlockState(), Block.UPDATE_ALL);
        }
    }
}
