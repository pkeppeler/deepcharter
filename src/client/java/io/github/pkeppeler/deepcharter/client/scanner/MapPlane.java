package io.github.pkeppeler.deepcharter.client.scanner;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;

/**
 * One of the three ways the explored map is cut (#2264). A place on it is ({@code across}, {@code down}), in blocks,
 * and {@code depth} runs away from it. The two upright ones are fixed to the compass: they never turn with the pod.
 */
enum MapPlane {
    /** West on the left, east on the right, seen from the south: {@code depth} is Z. */
    WEST_EAST,
    /** North on the left, south on the right, seen from the west: {@code depth} is X. */
    NORTH_SOUTH,
    /** From above, north at the top: {@code depth} is Y. */
    ABOVE;

    /** How far and which way a place {@code fromCut} blocks off this view's cut lies, as "23 M NORTH". */
    Component offset(int fromCut) {
        boolean positive = fromCut > 0;
        String way = switch (this) {
            case WEST_EAST -> positive ? "south" : "north";
            case NORTH_SOUTH -> positive ? "east" : "west";
            case ABOVE -> positive ? "up" : "down";
        };
        return Component.translatable("screen.deepcharter.explored.offset." + way, Math.abs(fromCut));
    }

    /** The side view that a scan facing {@code facing} lies in. */
    static MapPlane along(Direction facing) {
        return facing.getAxis() == Direction.Axis.X ? WEST_EAST : NORTH_SOUTH;
    }

    boolean isUpright() {
        return this != ABOVE;
    }

    int across(BlockPos pos) {
        return this == NORTH_SOUTH ? pos.getZ() : pos.getX();
    }

    /** Down an upright plane, from the row under Y 0; south from above. */
    int down(BlockPos pos) {
        return isUpright() ? -1 - pos.getY() : pos.getZ();
    }

    int depth(BlockPos pos) {
        return switch (this) {
            case WEST_EAST -> pos.getZ();
            case NORTH_SOUTH -> pos.getX();
            case ABOVE -> pos.getY();
        };
    }

    BlockPos pos(int across, int down, int depth) {
        return switch (this) {
            case WEST_EAST -> new BlockPos(across, -1 - down, depth);
            case NORTH_SOUTH -> new BlockPos(depth, -1 - down, across);
            case ABOVE -> new BlockPos(across, depth, down);
        };
    }
}
