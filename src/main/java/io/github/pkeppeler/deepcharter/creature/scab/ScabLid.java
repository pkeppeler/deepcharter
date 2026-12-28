package io.github.pkeppeler.deepcharter.creature.scab;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFootprint;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The crust that shuts the bore a pod is in (#931), read from the blocks, on either side. It looks up the shaft first,
 * and along a level tunnel when nothing is shut overhead.
 *
 * @param way    the way to it from the pod
 * @param blocks open blocks between the pod and the nearest of it
 * @param rows   rows of the bore that hold any of it
 * @param hot    whether any of it is still fresh, and takes hull
 */
public record ScabLid(Direction way, int blocks, int rows, boolean hot) {
    /** Blocks along a level tunnel that it looks. */
    private static final int ASIDE = 32;

    /** What shuts the bore of {@code pod}; empty for an open one. Reads loaded ground only. */
    public static Optional<ScabLid> over(PodEntity pod) {
        Optional<ScabLid> up = look(pod, Direction.UP);
        if (up.isPresent()) {
            return up;
        }
        for (Direction way : Direction.Plane.HORIZONTAL) {
            Optional<ScabLid> aside = look(pod, way);
            if (aside.isPresent()) {
                return aside;
            }
        }
        return Optional.empty();
    }

    private static Optional<ScabLid> look(PodEntity pod, Direction way) {
        LoadedBlocks blocks = new LoadedBlocks(pod.level());
        PodFootprint foot = PodFootprint.of(pod);
        int width = foot.width() - 1;
        int height = pod.chassis().boreHeight();
        BlockPos low = new BlockPos(foot.lowX(), foot.feetY(), foot.lowZ());
        BlockPos high = low.offset(width, height - 1, width);
        BlockPos from = switch (way) {
            case UP -> low.above(height);
            case EAST -> low.east(width + 1);
            case WEST -> low.west();
            case SOUTH -> low.south(width + 1);
            case NORTH -> low.north();
            case DOWN -> throw new IllegalArgumentException("a pod drills down through crust");
        };
        BlockPos to = switch (way.getAxis()) {
            case Y -> high.above();
            case X -> new BlockPos(from.getX(), high.getY(), high.getZ());
            case Z -> new BlockPos(high.getX(), high.getY(), from.getZ());
        };
        int far = way == Direction.UP ? ScabTuning.DEFAULT.place().boreBlocks() : ASIDE;
        int nearest = -1;
        int rows = 0;
        boolean hot = false;
        for (int n = 0; n < far; n++) {
            boolean crust = false;
            for (BlockPos cell : BlockPos.betweenClosed(from.relative(way, n), to.relative(way, n))) {
                BlockState state = blocks.getBlockState(cell);
                if (state.is(ScabCrust.BLOCK)) {
                    crust = true;
                    hot |= state.getValue(ScabCrustBlock.FRESH);
                } else if (!state.getCollisionShape(blocks, cell).isEmpty()) {
                    // The bore ends here: what lies beyond shuts nothing.
                    return result(way, nearest, rows, hot);
                }
            }
            if (crust) {
                nearest = nearest < 0 ? n : nearest;
                rows++;
            }
        }
        return result(way, nearest, rows, hot);
    }

    private static Optional<ScabLid> result(Direction way, int nearest, int rows, boolean hot) {
        return rows == 0 ? Optional.empty() : Optional.of(new ScabLid(way, nearest, rows, hot));
    }
}
