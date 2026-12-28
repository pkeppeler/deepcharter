package io.github.pkeppeler.deepcharter.layer.gen;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * A feature that turns a cave's air into rock, or rock into air, after an {@link AirFaceLiningFeature} has run in the
 * same step (#2717). A lining reads its neighbour chunks, and whether this feature has been there yet is luck. So the
 * lining does not read such a cell: it asks here what it will be, by the rule that the feature itself draws with.
 */
public interface DrawsAfterLining extends Feature {
    /** What the feature makes of a cell. */
    enum Cell {
        OPEN,
        CLOSED,
        /** It leaves the cell as it is. */
        LEFT
    }

    /** What the feature draws around one chunk. */
    interface Drawn {
        /** Whether the feature may draw in the row {@code y}. */
        boolean hasRow(int y);

        /** What it makes of a cell of such a row, in the chunk or in one beside it. */
        Cell at(int x, int y, int z);
    }

    /** What it draws in the chunk {@code home} and those beside it; empty for nothing. */
    Optional<Drawn> around(WorldGenLevel level, ChunkPos home);

    /** What each of {@code features} draws around {@code home}; fails on one that does not say so. */
    static List<Drawn> all(List<ResourceKey<Feature>> features, WorldGenLevel level, ChunkPos home) {
        if (features.isEmpty()) {
            return List.of();
        }
        List<Drawn> drawn = new ArrayList<>();
        for (ResourceKey<Feature> key : features) {
            Feature feature =
                    level.registryAccess().lookupOrThrow(Registries.FEATURE).getValueOrThrow(key);
            if (!(feature instanceof DrawsAfterLining later)) {
                throw new IllegalStateException(key.identifier() + " does not say what it draws after a lining");
            }
            later.around(level, home).ifPresent(drawn::add);
        }
        return List.copyOf(drawn);
    }

    /** What the first of {@code drawn} that draws in a cell makes of it. */
    static Cell at(List<Drawn> drawn, int x, int y, int z) {
        for (Drawn each : drawn) {
            if (each.hasRow(y)) {
                Cell cell = each.at(x, y, z);
                if (cell != Cell.LEFT) {
                    return cell;
                }
            }
        }
        return Cell.LEFT;
    }
}
