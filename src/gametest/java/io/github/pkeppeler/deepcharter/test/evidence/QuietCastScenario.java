package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.RockTint;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.OreBlock;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.test.ScannerHudTest;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ColumnarScene;
import io.github.pkeppeler.deepcharter.test.support.ColumnarScene.CaveWall;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** TEMPORARY (#2511): the Quiet in each candidate cast, from the same places. It leaves before the PR is ready. */
public class QuietCastScenario extends EvidenceScenario {
    private static final int QUIET = 2;
    private static final int LIGHTS_TIER = 4;

    private record Cast(String name, int rgb) {}

    private static List<Cast> casts() {
        String given = System.getenv().getOrDefault("DEEPCHARTER_QUIET_CASTS", "today=8C8CA4");
        return Arrays.stream(given.split(","))
                .map(entry -> entry.split("="))
                .map(parts -> new Cast(parts[0], Integer.parseInt(parts[1], 16)))
                .toList();
    }

    @Override
    protected String name() {
        return "quiet-cast";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            TestServerContext server = singleplayer.getServer();
            ClientChecks.withHudHidden(context, () -> {
                BlockPos corner = server.computeOnServer(minecraftServer ->
                        ColumnarScene.corner(TestLayers.level(minecraftServer, ColumnarScene.LAYER)));
                CaveWall cave = server.computeOnServer(minecraftServer -> {
                    ServerLevel level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
                    Zones.Span rows = Zones.span(TestLayers.band(level, ColumnarScene.LAYER), QUIET);
                    return ColumnarScene.caveWall(level, corner, rows.low() + 32, rows.high() - 32);
                });
                seat(context, server, cave);
                shaft(context, server, cave);
                ores(context, server, corner);
            });
        }
    }

    /** The cavern's wall from the seat of a pod by the pod's own lamp. */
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
            ScannerPods.fit(minecraftServer, player, pod, ComponentTrack.SCANNER, 3);
            if (!player.startRiding(pod)) {
                throw new AssertionError("the player could not mount the pod");
            }
        });
        ClientWait.until(
                context,
                "the client riding a pod",
                client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
        context.waitTicks(60); // tick-wait: the pod's light reaches the client and transmissions start
        ScanMarksScenario.quiet(context);
        ClientWait.lightSettled(context, server, ColumnarScene.LAYER, seat.getX(), seat.getZ(), 8);
        each(context, server, "cavern");
        // The scanner keeps its picture while the rock it reads is unchanged, so each cast opens it afresh.
        for (Cast cast : casts()) {
            server.runOnServer(minecraftServer -> RockTint.previewQuiet(cast.rgb()));
            context.waitTicks(4 * ScannerTuning.DEFAULT.rescanTicks()); // tick-wait: the pod scans the rock again
            context.getInput().pressKey(ScannerViewKeys.OPEN);
            ClientWait.screen(context, ScannerViewScreen.class);
            context.waitTicks(10); // tick-wait: the screen draws its picture
            frame(context);
            screenshot(context, "scanner-" + cast.name());
            context.getInput().pressKey(ScannerViewKeys.OPEN);
            ClientWait.until(context, "the view closed", client -> client.gui.screen() == null);
        }
        ScannerHudTest.leavePod(context, server);
        server.runOnServer(minecraftServer -> {
            ServerLevel level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
            minecraftServer.getPlayerList().getPlayers().getFirst().stopRiding();
            level.getEntitiesOfClass(PodEntity.class, new net.minecraft.world.phys.AABB(seat).inflate(4))
                    .forEach(PodEntity::discard);
            for (BlockPos pos : BlockPos.betweenClosed(seat.offset(-3, -3, -3), seat.offset(3, 5, 3))) {
                if (level.getBlockState(pos).is(Blocks.LIGHT)) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
        });
    }

    /** A shaft dug into that wall, lined and dug rock side by side, by a lamp. */
    private void shaft(ClientGameTestContext context, TestServerContext server, CaveWall cave) {
        Direction way = cave.way();
        Direction across = way.getClockWise();
        BlockPos end = cave.wall().relative(way, 9);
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
        ColumnarScene.look(
                context,
                server,
                mouth.subtract(in.scale(2.5)).add(aside.scale(0.9)),
                mouth.subtract(aside.scale(1.2)).add(in));
        each(context, server, "mouth");
        ColumnarScene.look(
                context, server, mouth.add(in.scale(5)).add(aside.scale(0.6)), mouth.subtract(aside.scale(0.8)));
        each(context, server, "shaft");
    }

    /** A dug face with each of the Quiet's ores in it. */
    private void ores(ClientGameTestContext context, TestServerContext server, BlockPos corner) {
        BlockPos at = server.computeOnServer(minecraftServer -> {
            ServerLevel level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
            BlockPos here = corner.offset(24, 0, 24).atY(ColumnarScene.middleRow(level, QUIET));
            ColumnarScene.fill(level, here.offset(-5, -4, -2), here.offset(5, 4, 8), LayerBlocks.BASALT_CORE);
            ColumnarScene.fill(level, here.offset(-3, -2, 0), here.offset(3, 2, 5), Blocks.AIR);
            List<OreType> ores = List.of(
                    OreType.GOLDIUM,
                    OreType.PLATINIUM,
                    OreType.EINSTEINIUM,
                    OreType.CICATRIUM,
                    OreType.FERMIUM,
                    OreType.MENDELEVIUM);
            for (int i = 0; i < ores.size(); i++) {
                level.setBlock(
                        here.offset(2 - 2 * (i % 3), i < 3 ? 1 : -1, 6),
                        BuiltInRegistries.BLOCK
                                .getValue(ores.get(i).blockId())
                                .defaultBlockState()
                                .setValue(OreBlock.HOST, OreBlock.Host.BASALT_CORE),
                        Block.UPDATE_ALL);
            }
            level.setBlock(here.offset(0, 0, 2), ColumnarScene.lamp(), Block.UPDATE_ALL);
            return here;
        });
        ColumnarScene.look(context, server, Vec3.atCenterOf(at).add(0, 0, 0.6), Vec3.atCenterOf(at.offset(0, 0, 6)));
        each(context, server, "ores");
    }

    /** One still of the view as it stands for each cast, in the same light and from the same camera. */
    private void each(ClientGameTestContext context, TestServerContext server, String view) {
        for (Cast cast : casts()) {
            server.runOnServer(minecraftServer -> RockTint.previewQuiet(cast.rgb()));
            context.runOnClient(client -> client.levelExtractor.allChanged());
            context.waitTicks(10); // tick-wait: the sections are meshed again with the new cast
            ClientWait.worldDrawn(context);
            frame(context);
            screenshot(context, view + "-" + cast.name());
        }
    }
}
