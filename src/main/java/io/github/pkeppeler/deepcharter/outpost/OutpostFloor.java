package io.github.pkeppeler.deepcharter.outpost;

import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.outpost.OutpostData.Outpost;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;

/**
 * The way down through a hall's floor (#2355, ADR 0234): the pit in its middle, and for a pod wider than the pit the
 * hazard band round it too. The pit and its band lie right under the roof's hatch, so a pod that came down through the
 * hatch is over them already. Nothing of a hall changes until such a pod drills, so a hall of any age works.
 */
public final class OutpostFloor {
    /** Cells of the pit, all of which a pod's slab covers before it may take the band. */
    private static final int PIT_CELLS = (2 * OutpostBuilder.PIT + 1) * (2 * OutpostBuilder.PIT + 1);

    private OutpostFloor() {}

    /**
     * True when a pod may take the hazard band in {@code slab}: the slab is in the row of a hall's floor, covers the
     * whole pit and reaches no further than the band. A pod no wider than the pit never needs the band, and gets none.
     */
    public static boolean opensFor(ServerLevel level, List<BlockPos> slab) {
        return hallAt(level, slab.getFirst())
                .filter(hall -> slab.stream().allMatch(pos -> inRow(hall, pos) && hall.overWayDown(pos)))
                .filter(hall -> slab.stream()
                                .filter(pos -> out(hall, pos) <= OutpostBuilder.PIT)
                                .count()
                        == PIT_CELLS)
                .isPresent();
    }

    /**
     * Paints the band again round the hole that {@code slab} left, on the footing that the hole now borders, so that a
     * person on foot sees the edge on every side as before.
     */
    public static void repaintBand(ServerLevel level, List<BlockPos> slab) {
        BlockPos low = slab.stream().reduce(BlockPos::min).orElseThrow();
        BlockPos high = slab.stream().reduce(BlockPos::max).orElseThrow();
        LoadedBlocks blocks = new LoadedBlocks(level);
        for (BlockPos pos : BlockPos.betweenClosed(low.offset(-1, 0, -1), high.offset(1, 0, 1))) {
            if (blocks.getBlockState(pos).is(ColonyKit.CONCRETE_FOOTING)) {
                level.setBlock(pos, ColonyKit.HAZARD_BAND.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    /** Why no drill takes {@code slab}, if what stops it is the Company's own plate of a hall: which part, and the way. */
    public static Optional<Component> refusal(ServerLevel level, List<BlockPos> slab) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        for (BlockPos pos : slab) {
            if (blocks.getBlockState(pos).getDestroySpeed(level, pos) >= 0) {
                continue;
            }
            Optional<Outpost> hall = hallAt(level, pos);
            if (hall.isPresent()) {
                boolean floor = slab.stream().allMatch(cell -> inRow(hall.get(), cell));
                return Optional.of(Component.translatable(
                        floor
                                ? "message.deepcharter.outpost.drill_floor"
                                : "message.deepcharter.outpost.drill_plating"));
            }
        }
        return Optional.empty();
    }

    private static Optional<Outpost> hallAt(ServerLevel level, BlockPos pos) {
        OutpostData outposts = OutpostData.get(level.getServer());
        // A drill runs every tick, so records of another version refuse as a wall does and never throw.
        return outposts.isReadable() ? outposts.containing(level.dimension(), pos) : Optional.empty();
    }

    private static boolean inRow(Outpost hall, BlockPos pos) {
        return pos.getY() == hall.centre().getY();
    }

    private static int out(Outpost hall, BlockPos pos) {
        return OutpostBuilder.out(hall.centre(), pos);
    }
}
