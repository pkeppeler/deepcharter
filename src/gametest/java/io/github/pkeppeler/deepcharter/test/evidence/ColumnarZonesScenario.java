package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ColumnarScene;
import io.github.pkeppeler.deepcharter.test.support.ColumnarScene.CaveWall;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "columnar-zones" (#2485, #2494): in each zone of layer 3, a generated cavern's wall, the mouth of a
 * shaft dug into it, where dug rock and the generated lining stand side by side, and the same mouth from inside the
 * shaft; then a slab and a stair set against dug rock, seen down the groove between its columns. All by lamp.
 */
public class ColumnarZonesScenario extends EvidenceScenario {
    private static final List<String> ZONES = List.of("garden", "spore-fields", "quiet");
    /** Rows kept clear of a zone's contacts, half the longest one's. */
    private static final int CLEAR = 32;

    private static final int SHAFT_LENGTH = 9;

    @Override
    protected String name() {
        return "columnar-zones";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            TestServerContext server = singleplayer.getServer();
            ClientChecks.withHudHidden(context, () -> {
                BlockPos corner = server.computeOnServer(minecraftServer ->
                        ColumnarScene.corner(TestLayers.level(minecraftServer, ColumnarScene.LAYER)));
                for (int zone = 0; zone < ZONES.size(); zone++) {
                    zone(context, server, corner, zone);
                }
                partialBlocks(context, server, corner);
            });
        }
    }

    private void zone(ClientGameTestContext context, TestServerContext server, BlockPos corner, int zone) {
        String name = ZONES.get(zone);
        CaveWall cave = server.computeOnServer(minecraftServer -> {
            ServerLevel level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
            Zones.Span rows = Zones.span(TestLayers.band(level, ColumnarScene.LAYER), zone);
            CaveWall found = ColumnarScene.caveWall(level, corner, rows.low() + CLEAR, rows.high() - CLEAR);
            level.setBlock(found.eye(), ColumnarScene.lamp(), Block.UPDATE_ALL);
            return found;
        });
        Vec3[] wall = cave.view();
        still(context, server, "cavern-" + name, wall[0], wall[1]);

        Direction way = cave.way();
        Direction across = way.getClockWise();
        BlockPos end = cave.wall().relative(way, SHAFT_LENGTH);
        server.runOnServer(minecraftServer -> {
            ServerLevel level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
            ColumnarScene.fill(
                    level,
                    cave.wall().relative(across, -1).below(),
                    end.relative(across).above(),
                    Blocks.AIR);
            level.setBlock(cave.wall().relative(way, 3), ColumnarScene.lamp(), Block.UPDATE_ALL);
        });
        Vec3 mouth = Vec3.atCenterOf(cave.wall());
        Vec3 aside = Vec3.atLowerCornerOf(across.getUnitVec3i());
        Vec3 in = Vec3.atLowerCornerOf(way.getUnitVec3i());
        still(
                context,
                server,
                "mouth-" + name,
                mouth.subtract(in.scale(2.5)).add(aside.scale(0.9)),
                mouth.subtract(aside.scale(1.2)).add(in));
        still(
                context,
                server,
                "shaft-" + name,
                mouth.add(in.scale(5)).add(aside.scale(0.6)),
                mouth.subtract(aside.scale(0.8)));
    }

    /** A slab and a stair, each with dug rock at its side, in the test's room: its lit backdrop shows any gap. */
    private void partialBlocks(ClientGameTestContext context, TestServerContext server, BlockPos corner) {
        BlockPos rock = corner.offset(4, 1, 5);
        server.runOnServer(minecraftServer -> {
            ServerLevel level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
            ColumnarScene.room(level, corner);
            ColumnarScene.fill(level, rock.below(), rock.above(2), LayerBlocks.BASALT_CORE);
            level.setBlock(rock.east(), Blocks.QUARTZ_SLAB.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(
                    rock.west(),
                    Blocks.QUARTZ_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST),
                    Block.UPDATE_CLIENTS);
        });
        Vec3 middle = Vec3.atCenterOf(rock);
        still(context, server, "slab", middle.add(-0.5, 1.1, -1.4), middle.add(0.6, -0.1, 0));
        still(context, server, "stair", middle.add(0.5, 1.1, -1.4), middle.add(-0.6, 0, 0));
    }

    private void still(ClientGameTestContext context, TestServerContext server, String name, Vec3 eye, Vec3 target) {
        ColumnarScene.look(context, server, eye, target);
        frame(context);
        screenshot(context, name);
    }
}
