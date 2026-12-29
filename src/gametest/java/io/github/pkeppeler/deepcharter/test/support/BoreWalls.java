package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.ore.SlagBrickBlock;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFootprint;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** The walls of a bore as its pod left them, and where lava came through them later (#2792). */
public final class BoreWalls {
    private final ServerLevel level;
    private final Map<BlockPos, String> walls = new HashMap<>();
    private final Map<BlockPos, String> leaks = new HashMap<>();

    public BoreWalls(ServerLevel level) {
        this.level = level;
    }

    /** Notes every block round {@code pod}, over what was noted there before. */
    public void remember(PodEntity pod) {
        PodFootprint foot = PodFootprint.of(pod);
        for (BlockPos at : BlockPos.betweenClosed(
                foot.lowX() - 1,
                foot.feetY() - 1,
                foot.lowZ() - 1,
                foot.lowX() + foot.width(),
                foot.feetY() + foot.height(),
                foot.lowZ() + foot.width())) {
            walls.put(at.immutable(), idOf(level.getBlockState(at)));
        }
    }

    /** Notes the lava that stands in the wall of the bore, whose cells are {@code bored}, no lower than {@code stone}. */
    public void findLeaks(BlockPos stone, Predicate<BlockPos> bored) {
        for (BlockPos at : BlockPos.betweenClosed(stone.offset(-7, 0, -7), stone.offset(7, 8, 7))) {
            if (bored.test(at)
                    || leaks.containsKey(at)
                    || !level.getFluidState(at).is(FluidTags.LAVA)) {
                continue;
            }
            for (Direction way : Direction.values()) {
                if (bored.test(at.relative(way))) {
                    leaks.put(at.immutable(), describe(at, way));
                    break;
                }
            }
        }
    }

    private String describe(BlockPos at, Direction way) {
        String from = way == Direction.DOWN ? "over" : way == Direction.UP ? "under" : "beside";
        return from + ": was " + walls.getOrDefault(at, "never beside the pod at rest") + ", now "
                + idOf(level.getBlockState(at));
    }

    /** Each cell of the wall that lava came in by, with the side it lies on and what stood there before. */
    public Map<BlockPos, String> leaks() {
        return leaks;
    }

    /** A block's name, with flowing lava and a cracked brick told apart. */
    public static String idOf(BlockState state) {
        Block block = state.getBlock();
        String id = BuiltInRegistries.BLOCK.getKey(block).getPath();
        if (SlagBrickBlock.isCracked(state)) {
            return id + "(cracked)";
        }
        return block == Blocks.LAVA && !state.getFluidState().isSource() ? "flowing_lava" : id;
    }
}
