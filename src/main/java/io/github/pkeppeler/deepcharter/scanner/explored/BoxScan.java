package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.scanner.ScanArea;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jspecify.annotations.Nullable;

/**
 * One look of a scanner that reads all round the pod (#2291, ADR 0238): every block of the box, by the 16-block cube,
 * the nearest cube first. It is read a few cubes at a time ({@link #goOn}), as the box is two and a half million
 * blocks.
 */
final class BoxScan implements Scan {
    /** What a cube costs that shows what it showed before: about 33 us. */
    static final int READ_COST = 1;

    /** What one costs besides when it is written, unpacked, compared and packed again: about 100 us. */
    static final int WRITE_COST = 4;

    private final ResourceKey<Level> level;
    private final int tier;
    private final BoundingBox box;

    /** The cubes of the box, the nearest first, as {@link SectionPos#asLong}. */
    private final long[] cubes;

    private int next;

    /** By chunk, the lowest row of the open air of each column. */
    private final Long2ObjectOpenHashMap<int[]> skies = new Long2ObjectOpenHashMap<>();

    /** The number in the player's map of each block met so far. */
    private final Reference2IntOpenHashMap<BlockState> numbers = new Reference2IntOpenHashMap<>();

    private final short[] seen = new short[ExploredSection.BLOCKS];

    BoxScan(ResourceKey<Level> level, BlockPos origin, int tier) {
        ScanArea area = ScannerTuning.DEFAULT.area(tier);
        this.level = level;
        this.tier = tier;
        this.box = new BoundingBox(
                origin.getX() - area.halfWidth(),
                origin.getY() - area.down(),
                origin.getZ() - area.halfWidth(),
                origin.getX() + area.halfWidth(),
                origin.getY() + area.up(),
                origin.getZ() + area.halfWidth());
        long[] inBox = SectionPos.betweenClosedStream(
                        box.minX() >> 4,
                        box.minY() >> 4,
                        box.minZ() >> 4,
                        box.maxX() >> 4,
                        box.maxY() >> 4,
                        box.maxZ() >> 4)
                .mapToLong(SectionPos::asLong)
                .toArray();
        this.cubes = ExploredMap.nearestFirst(inBox, origin);
    }

    @Override
    public boolean done() {
        return next == cubes.length;
    }

    /**
     * Reads the next cubes into {@code map} until {@code budget} is spent, and answers what was spent: up to {@link
     * #WRITE_COST} more, to finish a cube. The blocks at {@code echoes}, where a Tally is now, are left out.
     */
    int goOn(ExploredMap map, LoadedChunks blocks, Set<BlockPos> echoes, int budget, long now) {
        int spent = 0;
        while (spent < budget && !done()) {
            SectionPos at = SectionPos.of(cubes[next++]);
            Optional<LevelChunkSection> cube = blocks.cube(at);
            if (cube.isEmpty()) {
                continue;
            }
            read(map, blocks, echoes, at, cube.get());
            boolean written = map.rememberCube(level, at, seen, tier, now);
            spent += READ_COST + (written ? WRITE_COST : 0);
        }
        return spent;
    }

    private void read(
            ExploredMap map, LoadedChunks blocks, Set<BlockPos> echoes, SectionPos at, LevelChunkSection cube) {
        Arrays.fill(seen, (short) ReadingTable.UNKNOWN);
        int[] sky = skies.computeIfAbsent(
                ChunkPos.pack(at.x(), at.z()), any -> blocks.skyFrom(new ChunkPos(at.x(), at.z())));
        short open = map.number(Reading.OPEN);
        @Nullable BlockState last = null;
        short number = ReadingTable.UNKNOWN;
        for (int y = Math.max(box.minY(), at.minBlockY()); y <= Math.min(box.maxY(), at.maxBlockY()); y++) {
            for (int z = Math.max(box.minZ(), at.minBlockZ()); z <= Math.min(box.maxZ(), at.maxBlockZ()); z++) {
                for (int x = Math.max(box.minX(), at.minBlockX()); x <= Math.min(box.maxX(), at.maxBlockX()); x++) {
                    BlockState state = cube.getBlockState(x & 15, y & 15, z & 15);
                    if (state != last) {
                        number = (short)
                                numbers.computeIfAbsent(state, (BlockState any) -> map.number(Reading.allRound(any)));
                        last = state;
                    }
                    boolean inSky = number == open && y >= sky[(z & 15) << 4 | (x & 15)];
                    seen[ExploredSection.index(x, y, z)] = inSky ? ExploredMap.SKY : number;
                }
            }
        }
        for (BlockPos echo : echoes) {
            if (SectionPos.of(echo).equals(at)) {
                seen[ExploredSection.index(echo.getX(), echo.getY(), echo.getZ())] = ReadingTable.UNKNOWN;
            }
        }
    }
}
