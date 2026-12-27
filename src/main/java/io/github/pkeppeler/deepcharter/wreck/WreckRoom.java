package io.github.pkeppeler.deepcharter.wreck;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Opens the room that a wreck, or what belongs to it, needs where a world has none (#2550, #2551). */
final class WreckRoom {
    private WreckRoom() {}

    /**
     * Makes a box of {@code room}, air or still water, in what worldgen leaves in the layer, ores, gas and Densestone
     * included, with a floor under it. It goes by the kind of block, not by who set it; any other block stays. Lava
     * and gas in the shell are sealed first, and lava in the box turns to rock before any water comes near it: the two
     * make obsidian, which would stay in the way.
     */
    static void open(ServerLevel level, BlockPos from, BlockPos to, BlockState room) {
        AABB box = AABB.encapsulatingFullBlocks(from, to);
        AABB floor = box.move(0, -1, 0).setMaxY(from.getY());
        for (BlockPos at : BlockPos.betweenClosed(from.offset(-1, -1, -1), to.offset(1, 1, 1))) {
            BlockState state = level.getBlockState(at);
            Vec3 middle = Vec3.atCenterOf(at);
            boolean open = floor.contains(middle) && (state.isAir() || state.is(Blocks.WATER));
            boolean gasBeside = !box.contains(middle) && state.is(HazardBlocks.GAS_POCKET);
            if (open || gasBeside || state.is(Blocks.LAVA)) {
                level.setBlock(
                        at.immutable(), LayerBlocks.groundOf(level, at.getY()).defaultBlockState(), Block.UPDATE_ALL);
            }
        }
        for (BlockPos at : BlockPos.betweenClosed(from, to)) {
            BlockState state = level.getBlockState(at);
            if (isWorldgens(state)) {
                level.setBlock(at.immutable(), room, Block.UPDATE_ALL);
            }
        }
    }

    /**
     * Company rock and obsidian are not in {@code natural_rock}, but the world sets both here: the zones' fill the
     * first, and its lava the second wherever the flood reaches it.
     */
    private static boolean isWorldgens(BlockState state) {
        return state.isAir()
                || state.is(HazardBlocks.NATURAL_ROCK)
                || state.is(HazardBlocks.COMPANY_ROCK)
                || state.is(Blocks.OBSIDIAN);
    }
}
