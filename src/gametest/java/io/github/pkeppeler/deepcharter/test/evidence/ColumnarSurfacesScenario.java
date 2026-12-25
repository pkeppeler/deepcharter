package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.gen.AirFaceLiningFeature;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ColumnarScene;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Evidence scenario "columnar-surfaces" (#504): layer 3's rock where it is open, by lamp. A generated cavern's wall,
 * a shaft cut through solid basalt with ore in it, that shaft flooded, the thin rock between two shafts, a shaft in
 * the Spore Fields, and a shaft down through layer 3's floor into layer 4's top. It logs the faces each view's rock
 * is drawn with.
 */
public class ColumnarSurfacesScenario extends EvidenceScenario {
    private static final Logger LOGGER = LoggerFactory.getLogger(ColumnarSurfacesScenario.class);
    /** Blocks round a view's camera whose faces are counted. */
    private static final int COUNTED = 24;
    /** The staged rock: half its width, and its height. */
    private static final int HALF = 8;

    private static final int TALL = 20;
    /** Blocks between the camera and the cave's wall, and the columns of its middle 25 cells that must face it. */
    private static final int DISTANCE = 6;

    private static final int LEAST_WALL = 12;
    private static final int SEARCH = 40;

    @Override
    protected String name() {
        return "columnar-surfaces";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            TestServerContext server = singleplayer.getServer();
            ClientChecks.withHudHidden(context, () -> shoot(context, server));
        }
    }

    private void shoot(ClientGameTestContext context, TestServerContext server) {
        BlockPos corner = server.computeOnServer(
                minecraftServer -> ColumnarScene.corner(TestLayers.level(minecraftServer, ColumnarScene.LAYER)));
        ColumnarScene.look(context, server, Vec3.atCenterOf(corner), Vec3.atCenterOf(corner.east()));
        Vec3[] cave = server.computeOnServer(
                minecraftServer -> caveWall(TestLayers.level(minecraftServer, ColumnarScene.LAYER), corner));
        lamp(server, cave[0]);
        view(context, server, "cave", cave[0], cave[1]);

        BlockPos foot = corner.offset(HALF, 0, HALF);
        server.runOnServer(minecraftServer -> shaft(TestLayers.level(minecraftServer, ColumnarScene.LAYER), foot));
        Vec3 inShaft = Vec3.atBottomCenterOf(foot).add(0.9, 5.6, -0.9);
        lamp(server, inShaft);
        view(context, server, "shaft-wall", inShaft, Vec3.atCenterOf(foot).add(-2, 4.6, 1.2));
        view(
                context,
                server,
                "shaft-up",
                Vec3.atBottomCenterOf(foot).add(0.6, 1.6, 0.6),
                Vec3.atCenterOf(foot.above(9)));
        thinRock(context, server, foot);
        server.runOnServer(minecraftServer -> {
            ServerLevel level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
            for (BlockPos pos : BlockPos.betweenClosed(foot.offset(-1, 0, -1), foot.offset(1, 7, 1))) {
                if (level.getBlockState(pos).isAir()) {
                    level.setBlock(
                            pos, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
            }
        });
        view(context, server, "flooded", inShaft, Vec3.atCenterOf(foot).add(-2, 4.6, 1.2));
        BlockPos lower = server.computeOnServer(minecraftServer -> {
            ServerLevel level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
            BlockPos at = foot.atY(ColumnarScene.sporeFields(level));
            shaft(level, at);
            return at;
        });
        Vec3 inSpores = Vec3.atBottomCenterOf(lower).add(0.9, 5.6, -0.9);
        lamp(server, inSpores);
        view(
                context,
                server,
                "shaft-spore-fields",
                inSpores,
                Vec3.atCenterOf(lower).add(-2, 4.6, 1.2));
        seam(context, server, corner);
    }

    /** A second shaft beside the first, one block of rock between them, with a window through it. */
    private void thinRock(ClientGameTestContext context, TestServerContext server, BlockPos foot) {
        server.runOnServer(minecraftServer -> {
            ServerLevel level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
            ColumnarScene.fill(level, foot.offset(-5, 0, -1), foot.offset(-3, TALL - 6, 1), Blocks.AIR);
            ColumnarScene.fill(level, foot.offset(-2, 5, 0), foot.offset(-2, 6, 0), Blocks.AIR);
            level.setBlock(foot.offset(-4, 7, 0), ColumnarScene.lamp(), Block.UPDATE_CLIENTS);
        });
        view(
                context,
                server,
                "thin-rock",
                Vec3.atBottomCenterOf(foot).add(1.1, 5.9, 0.8),
                Vec3.atCenterOf(foot).add(-2, 5, 0));
    }

    /** Layer 3's floor from inside a shaft cut down through it: basalt, the crust, and layer 4's beds. */
    private void seam(ClientGameTestContext context, TestServerContext server, BlockPos corner) {
        BlockPos floor = server.computeOnServer(minecraftServer -> {
            ServerLevel level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
            LayerChain.Band band = TestLayers.band(level, ColumnarScene.LAYER);
            BlockPos at = corner.atY(band.minY());
            ColumnarScene.fill(level, at.offset(-2, -14, -2), at.offset(2, 10, 2), Blocks.AIR);
            return at;
        });
        Vec3 eye = Vec3.atBottomCenterOf(floor).add(1.6, 8, 1.6);
        lamp(server, eye);
        lamp(server, eye.add(-1, -10, -1));
        view(context, server, "seam-to-layer-4", eye, Vec3.atCenterOf(floor).add(-2.5, -2, -2.5));
    }

    /** Solid basalt with ore through it, and a three-block shaft down its middle, as a drill leaves one. */
    private static void shaft(ServerLevel level, BlockPos foot) {
        ColumnarScene.fill(
                level, foot.offset(-HALF, -2, -HALF), foot.offset(HALF, TALL, HALF), LayerBlocks.BASALT_CORE);
        for (BlockPos pos : BlockPos.betweenClosed(foot.offset(-3, -1, -3), foot.offset(3, TALL - 6, 3))) {
            if (Math.floorMod(pos.getX() * 7 + pos.getY() * 5 + pos.getZ() * 11, 23) == 0) {
                level.setBlock(pos, ColumnarScene.ore(), Block.UPDATE_CLIENTS);
            }
        }
        ColumnarScene.fill(level, foot.offset(-1, 0, -1), foot.offset(1, TALL - 6, 1), Blocks.AIR);
    }

    private static void lamp(TestServerContext server, Vec3 at) {
        server.runOnServer(minecraftServer -> TestLayers.level(minecraftServer, ColumnarScene.LAYER)
                .setBlock(BlockPos.containing(at), ColumnarScene.lamp(), Block.UPDATE_ALL));
    }

    /** An eye in a cavern and the generated wall it looks at. */
    private static Vec3[] caveWall(ServerLevel level, BlockPos near) {
        LayerChain.Band band = TestLayers.band(level, ColumnarScene.LAYER);
        for (int ring = 0; ring <= SEARCH; ring += 2) {
            for (int x = -ring; x <= ring; x += 2) {
                for (int z = -ring; z <= ring; z += 2) {
                    if (Math.max(Math.abs(x), Math.abs(z)) != ring) {
                        continue;
                    }
                    for (int y = band.minY() + 8; y < band.maxY() - 8; y++) {
                        Vec3[] found = wallFrom(level, new BlockPos(near.getX() + x, y, near.getZ() + z));
                        if (found != null) {
                            return found;
                        }
                    }
                }
            }
        }
        throw new AssertionError("no cavern of layer 3 with a wall in view within " + SEARCH + " blocks of " + near);
    }

    private static Vec3 @Nullable [] wallFrom(ServerLevel level, BlockPos eye) {
        for (Direction way : Direction.Plane.HORIZONTAL) {
            int run = 0;
            while (run < DISTANCE && open(level, eye.relative(way, run))) {
                run++;
            }
            BlockPos wall = eye.relative(way, run);
            if (run < DISTANCE || open(level, wall)) {
                continue;
            }
            Direction across = way.getClockWise();
            int rock = 0;
            for (int side = -2; side <= 2; side++) {
                for (int up = -2; up <= 2; up++) {
                    BlockPos cell = wall.relative(across, side).above(up);
                    if (level.getBlockState(cell).is(LayerBlocks.COLUMNAR_BASALT)
                            && open(level, cell.relative(way.getOpposite()))) {
                        rock++;
                    }
                }
            }
            if (rock >= LEAST_WALL) {
                return new Vec3[] {Vec3.atCenterOf(eye), Vec3.atCenterOf(wall).add(0, -0.8, 0)};
            }
        }
        return null;
    }

    private static boolean open(ServerLevel level, BlockPos pos) {
        return AirFaceLiningFeature.isOpen(level.getBlockState(pos));
    }

    private void view(ClientGameTestContext context, TestServerContext server, String name, Vec3 eye, Vec3 target) {
        ColumnarScene.look(context, server, eye, target);
        ColumnarScene.Faces faces =
                context.computeOnClient(client -> ColumnarScene.faces(client, BlockPos.containing(eye), COUNTED));
        LOGGER.info("[columnar] {}: {}", name, faces);
        frame(context);
        screenshot(context, name);
    }
}
