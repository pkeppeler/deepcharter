package io.github.pkeppeler.deepcharter.client.scanner;

import net.minecraft.core.BlockPos;

/**
 * One of the three ways the explored map is cut (#2264). A place on it is ({@code across}, {@code down}), in blocks,
 * and {@code depth} runs away from it. The two upright ones are fixed to the compass: they never turn with the pod.
 */
enum MapPlane {
    /** West on the left, east on the right, seen from the south: {@code depth} is Z, and south is in front. */
    WEST_EAST(1),
    /** North on the left, south on the right, seen from the west: {@code depth} is X, and west is in front. */
    NORTH_SOUTH(-1),
    /** From above, north at the top: {@code depth} is Y, and up is in front. */
    ABOVE(1);

    /** The sign of a {@code depth} nearer the viewer than the cut. */
    private final int front;

    MapPlane(int front) {
        this.front = front;
    }

    boolean isFront(int fromCut) {
        return Integer.signum(fromCut) == front;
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
