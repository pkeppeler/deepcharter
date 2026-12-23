package io.github.pkeppeler.deepcharter.pad;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Where an arrival stands: the first spot round the plate, or round the town's apron, where it clears blocks, liquid,
 * pods and people and has a floor under all of it. Nobody arrives inside rock or in another crew.
 */
final class PadLanding {
    /** Offsets from the middle spot, nearest first. */
    private static final List<BlockPos> OFFSETS = offsets();

    private PadLanding() {}

    /**
     * The spot for {@code traveller} on the ground at {@code feet} or round it, among those {@code allowed}. Loads the
     * chunks it looks at. Empty when there is none.
     */
    static Optional<Vec3> near(ServerLevel level, Entity traveller, BlockPos feet, Predicate<BlockPos> allowed) {
        for (BlockPos offset : OFFSETS) {
            BlockPos cell = feet.offset(offset);
            if (!allowed.test(cell)) {
                continue;
            }
            Vec3 spot = Vec3.atBottomCenterOf(cell);
            if (fits(level, traveller, spot)) {
                return Optional.of(spot);
            }
        }
        return Optional.empty();
    }

    private static List<BlockPos> offsets() {
        int reach = 3;
        return BlockPos.betweenClosedStream(-reach, 0, -reach, reach, 0, reach)
                .map(BlockPos::immutable)
                .sorted(java.util.Comparator.comparingInt(pos -> pos.getX() * pos.getX() + pos.getZ() * pos.getZ()))
                .toList();
    }

    private static boolean fits(ServerLevel level, Entity traveller, Vec3 spot) {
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
                || !hasFloor(level, box)) {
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

    private static boolean hasFloor(ServerLevel level, AABB box) {
        int y = Mth.floor(box.minY) - 1;
        for (int x = Mth.floor(box.minX); x <= Mth.floor(box.maxX - 1e-7); x++) {
            for (int z = Mth.floor(box.minZ); z <= Mth.floor(box.maxZ - 1e-7); z++) {
                BlockPos pos = new BlockPos(x, y, z);
                BlockState state = level.getBlockState(pos);
                if (state.getCollisionShape(level, pos).isEmpty()) {
                    return false;
                }
            }
        }
        return true;
    }
}
