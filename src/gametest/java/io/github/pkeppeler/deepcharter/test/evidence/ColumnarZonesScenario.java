package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.OreBlock;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.test.ScannerHudTest;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ColumnarScene;
import io.github.pkeppeler.deepcharter.test.support.ColumnarScene.CaveWall;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "columnar-zones" (#2485, #2494): in each zone of layer 3, a generated cavern's wall, the mouth of a
 * shaft dug into it, where dug rock and the generated lining stand side by side, and the same mouth from inside the
 * shaft, and in the lower two the scanner and the explored map there; a cavern's wall across each of the two contacts
 * between zones; then a slab and a stair set against dug rock, seen down the groove between its columns. All by lamp.
 * The Quiet also has its cavern from a pod's seat by the pod's own lamp, and a dug face with each of its ores (#2511).
 */
public class ColumnarZonesScenario extends EvidenceScenario {
    private static final List<String> ZONES = List.of("garden", "spore-fields", "quiet");
    /** Rows kept clear of a zone's contacts, half the longest one's. */
    private static final int CLEAR = 32;

    private static final int SHAFT_LENGTH = 9;
    private static final int LIGHTS_TIER = 4;
    private static final int SCANNER_TIER = 3;
    /** The explored map's zoom, close enough to read a cell's texture. */
    private static final int MAP_SCALE = 8;

    private static final List<OreType> QUIET_ORES = List.of(
            OreType.GOLDIUM,
            OreType.PLATINIUM,
            OreType.EINSTEINIUM,
            OreType.CICATRIUM,
            OreType.FERMIUM,
            OreType.MENDELEVIUM);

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
                    zone(context, singleplayer, corner, zone);
                }
                contact(context, server, corner, ColumnarScene.GARDEN, 12);
                contact(context, server, corner, ColumnarScene.SPORE_FIELDS, 16);
                partialBlocks(context, server, corner);
            });
        }
    }

    private void zone(ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos corner, int zone) {
        TestServerContext server = singleplayer.getServer();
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
        if (zone == ColumnarScene.QUIET) {
            seat(context, server, cave);
            ores(context, server, corner);
        }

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
        if (zone != ColumnarScene.GARDEN) {
            maps(context, singleplayer, name, cave);
        }
    }

    /** The cavern's wall from the seat of a pod, by the pod's own lamp. */
    // seats-pod: the pod hangs in a generated cavern, and nothing is carved after it is boarded
    private void seat(ClientGameTestContext context, TestServerContext server, CaveWall cave) {
        BlockPos seat = cave.eye().relative(cave.way(), 3).below();
        server.runOnServer(minecraftServer -> {
            ServerLevel level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.CREATIVE);
            Vec3 at = Vec3.atBottomCenterOf(seat);
            player.teleportTo(level, at.x, at.y, at.z, Set.of(), cave.way().toYRot(), 0f, true);
        });
        ClientWait.arrived(context, server);
        server.runOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
            pod.setPos(Vec3.atBottomCenterOf(seat));
            pod.setYRot(cave.way().toYRot());
            pod.setNoGravity(true);
            pod.setFuel(100f);
            player.level().addFreshEntity(pod);
            ScannerPods.fit(minecraftServer, player, pod, ComponentTrack.LIGHTS, LIGHTS_TIER);
            if (!player.startRiding(pod)) {
                throw new AssertionError("the player could not mount the pod");
            }
        });
        ClientWait.until(
                context,
                "the client riding a pod",
                client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
        ScanMarksScenario.quiet(context);
        ClientWait.lightSettled(context, server, ColumnarScene.LAYER, seat.getX(), seat.getZ(), 8);
        ClientWait.worldDrawn(context);
        shoot(context, "seat-quiet");
        ScannerHudTest.leavePod(context, server);
        server.runOnServer(minecraftServer -> {
            ServerLevel level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
            level.getEntitiesOfClass(PodEntity.class, new AABB(seat).inflate(4)).forEach(PodEntity::discard);
            for (BlockPos pos : BlockPos.betweenClosed(seat.offset(-3, -3, -3), seat.offset(3, 5, 3))) {
                if (level.getBlockState(pos).is(Blocks.LIGHT)) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
        });
    }

    /** A dug face with each of the Quiet's ores in it. */
    private void ores(ClientGameTestContext context, TestServerContext server, BlockPos corner) {
        BlockPos at = server.computeOnServer(minecraftServer -> {
            ServerLevel level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
            BlockPos here = corner.offset(24, 0, 24).atY(ColumnarScene.middleRow(level, ColumnarScene.QUIET));
            ColumnarScene.fill(level, here.offset(-5, -4, -2), here.offset(5, 4, 8), LayerBlocks.BASALT_CORE);
            ColumnarScene.fill(level, here.offset(-3, -2, 0), here.offset(3, 2, 5), Blocks.AIR);
            for (int i = 0; i < QUIET_ORES.size(); i++) {
                level.setBlock(
                        here.offset(2 - 2 * (i % 3), i < 3 ? 1 : -1, 6),
                        BuiltInRegistries.BLOCK
                                .getValue(QUIET_ORES.get(i).blockId())
                                .defaultBlockState()
                                .setValue(OreBlock.HOST, OreBlock.Host.BASALT_CORE),
                        Block.UPDATE_ALL);
            }
            level.setBlock(here.offset(0, 0, 2), ColumnarScene.lamp(), Block.UPDATE_ALL);
            return here;
        });
        still(context, server, "ores-quiet", Vec3.atCenterOf(at).add(0, 0, 0.6), Vec3.atCenterOf(at.offset(0, 0, 6)));
    }

    /** The shaft and the cavern as a pod in the shaft's mouth scans them, and then as its map remembers them. */
    // seats-pod: the pod is added and boarded here, in a shaft that was lit for the stills before
    private void maps(ClientGameTestContext context, TestSingleplayerContext singleplayer, String name, CaveWall cave) {
        TestServerContext server = singleplayer.getServer();
        BlockPos seat = cave.wall().relative(cave.way(), 4).below();
        server.runOnServer(minecraftServer -> {
            ServerLevel level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
            for (int along = 2; along <= SHAFT_LENGTH; along += 3) {
                level.setBlock(
                        cave.wall().relative(cave.way(), along).below(2), ColumnarScene.ore(), Block.UPDATE_CLIENTS);
            }
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.CREATIVE);
            Vec3 at = Vec3.atBottomCenterOf(seat);
            player.teleportTo(level, at.x, at.y, at.z, Set.of(), cave.way().toYRot(), 0f, true);
        });
        ClientWait.arrived(context, server);
        server.runOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
            pod.setPos(Vec3.atBottomCenterOf(seat));
            pod.setYRot(cave.way().toYRot());
            pod.setNoGravity(true);
            pod.setFuel(100f);
            player.level().addFreshEntity(pod);
            ScannerPods.fit(minecraftServer, player, pod, SCANNER_TIER);
            if (!player.startRiding(pod)) {
                throw new AssertionError("the player could not mount the pod");
            }
        });
        ClientWait.until(
                context,
                "the client riding a pod",
                client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
        context.waitTicks(4 * ScannerTuning.DEFAULT.rescanTicks());
        screen(context, "scanner-" + name, ScannerViewScreen.class);
        ScanMarksScenario.fitMapParts(context, singleplayer);
        screen(context, "map-" + name, ExploredViewScreen.class);
        ScannerHudTest.leavePod(context, server);
    }

    private void screen(ClientGameTestContext context, String name, Class<? extends Screen> view) {
        ScanMarksScenario.quiet(context);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, view);
        if (view == ExploredViewScreen.class) {
            ScanMarksScenario.awaitWholeMap(context);
            context.runOnClient(client ->
                    ClientSession.screen(client, ExploredViewScreen.class).zoomTo(MAP_SCALE));
        }
        context.waitTicks(10);
        shoot(context, name);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the view closed", client -> client.gui.screen() == null);
    }

    /** A cavern's wall across the rows where one zone's colour gives way to the next one's. */
    private void contact(
            ClientGameTestContext context, TestServerContext server, BlockPos corner, int zone, int reach) {
        String name = "contact-" + ZONES.get(zone) + "-" + ZONES.get(zone + 1);
        CaveWall tall = server.computeOnServer(minecraftServer -> {
            ServerLevel level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
            int edge = Zones.span(TestLayers.band(level, ColumnarScene.LAYER), zone)
                    .low();
            CaveWall found = ColumnarScene.tallWall(level, corner.atY(edge), reach);
            Direction back = found.way().getOpposite();
            for (int up = -reach; up <= reach; up += 5) {
                for (int side = -6; side <= 6; side += 6) {
                    BlockPos lamp = found.wall()
                            .relative(back, 3)
                            .relative(back.getClockWise(), side)
                            .above(up);
                    if (level.getBlockState(lamp).isAir()) {
                        level.setBlock(lamp, ColumnarScene.lamp(), Block.UPDATE_ALL);
                    }
                }
            }
            return found;
        });
        still(context, server, name, Vec3.atCenterOf(tall.eye()), Vec3.atCenterOf(tall.wall()));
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
        shoot(context, name);
    }

    private void shoot(ClientGameTestContext context, String name) {
        frame(context);
        screenshot(context, name);
    }
}
