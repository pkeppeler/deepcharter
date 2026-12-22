package io.github.pkeppeler.deepcharter.colony;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Where the colony puts a player on foot whom vanilla sends to the world spawn (#2223, ADR 0205). Vanilla takes only
 * the spawn's column there and puts the player on the highest block of it, the office roof. These answer the floor, or
 * empty where vanilla's own answer stands: before the colony is built, when its data is unreadable, and when the world
 * spawn has been moved off the office.
 */
public final class ColonySpawns {
    /** Where a player who has never been on the server arrives. #2201 moves this, and the respawn stays. */
    private static final ColonyAnchor FIRST_ARRIVAL = ColonyAnchor.CONTINUITY_OFFICE;

    /** The side of the office its door on the square is on, which a new or returning player faces. */
    static final Direction OFFICE_DOOR = Direction.WEST;

    /** How far round the spot to look for room, when something stands on it. It keeps inside the office's walls. */
    private static final int REACH = 2;

    private ColonySpawns() {}

    /** Where a new player whose world spawn is {@code worldSpawn} arrives. */
    public static Optional<Vec3> firstArrival(ServerLevel level, BlockPos worldSpawn) {
        return place(level, worldSpawn).flatMap(colony -> roomAt(level, FIRST_ARRIVAL.in(colony.anchors())));
    }

    /** Where a player who has no respawn point of their own comes back. */
    public static Optional<Vec3> comeBack(ServerLevel level, BlockPos worldSpawn) {
        return place(level, worldSpawn)
                .flatMap(colony -> roomAt(level, ColonyAnchor.CONTINUITY_OFFICE.in(colony.anchors())));
    }

    /** The colony whose office is the world spawn {@code worldSpawn} in {@code level}. */
    private static Optional<ColonySite.Placed> place(ServerLevel level, BlockPos worldSpawn) {
        if (level.dimension() != Level.OVERWORLD) {
            return Optional.empty();
        }
        return Colony.placed(level.getServer())
                .filter(colony ->
                        ColonyAnchor.CONTINUITY_OFFICE.in(colony.anchors()).equals(worldSpawn));
    }

    /** The nearest spot to {@code wanted} on its floor where a standing player fits. */
    private static Optional<Vec3> roomAt(ServerLevel level, BlockPos wanted) {
        for (BlockPos pos : BlockPos.withinBoxByManhattanDistance(wanted, REACH, 0, REACH)) {
            if (fits(level, pos)) {
                return Optional.of(Vec3.atBottomCenterOf(pos));
            }
        }
        return Optional.empty();
    }

    private static boolean fits(ServerLevel level, BlockPos pos) {
        BlockPos floor = pos.below();
        return level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)
                && level.noCollision(
                        null, EntityTypes.PLAYER.getDimensions().makeBoundingBox(Vec3.atBottomCenterOf(pos)), true);
    }
}
