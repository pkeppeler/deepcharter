package io.github.pkeppeler.deepcharter.layer.gen;

import io.github.pkeppeler.deepcharter.layer.gen.DrawsAfterLining.Cell;
import io.github.pkeppeler.deepcharter.layer.gen.DrawsAfterLining.Drawn;
import java.util.BitSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.jspecify.annotations.Nullable;

/**
 * Says for {@link AirFaceLiningFeature} whether a block of a chunk lies near an open cell. There are two ways to read
 * the cells, with one answer: all of them once into a map, or those around each block as it is asked for.
 */
public abstract sealed class OpenCells {
    /**
     * From how many seals per row of the band the map is the cheaper way. The map's cost is the rows it reads and
     * hardly the seals, the other's is the seals alone. Measured on whole bands (#2563): layer 4, at about 3 seals a
     * row, took 1.5 ms a chunk with the map and 0.9 ms without; layer 5, at about 14, took 1.5 ms with it and 2.5 ms
     * without.
     */
    private static final int MAP_FROM_SEALS_PER_ROW = 8;

    /**
     * Whether an open cell lies within {@code distance} blocks of chunk cell {@code x}, {@code y}, {@code z} along an
     * axis.
     */
    public abstract boolean near(int x, int y, int z, int distance);

    /** The cheaper way to ask once for each of {@code seals} blocks of the rows {@code low} to {@code high}. */
    static OpenCells forSeals(
            int seals, WorldGenLevel level, ChunkAccess chunk, int low, int high, int reach, List<Drawn> later) {
        return seals >= MAP_FROM_SEALS_PER_ROW * (high - low + 1)
                ? map(level, chunk, low, high, reach, later)
                : each(level, chunk, later);
    }

    /**
     * Reads every cell up to {@code reach} blocks from the chunk's rows {@code low} to {@code high}, now. A cell of
     * {@code later} is as that will leave it.
     */
    public static OpenCells map(
            WorldGenLevel level, ChunkAccess chunk, int low, int high, int reach, List<Drawn> later) {
        return Mapped.read(level, chunk, low, high, reach, later);
    }

    /** Reads the cells around a block when it is asked for. A cell of {@code later} is as that will leave it. */
    public static OpenCells each(WorldGenLevel level, ChunkAccess chunk, List<Drawn> later) {
        return new Each(level, chunk, later);
    }

    /**
     * The home chunk is read directly and a neighbour through the level. A cell outside the level is closed, as
     * {@link Mapped} has it.
     */
    private static final class Each extends OpenCells {
        private final WorldGenLevel level;
        private final ChunkAccess chunk;
        private final List<Drawn> later;
        private final BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();

        private Each(WorldGenLevel level, ChunkAccess chunk, List<Drawn> later) {
            this.later = later;
            this.level = level;
            this.chunk = chunk;
        }

        @Override
        public boolean near(int x, int y, int z, int distance) {
            int firstX = chunk.getPos().getMinBlockX();
            int firstZ = chunk.getPos().getMinBlockZ();
            for (Direction side : Direction.values()) {
                for (int step = 1; step <= distance; step++) {
                    int atX = x + side.getStepX() * step;
                    int atZ = z + side.getStepZ() * step;
                    cell.set(firstX + atX, y + side.getStepY() * step, firstZ + atZ);
                    if (chunk.isOutsideBuildHeight(cell.getY())) {
                        break;
                    }
                    if (isOpen(((atX | atZ) & ~15) == 0)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private boolean isOpen(boolean home) {
            Cell drawn = DrawsAfterLining.at(later, cell.getX(), cell.getY(), cell.getZ());
            return drawn == Cell.LEFT
                    ? AirFaceLiningFeature.isOpen(home ? chunk.getBlockState(cell) : level.getBlockState(cell))
                    : drawn == Cell.OPEN;
        }
    }

    /**
     * Which cells around a chunk's band are open, read once before the chunk is lined: the chunk's columns and
     * {@code reach} columns of its neighbours, from {@code reach} rows below the band to {@code reach} rows above it.
     * A cell outside the level is closed: only a level cut to a band's rows (the cost test's windows, ADR 0086) reads
     * past its edge, and the campaign world it is cut from has rock there, never a cavern. Lining never opens or
     * closes a cell (neither the lining nor the rock is open), so the cells read before it are the cells it would see.
     */
    private static final class Mapped extends OpenCells {
        private final int reach;
        private final int low;
        private final int width;
        private final int rows;
        private final BitSet open;
        private @Nullable BlockState lastState;
        private boolean lastOpen;

        private Mapped(int reach, int low, int rows) {
            this.reach = reach;
            this.low = low;
            this.width = 16 + 2 * reach;
            this.rows = rows;
            this.open = new BitSet(width * width * rows);
        }

        static Mapped read(WorldGenLevel level, ChunkAccess chunk, int low, int high, int reach, List<Drawn> later) {
            Mapped cells = new Mapped(reach, low - reach, high - low + 1 + 2 * reach);
            ChunkPos home = chunk.getPos();
            for (int chunkX = home.x() - 1; chunkX <= home.x() + 1; chunkX++) {
                for (int chunkZ = home.z() - 1; chunkZ <= home.z() + 1; chunkZ++) {
                    ChunkAccess source =
                            chunkX == home.x() && chunkZ == home.z() ? chunk : level.getChunk(chunkX, chunkZ);
                    cells.readFrom(source, (chunkX - home.x()) * 16, (chunkZ - home.z()) * 16);
                }
            }
            for (Drawn drawn : later) {
                cells.redraw(drawn, home, chunk);
            }
            return cells;
        }

        /** Takes the cells of {@code drawn} as it will leave them; one outside the level stays closed. */
        private void redraw(Drawn drawn, ChunkPos home, ChunkAccess chunk) {
            for (int y = Math.max(low, chunk.getMinY()); y < low + rows && !chunk.isOutsideBuildHeight(y); y++) {
                if (!drawn.hasRow(y)) {
                    continue;
                }
                for (int x = -reach; x < 16 + reach; x++) {
                    for (int z = -reach; z < 16 + reach; z++) {
                        Cell cell = drawn.at(home.getMinBlockX() + x, y, home.getMinBlockZ() + z);
                        if (cell != Cell.LEFT) {
                            open.set(index(x, y, z), cell == Cell.OPEN);
                        }
                    }
                }
            }
        }

        /**
         * Reads the cells of {@code source}, whose first column is {@code offsetX}, {@code offsetZ} from the home
         * chunk's.
         */
        private void readFrom(ChunkAccess source, int offsetX, int offsetZ) {
            int fromX = Math.max(-reach, offsetX);
            int toX = Math.min(15 + reach, offsetX + 15);
            int fromZ = Math.max(-reach, offsetZ);
            int toZ = Math.min(15 + reach, offsetZ + 15);
            if (fromX > toX || fromZ > toZ) {
                return;
            }
            int top = low + rows - 1;
            int y = low;
            while (y <= top) {
                int sectionTop = Math.min(top, ((y >> 4) << 4) + 15);
                int index = source.getSectionIndex(y);
                // Outside the level a cell is closed, so its bit stays clear.
                LevelChunkSection section =
                        index < 0 || index >= source.getSectionsCount() ? null : source.getSection(index);
                if (section != null && section.hasOnlyAir()) {
                    fill(fromX, toX, fromZ, toZ, y, sectionTop);
                } else if (section != null && section.maybeHas(AirFaceLiningFeature::isOpen)) {
                    for (int row = y; row <= sectionTop; row++) {
                        for (int x = fromX; x <= toX; x++) {
                            for (int z = fromZ; z <= toZ; z++) {
                                if (isOpenCached(section.getBlockState(x - offsetX, row & 15, z - offsetZ))) {
                                    open.set(index(x, row, z));
                                }
                            }
                        }
                    }
                }
                y = sectionTop + 1;
            }
        }

        private void fill(int fromX, int toX, int fromZ, int toZ, int fromY, int toY) {
            for (int row = fromY; row <= toY; row++) {
                for (int x = fromX; x <= toX; x++) {
                    // z is the innermost index, so a row of z is one run of bits.
                    open.set(index(x, row, fromZ), index(x, row, toZ) + 1);
                }
            }
        }

        /**
         * {@link AirFaceLiningFeature#isOpen}, remembering the last state that is not air: most cells read are air or
         * the same rock.
         */
        private boolean isOpenCached(BlockState state) {
            if (state.isAir()) {
                return true;
            }
            if (state != lastState) {
                lastState = state;
                lastOpen = AirFaceLiningFeature.isOpen(state);
            }
            return lastOpen;
        }

        @Override
        public boolean near(int x, int y, int z, int distance) {
            for (int step = 1; step <= distance; step++) {
                if (open.get(index(x + step, y, z))
                        || open.get(index(x - step, y, z))
                        || open.get(index(x, y + step, z))
                        || open.get(index(x, y - step, z))
                        || open.get(index(x, y, z + step))
                        || open.get(index(x, y, z - step))) {
                    return true;
                }
            }
            return false;
        }

        private int index(int x, int y, int z) {
            return ((y - low) * width + x + reach) * width + z + reach;
        }
    }
}
