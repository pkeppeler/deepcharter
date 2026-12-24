package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.outpost.IncidentReportScreen;
import io.github.pkeppeler.deepcharter.outpost.OutpostShell;
import io.github.pkeppeler.deepcharter.outpost.OutpostVisits;
import io.github.pkeppeler.deepcharter.outpost.OutpostVisits.Ledger;
import io.github.pkeppeler.deepcharter.outpost.OutpostVisits.Pending;
import io.github.pkeppeler.deepcharter.outpost.OutpostVisits.Report;
import io.github.pkeppeler.deepcharter.outpost.ShellTuning;
import io.github.pkeppeler.deepcharter.outpost.VisitBreaks;
import io.github.pkeppeler.deepcharter.outpost.VisitCause;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.OutpostScene;
import io.github.pkeppeler.deepcharter.test.support.OutpostScene.Scene;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.decoration.painting.Painting;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Evidence scenario "eaten-block-report" for #2305: a visit eats four stalk planks that hold a torch, a wall sign, a
 * door and a painting, and the outpost's pump shows the incident report of it, as the server sends it.
 */
public class EatenBlockReportScenario extends EvidenceScenario {
    private static final int TYPING_FRAMES = 60;

    @Override
    protected String name() {
        return "eaten-block-report";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            Scene scene = singleplayer.getServer().computeOnServer(server -> OutpostScene.stage(server));
            // The painting goes in where the pilot now stands, so wait until they are there.
            ClientWait.arrived(context, singleplayer.getServer());
            Map<Identifier, Integer> lost = singleplayer.getServer().computeOnServer(server -> {
                ServerLevel level = TestLayers.level(server, scene.layer());
                Block planks = BuiltInRegistries.BLOCK.getValue(
                        Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "stalk_planks"));
                BlockPos first = scene.floor().offset(-6, 1, 5);
                List<BlockPos> wall = List.of(first, first.east(3), first.east(6), first.east(9));
                // The stage is solid rock round the shaft: open a gallery taller than a room may be, so it is outside.
                RoomCarver.carve(
                        level,
                        first.offset(-1, 0, -1),
                        first.offset(12, ShellTuning.DEFAULT.openSpan() + 1, 1),
                        Blocks.AIR.defaultBlockState());
                wall.forEach(at -> level.setBlock(at, planks.defaultBlockState(), Block.UPDATE_ALL));
                level.setBlock(wall.get(0).above(), Blocks.TORCH.defaultBlockState(), Block.UPDATE_ALL);
                level.setBlock(
                        wall.get(1).east(),
                        Blocks.OAK_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, Direction.EAST),
                        Block.UPDATE_ALL);
                BlockState door = Blocks.OAK_DOOR.defaultBlockState();
                level.setBlock(wall.get(2).above(), door, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                level.setBlock(
                        wall.get(2).above(2),
                        door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER),
                        Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                level.addFreshEntity(Painting.create(level, wall.get(3).east(), Direction.EAST)
                        .orElseThrow(() -> new AssertionError("no painting fits the plank")));
                BoundingBox zone =
                        BoundingBox.encapsulatingPositions(wall).orElseThrow().inflatedBy(2);
                OutpostShell.Shell shell = OutpostShell.survey(
                        OutpostShell.Terrain.of(level), zone, ShellTuning.DEFAULT, state -> state.is(planks));
                return VisitBreaks.apply(level, shell, 1, wall.size(), RandomSource.create(1))
                        .lost();
            });
            DeepCharter.LOGGER.info("[eaten-block-report] the visit lost {}", lost);
            if (lost.size() != 5) {
                throw new AssertionError("planks, a torch, a sign, a door and a painting should be lost: " + lost);
            }
            singleplayer.getServer().runOnServer(server -> {
                OutpostScene.build(server, scene);
                OutpostVisits.get(server)
                        .put(new Ledger(
                                scene.charter(),
                                scene.layer(),
                                0,
                                Optional.empty(),
                                Pending.NONE,
                                new Report(1, Map.of(), lost, 0, Set.of(VisitCause.NOISE))));
            });
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.pump())));
            ClientWait.screen(context, IncidentReportScreen.class);
            for (int i = 0; i < TYPING_FRAMES; i++) {
                context.waitTicks(2);
                frame(context);
            }
            still(context, "eaten-block-report");
            context.setScreen(() -> null);
        }
    }
}
