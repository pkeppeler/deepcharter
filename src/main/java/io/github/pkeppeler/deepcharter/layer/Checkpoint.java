package io.github.pkeppeler.deepcharter.layer;

import net.minecraft.core.BlockPos;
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

    /** The hall's middle, at its lowest open row, in a world of {@code seed} with its layer in {@code band}. */
    public static BlockPos middle(long seed, LayerChain.Band band) {
        WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(seed ^ SALT));
        double angle = random.nextDouble() * 2 * Math.PI;
        double radius = MIN_RADIUS + random.nextDouble() * (MAX_RADIUS - MIN_RADIUS);
        return new BlockPos(
                (int) Math.floor(radius * Math.cos(angle)),
                Zones.span(band, ZONE).low() + FLOOR,
                (int) Math.floor(radius * Math.sin(angle)));
    }
}
