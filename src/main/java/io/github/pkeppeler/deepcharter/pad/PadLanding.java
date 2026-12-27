package io.github.pkeppeler.deepcharter.pad;

import io.github.pkeppeler.deepcharter.outpost.OutpostBuilder;
import io.github.pkeppeler.deepcharter.outpost.OutpostData.Outpost;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Where an arrival stands: the first spot round the plate, or round the town's apron, where it clears blocks, liquid,
 * pods and people and has a floor under it ({@link #inHall} says how much). Nobody arrives inside rock or in another
 * crew.
 */
final class PadLanding {
    /** Offsets from the town's middle spot, nearest first. */
    private static final List<Vec3> TOWN = offsets(3, 1);

    /**
     * Offsets from a plate that reach every spot of its hall's floor, nearest first. In half blocks: a pod an even
     * number of cells wide stands between two blocks, and so fits a strip of floor as wide as itself.
     */
    private static final List<Vec3> HALL = offsets(8, 2);

    private PadLanding() {}

    /** The spot for {@code traveller} on the town's apron at {@code feet} or round it. Loads the chunks it looks at. */
    static Optional<Vec3> inTown(ServerLevel level, Entity traveller, BlockPos feet) {
        return near(level, traveller, feet, TOWN, _ -> true, _ -> false);
    }

    /**
     * The spot for {@code traveller} in {@code hall}, as near its {@code plate} as there is one. With a floor under all
     * of it if any spot has that; else a pod may reach over the hall's open way down (#2355), with floor under at least
     * half of its cells, so that it rests there. Loads the chunks it looks at.
     */
    static Optional<Vec3> inHall(ServerLevel level, Entity traveller, BlockPos plate, Outpost hall) {
        // A hall built before the Hauler has its lamps in the way of one, so they go up when there is no spot.
        return spotIn(level, traveller, plate, hall)
                .or(() -> traveller instanceof PodEntity && OutpostBuilder.raiseLamps(level, hall.centre())
                        ? spotIn(level, traveller, plate, hall)
                        : Optional.empty());
    }

    private static Optional<Vec3> spotIn(ServerLevel level, Entity traveller, BlockPos plate, Outpost hall) {
        return near(level, traveller, plate, HALL, hall::encloses, _ -> false)
                .or(() -> traveller instanceof PodEntity
                        ? near(level, traveller, plate, HALL, hall::encloses, hall::overWayDown)
                        : Optional.empty());
    }

    private static Optional<Vec3> near(
            ServerLevel level,
            Entity traveller,
            BlockPos feet,
            List<Vec3> offsets,
            Predicate<BlockPos> allowed,
            Predicate<BlockPos> mayGape) {
        Vec3 middle = Vec3.atBottomCenterOf(feet);
        return offsets.stream()
                .map(middle::add)
                .filter(spot -> allowed.test(BlockPos.containing(spot)) && fits(level, traveller, spot, mayGape))
                .findFirst();
    }

    private static List<Vec3> offsets(int reach, int stepsPerBlock) {
        int steps = reach * stepsPerBlock;
        return BlockPos.betweenClosedStream(-steps, 0, -steps, steps, 0, steps)
                .map(pos -> new Vec3((double) pos.getX() / stepsPerBlock, 0, (double) pos.getZ() / stepsPerBlock))
                .sorted(Comparator.comparingDouble(Vec3::lengthSqr))
                .toList();
    }

    private static boolean fits(ServerLevel level, Entity traveller, Vec3 spot, Predicate<BlockPos> mayGape) {
        AABB box = traveller.getDimensions(traveller.getPose()).makeBoundingBox(spot);
        AABB reach = box.inflate(1.0);
        for (int x = SectionPos.blockToSectionCoord(reach.minX); x <= SectionPos.blockToSectionCoord(reach.maxX); x++) {
            for (int z = SectionPos.blockToSectionCoord(reach.minZ);
                    z <= SectionPos.blockToSectionCoord(reach.maxZ);
                    z++) {
                // An unloaded chunk answers air for every block, so load it before asking.
                level.getChunk(x, z);
            }
        }
        if (!level.noBlockCollision(traveller, box)
                || level.containsAnyLiquid(box.expandTowards(0, -1, 0))
                || !hasFloor(level, box, mayGape)) {
            return false;
        }
        // entity-query: round a spot whose chunks were just loaded; a pod still loading from disk can be missed, which
        // only lets two pods overlap, as parked pods may
        return level.getEntities(
                        traveller,
                        box,
                        other -> (other instanceof PodEntity || other instanceof LivingEntity)
                                && !traveller.hasIndirectPassenger(other))
                .isEmpty();
    }

    /** Floor under every cell of {@code box}, or under half of them or more where the rest {@code mayGape}. */
    private static boolean hasFloor(ServerLevel level, AABB box, Predicate<BlockPos> mayGape) {
        int y = Mth.floor(box.minY) - 1;
        int floor = 0;
        int gaps = 0;
        for (int x = Mth.floor(box.minX); x <= Mth.floor(box.maxX - 1e-7); x++) {
            for (int z = Mth.floor(box.minZ); z <= Mth.floor(box.maxZ - 1e-7); z++) {
                BlockPos pos = new BlockPos(x, y, z);
                if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) {
                    floor++;
                } else if (mayGape.test(pos)) {
                    gaps++;
                } else {
                    return false;
                }
            }
        }
        return floor >= gaps;
    }
}
