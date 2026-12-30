package io.github.pkeppeler.deepcharter.layer.gen;

import io.github.pkeppeler.deepcharter.layer.FixedSites;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.jspecify.annotations.Nullable;

/**
 * A feature of layer 7 (#2813) that cuts a place too large for a chunk, by a rule of the world seed and of where its
 * {@link FixedSites} lie: what stands in a cell follows from where the cell is, so each chunk draws its own part and
 * reads no other (ADR 0088).
 */
interface Carving extends DrawsAfterLining {
    TagKey<Biome> OSSUARY = TagKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("deepcharter", "ossuary"));

    /** One column of the place, asked from its lowest row up. */
    interface Column {
        /** What stands in the row {@code y}; null leaves the cell as it is. */
        @Nullable
        BlockState at(int y);
    }

    /** The lowest row it draws in. */
    int low();

    /** The highest row it draws in. */
    int high();

    /** The columns of one world's place: null where it draws nothing. */
    interface Columns {
        @Nullable
        Column at(int x, int z);
    }

    /** What it draws in {@code level}. */
    Columns columns(ServerLevel level);

    @Override
    default boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource unused, BlockPos origin) {
        ChunkAccess chunk = level.getChunk(origin);
        int firstX = chunk.getPos().getMinBlockX();
        int firstZ = chunk.getPos().getMinBlockZ();
        int low = Math.max(low(), chunk.getMinY());
        int high = Math.min(high(), chunk.getMinY() + chunk.getHeight() - 1);
        // The game runs the features of the biomes round a chunk in it too, so ground from before the layer gets here.
        if (low > high
                || !chunk.getNoiseBiome(QuartPos.fromBlock(firstX), QuartPos.fromBlock(low), QuartPos.fromBlock(firstZ))
                        .is(OSSUARY)) {
            return false;
        }
        ChunkWrites writes = new ChunkWrites(chunk);
        Columns columns = columns(level.getLevel());
        boolean placed = false;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                Column column = columns.at(firstX + x, firstZ + z);
                if (column == null) {
                    continue;
                }
                for (int y = low; y <= high; y++) {
                    BlockState state = column.at(y);
                    if (state != null) {
                        writes.set(x, y, z, state);
                        placed = true;
                    }
                }
            }
        }
        return placed;
    }

    @Override
    default Optional<Drawn> around(WorldGenLevel level, ChunkPos home) {
        return Optional.of(new Around(this, columns(level.getLevel()), home));
    }

    /** The columns of a chunk and those beside it, each worked out once. */
    final class Around implements Drawn {
        private static final int SPAN = 48;

        private final Carving carving;
        private final int firstX;
        private final int firstZ;
        private final @Nullable Column[] columns = new Column[SPAN * SPAN];
        private final boolean[] known = new boolean[SPAN * SPAN];
        private final Columns places;

        Around(Carving carving, Columns places, ChunkPos home) {
            this.carving = carving;
            this.places = places;
            this.firstX = home.getMinBlockX() - 16;
            this.firstZ = home.getMinBlockZ() - 16;
        }

        @Override
        public boolean hasRow(int y) {
            return y >= carving.low() && y <= carving.high();
        }

        @Override
        public Cell at(int x, int y, int z) {
            int index = (x - firstX) * SPAN + z - firstZ;
            if (!known[index]) {
                columns[index] = places.at(x, z);
                known[index] = true;
            }
            Column column = columns[index];
            BlockState state = column == null ? null : column.at(y);
            return state == null ? Cell.LEFT : AirFaceLiningFeature.isOpen(state) ? Cell.OPEN : Cell.CLOSED;
        }
    }

    /**
     * The square of ground, {@code size} blocks a side, that a place lies in the middle of: every square has one.
     *
     * @param turned whether the place lies along z, not x
     */
    record Plot(int middleX, int middleZ, boolean turned, long hash) {
        static Plot of(long seed, long salt, int size, int x, int z) {
            // The squares lie at an offset of the seed's, so no place has the world's origin at its corner.
            int shiftX = Math.floorMod(mix(seed ^ salt), size);
            int shiftZ = Math.floorMod(mix(seed ^ salt * 31), size);
            int cellX = Math.floorDiv(x + shiftX, size);
            int cellZ = Math.floorDiv(z + shiftZ, size);
            long hash = mix(seed ^ salt ^ cellX * 0x9E3779B97F4A7C15L ^ mix(cellZ * 0xC2B2AE3D27D4EB4FL));
            return new Plot(cellX * size - shiftX + size / 2, cellZ * size - shiftZ + size / 2, (hash & 1) == 0, hash);
        }

        CarvedPlace place(int floor) {
            return new CarvedPlace(new BlockPos(middleX, floor, middleZ), turned ? Direction.SOUTH : Direction.EAST);
        }

        /** How far {@code x}, {@code z} lies along the place from its middle. */
        int along(int x, int z) {
            return turned ? z - middleZ : x - middleX;
        }

        /** How far it lies across it. */
        int across(int x, int z) {
            return turned ? x - middleX : z - middleZ;
        }

        /** A share from 0 to 1 for {@code of} in this plot, always the same. */
        double share(long of) {
            return (mix(hash ^ of * 0xD6E8FEB86659FD93L) >>> 11) * 0x1.0p-53;
        }

        private static long mix(long value) {
            long mixed = (value ^ value >>> 30) * 0xBF58476D1CE4E5B9L;
            mixed = (mixed ^ mixed >>> 27) * 0x94D049BB133111EBL;
            return mixed ^ mixed >>> 31;
        }
    }
}
