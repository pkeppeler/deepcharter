package io.github.pkeppeler.deepcharter.outpost.tower;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;

/**
 * Where a light tower puts its glows (#1614): the points of a cubic lattice round the lamp,
 * {@link LightTowerTuning#latticeSpacing} apart, that lie within its radius, nearest first, so the light spreads
 * outward from the lamp. Each point stands for the cube of cells round it ({@link #reach} along each axis); the tower
 * lights the air cell of that cube nearest the point, or none when the cube is rock. One vanilla light reaches 14
 * blocks, so a radius of 24 needs a field of them, and a glow in every open cube keeps the darkest open cell bright.
 *
 * @param spacing blocks between two points along each axis
 * @param radius blocks from the lamp a lit cell may lie, inclusive
 * @param offsets each point's offset from the lamp, nearest first
 */
public record TowerLattice(int spacing, int radius, List<Vec3i> offsets) {
    public TowerLattice {
        offsets = List.copyOf(offsets);
    }

    /** The lattice for {@code tuning}'s spacing and radius. */
    public static TowerLattice of(LightTowerTuning tuning) {
        int spacing = tuning.latticeSpacing();
        int radius = tuning.radius();
        int steps = radius / spacing;
        List<Vec3i> offsets = new ArrayList<>();
        for (int i = -steps; i <= steps; i++) {
            for (int j = -steps; j <= steps; j++) {
                for (int k = -steps; k <= steps; k++) {
                    Vec3i offset = new Vec3i(i * spacing, j * spacing, k * spacing);
                    if (offset.distSqr(Vec3i.ZERO) <= (double) radius * radius) {
                        offsets.add(offset);
                    }
                }
            }
        }
        offsets.sort(Comparator.comparingDouble(offset -> offset.distSqr(Vec3i.ZERO)));
        return new TowerLattice(spacing, radius, offsets);
    }

    /**
     * Cells either side of a point, along each axis, that its cube holds: the cubes of two neighbouring points do not
     * overlap.
     */
    public int reach() {
        return (spacing - 1) / 2;
    }

    /** The lattice point {@code index} for a lamp at {@code lamp}. */
    public BlockPos point(BlockPos lamp, int index) {
        return lamp.offset(offsets.get(index));
    }

    /** Whether {@code cell} lies within the radius of a lamp at {@code lamp}. */
    public boolean covers(BlockPos lamp, BlockPos cell) {
        return lamp.distSqr(cell) <= (double) radius * radius;
    }

    public int size() {
        return offsets.size();
    }
}
