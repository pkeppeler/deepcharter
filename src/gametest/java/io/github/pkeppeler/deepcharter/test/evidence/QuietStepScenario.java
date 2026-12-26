package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.RockTint;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ColumnarScene;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** TEMPORARY (#2511): a dug shaft through the 64 rows where the Spore Fields give way to the Quiet. */
public class QuietStepScenario extends EvidenceScenario {
    private static final int[] CASTS = {0x8C8CA4, 0x7886B6, 0x767CC0};
    private static final String[] NAMES = {"today", "grey", "violet"};
    private static final int HALF = 48;
    private static final int STEP = 4;

    @Override
    protected String name() {
        return "quiet-step";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            TestServerContext server = singleplayer.getServer();
            ClientChecks.withHudHidden(context, () -> {
                BlockPos at = server.computeOnServer(minecraftServer -> {
                    ServerLevel level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
                    int edge = Zones.span(TestLayers.band(level, ColumnarScene.LAYER), ColumnarScene.SPORE_FIELDS)
                            .low();
                    BlockPos middle =
                            ColumnarScene.corner(level).offset(24, 0, 24).atY(edge);
                    ColumnarScene.fill(
                            level,
                            middle.offset(-4, -HALF - 6, -2),
                            middle.offset(4, HALF + 6, 6),
                            LayerBlocks.BASALT_CORE);
                    ColumnarScene.fill(
                            level, middle.offset(-2, -HALF - 4, 0), middle.offset(2, HALF + 4, 4), Blocks.AIR);
                    // The same light every STEP rows, so no band in a still comes from the lamps.
                    for (int up = -HALF - 4; up <= HALF + 4; up += STEP) {
                        level.setBlock(middle.offset(0, up, 1), ColumnarScene.lamp(), Block.UPDATE_ALL);
                    }
                    return middle;
                });
                Vec3 centre = Vec3.atCenterOf(at);
                ColumnarScene.look(context, server, centre.add(0, 4, -0.3), centre.add(0, -12, 4.4));
                each(context, server, "down");
                for (int row = HALF - STEP / 2; row > -HALF; row -= STEP) {
                    // The face at z + 5 is four blocks from the eye, so STEP rows are a known share of the picture.
                    ColumnarScene.look(context, server, centre.add(0, row - 0.5, 0.5), centre.add(0, row - 0.5, 4.5));
                    each(context, server, "strip" + String.format("%03d", HALF - row));
                }
            });
        }
    }

    private void each(ClientGameTestContext context, TestServerContext server, String view) {
        for (int i = 0; i < CASTS.length; i++) {
            int rgb = CASTS[i];
            server.runOnServer(minecraftServer -> RockTint.previewQuiet(rgb));
            context.runOnClient(client -> client.levelExtractor.allChanged());
            context.waitTicks(5);
            ClientWait.worldDrawn(context);
            frame(context);
            screenshot(context, view + "-" + NAMES[i]);
        }
    }
}
