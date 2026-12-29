package io.github.pkeppeler.deepcharter.layer;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;

/**
 * Where Checkpoint's hall stands (#2717, LORE layer 6): one in each world, in the bottom zone of layer 6, drawn from
 * the world seed alone as the Badger's shrine is ({@link BadgerShrine}). The hall is wider than a chunk, so every
 * chunk it touches draws its own part ({@code CheckpointFeature}).
 */
public final class Checkpoint {
    /** The layer the hall is in. */
    public static final int LAYER = 6;

    /** The zone of {@link #LAYER} it is in: the bottom one, which has its name. */
    public static final int ZONE = 2;

    /** Blocks from the hall's middle to its ends, along the way through the gate (east and west). */
    public static final int HALF_LENGTH = 24;

    /** Blocks from its middle to its sides. */
    public static final int HALF_WIDTH = 16;

    /** Blocks of rock kept whole round the hall. */
    public static final int SHELL = 3;

    /** Rows of open space over its floor. */
    public static final int HEIGHT = 22;

    /** Rows from the zone's lowest to the hall's lowest open row. */
    private static final int FLOOR = 30;

    /** The nearest the hall's middle lies to the world's origin, in blocks, and the furthest: the shrine's. */
    private static final int MIN_RADIUS = 96;

    private static final int MAX_RADIUS = 192;

    /** Sets the hall's draw apart from every other feature seeded from the world. */
    private static final long SALT = 2717_000L;

    private Checkpoint() {}

    /** Sites the seed gives in each ring after the first. */
    private static final int SITES_A_RING = 4;

    /** Rings of sites: past 4,800 blocks out a world has none. */
    private static final int RINGS = 49;

    /**
     * The sites that {@code seed} gives the hall, nearest ring first: one in the ring of the
     * shrine's distance, then {@link #SITES_A_RING} in each ring past it. Which of them holds it is {@link
     * CheckpointSites}'s to say.
     */
    public static List<BlockPos> sites(long seed, LayerChain.Band band) {
        WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(seed ^ SALT));
        List<BlockPos> sites = new ArrayList<>();
        for (int i = 0; i < 1 + (RINGS - 1) * SITES_A_RING; i++) {
            int ring = (i + SITES_A_RING - 1) / SITES_A_RING;
            double angle = random.nextDouble() * 2 * Math.PI;
            double radius = MIN_RADIUS + (ring + random.nextDouble()) * (MAX_RADIUS - MIN_RADIUS);
            sites.add(at(band, (int) Math.floor(radius * Math.cos(angle)), (int) Math.floor(radius * Math.sin(angle))));
        }
        return sites;
    }

    /** The hall's middle, at its lowest open row, over this column. */
    static BlockPos at(LayerChain.Band band, int x, int z) {
        return new BlockPos(x, Zones.span(band, ZONE).low() + FLOOR, z);
    }

    /** Whether {@code cell} is in the open space of the hall round {@code middle}, or in the rock of its cut corners. */
    static boolean holds(BlockPos middle, BlockPos cell) {
        int up = cell.getY() - middle.getY();
        return Math.abs(cell.getX() - middle.getX()) <= HALF_LENGTH
                && Math.abs(cell.getZ() - middle.getZ()) <= HALF_WIDTH
                && up >= 0
                && up < HEIGHT;
    }

    /** Every chunk the hall round {@code middle} draws a part of. */
    public static List<ChunkPos> chunks(BlockPos middle) {
        List<ChunkPos> chunks = new ArrayList<>();
        int across = HALF_LENGTH + SHELL;
        int along = HALF_WIDTH + SHELL;
        for (int x = (middle.getX() - across) >> 4; x <= (middle.getX() + across) >> 4; x++) {
            for (int z = (middle.getZ() - along) >> 4; z <= (middle.getZ() + along) >> 4; z++) {
                chunks.add(new ChunkPos(x, z));
            }
        }
        return chunks;
    }
}
