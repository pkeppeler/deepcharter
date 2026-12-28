package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.creature.greatlistener.LairData;
import io.github.pkeppeler.deepcharter.creature.greatlistener.Lairs;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.gen.CrystalSpireFeature;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** The Great Listener's lair in the Singing Halls as they generate (#929): the floor laid over the wells. */
public class GreatListenerLairTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 6000;
    /** Blocks from the middle to the edge of the floor. */
    private static final int RADIUS = 20;
    /** The low corner chunks of the cells whose clearings are read, clear of LatticeTest's. */
    private static final int LAID_CELL = 78;

    /** Ground under this row of the Halls is their floor, and over it ledges under the roof. */
    private static final int FLOORS_UNDER = -1165;

    private static final int BUILT_CELL = 90;

    /** Four feet and the Nervium stand on one piece of ground a person walks, over no well; and no rock is cut. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aFloorIsLaidOverTheWellsAndNothingIsCut(GameTestHelper helper) {
        whenThere(helper, LAID_CELL, corner -> {
            ServerLevel level = helper.getLevel();
            Map<BlockPos, BlockState> before = read(level, corner);
            LairData.Lair lair = Lairs.lay(level, corner)
                    .orElseThrow(() -> failure(helper, "the clearing at %s makes no lair", corner));
            BlockPos middle = lair.middle().pos();
            int laid = 0;
            for (Map.Entry<BlockPos, BlockState> cell : read(level, corner).entrySet()) {
                BlockState was = Objects.requireNonNull(before.get(cell.getKey()), "read twice alike");
                if (cell.getValue().equals(was)) {
                    continue;
                }
                boolean node = cell.getKey().equals(lair.nervium());
                expect(helper, isOpen(level, was, cell.getKey()), "%s was %s: only open cells", cell.getKey(), was);
                expect(helper, node || cell.getKey().getY() == middle.getY() - 1, "%s is no floor", cell.getKey());
                laid++;
            }
            expect(helper, laid > 100, "%s cells were laid", laid);
            expect(helper, level.getBlockState(lair.nervium()).is(LayerBlocks.NERVIUM_NODE), "the Nervium stands");
            Set<BlockPos> walked = walk(level, lair.nervium().relative(Direction.NORTH), middle);
            expect(helper, walked.size() > 400, "only %s cells to fight on", walked.size());
            for (BlockPos at : walked) {
                for (Direction way : Direction.Plane.HORIZONTAL) {
                    BlockPos step = at.relative(way);
                    if (Math.hypot(step.getX() - middle.getX(), step.getZ() - middle.getZ()) <= RADIUS) {
                        expect(helper, !fallsPast(level, step, middle.getY()), "a step off %s falls into a well", at);
                    }
                }
            }
            expect(helper, lair.feet().size() == 4, "%s feet", lair.feet().size());
            for (BlockPos foot : lair.feet()) {
                expect(helper, walked.contains(foot), "nobody walks to the foot at %s", foot);
            }
            helper.succeed();
        });
    }

    /** One block that somebody placed, and the clearing is left alone, untouched. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aClearingSomebodyBuiltInIsLeftAlone(GameTestHelper helper) {
        whenThere(helper, BUILT_CELL, corner -> {
            ServerLevel level = helper.getLevel();
            BlockPos over = new BlockPos(corner.getMinBlockX() + 8, 0, corner.getMinBlockZ() + 8);
            BlockPos plank = read(level, corner).entrySet().stream()
                    .filter(cell ->
                            cell.getKey().getX() == over.getX() && cell.getKey().getZ() == over.getZ())
                    .filter(cell ->
                            cell.getKey().getY() < FLOORS_UNDER && isOpen(level, cell.getValue(), cell.getKey()))
                    .map(Map.Entry::getKey)
                    .filter(at -> !isOpen(level, level.getBlockState(at.below()), at.below()))
                    .max(Comparator.comparingInt(BlockPos::getY))
                    .orElseThrow(() -> failure(helper, "no floor at %s", over));
            level.setBlock(plank, Blocks.OAK_PLANKS.defaultBlockState(), Block.UPDATE_ALL);
            Map<BlockPos, BlockState> before = read(level, corner);
            expect(helper, Lairs.lay(level, corner).isEmpty(), "no lair over the plank at %s", plank);
            expect(helper, read(level, corner).equals(before), "nothing is touched");
            level.setBlock(plank, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            expect(helper, Lairs.lay(level, corner).isPresent(), "without the plank it makes one");
            helper.succeed();
        });
    }

    @FunctionalInterface
    private interface There {
        void at(ChunkPos corner);
    }

    private static void whenThere(GameTestHelper helper, int cell, There then) {
        ServerLevel level = helper.getLevel();
        ChunkPos corner = ChunkPos.rangeClosed(new ChunkPos(cell, cell), new ChunkPos(cell + 5, cell + 5))
                .filter(chunk -> CrystalSpireFeature.clearing(level.getSeed(), chunk))
                .min(Comparator.comparingInt(chunk -> chunk.x() + chunk.z()))
                .orElseThrow();
        FarChunks.whenBlocksLoaded(
                helper,
                FarChunks.rect(level, corner.x() - 1, corner.z() - 1, corner.x() + 2, corner.z() + 2),
                () -> then.at(corner));
    }

    /** Every block of the clearing and round it, over the rows of the Halls. */
    private static Map<BlockPos, BlockState> read(ServerLevel level, ChunkPos corner) {
        Map<BlockPos, BlockState> cells = new HashMap<>();
        for (BlockPos at : BlockPos.betweenClosed(
                corner.getMinBlockX() - 5,
                -1215,
                corner.getMinBlockZ() - 5,
                corner.getMinBlockX() + 37,
                -1100,
                corner.getMinBlockZ() + 37)) {
            cells.put(at.immutable(), level.getBlockState(at));
        }
        return cells;
    }

    private static boolean isOpen(ServerLevel level, BlockState state, BlockPos at) {
        return state.getFluidState().isEmpty()
                && state.getCollisionShape(level, at).isEmpty();
    }

    /** Whether whoever steps to {@code at} falls through the floor whose top is {@code row}. */
    private static boolean fallsPast(ServerLevel level, BlockPos at, int row) {
        BlockPos down = at;
        while (down.getY() >= row && isOpen(level, level.getBlockState(down), down)) {
            down = down.below();
        }
        return isOpen(level, level.getBlockState(down), down);
    }

    /** Every cell a person stands in that they walk to from {@code from}, a step of one row at a time. */
    private static Set<BlockPos> walk(ServerLevel level, BlockPos from, BlockPos middle) {
        Set<BlockPos> walked = new HashSet<>(List.of(from));
        ArrayDeque<BlockPos> next = new ArrayDeque<>(walked);
        while (!next.isEmpty()) {
            BlockPos at = next.remove();
            for (Direction way : Direction.Plane.HORIZONTAL) {
                for (int up = -1; up <= 1; up++) {
                    BlockPos to = at.relative(way).above(up);
                    if (Math.hypot(to.getX() - middle.getX(), to.getZ() - middle.getZ()) <= RADIUS
                            && isOpen(level, level.getBlockState(to), to)
                            && isOpen(level, level.getBlockState(to.above()), to.above())
                            && !isOpen(level, level.getBlockState(to.below()), to.below())
                            && walked.add(to)) {
                        next.add(to);
                    }
                }
            }
        }
        return walked;
    }
}
