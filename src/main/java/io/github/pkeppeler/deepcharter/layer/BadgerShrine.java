package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;

/**
 * Where the Badger's wreck lies (#2164, LORE section 3): one chunk in each world, in the Quiet, the bottom zone of
 * layer 3, drawn from the world seed alone. Its crew quit in CY 20 and walked down into the Hollows, and the wreck has
 * grown into a shrine with kneeling shapes round it. The shrine's blocks are a layer 3 feature
 * ({@code BadgerShrineFeature}); the pod is set on it when the chunk first loads ({@link BadgerWreck}).
 *
 * <p>The chunk lies {@link #MIN_RADIUS} to {@link #MAX_RADIUS} blocks from the world's origin, at an angle the seed
 * picks. The colony stands at the world spawn, which is near the origin, so the shrine is a walk across the Quiet's
 * floor from the Conduit's shaft, not on it.
 *
 * <p>The shrine is laid out round the corner where the chunk's middle four blocks meet, so the Badger, whose bore is
 * four wide, stands centred on it. In the shrine's own axes {@code u} runs east and {@code v} south from that
 * corner, each from -5 to 4: every block it writes keeps {@code BadgerShrineFeature}'s margin from the chunk's sides
 * (ADR 0088).
 */
public final class BadgerShrine {
    /** The layer the shrine is in. */
    public static final int LAYER = 3;

    /** The zone of {@link #LAYER} it is in: the Quiet, the bottom third. */
    public static final int ZONE = 2;

    /** The nearest the shrine's chunk lies to the world's origin, in blocks. */
    static final int MIN_RADIUS = 96;

    /** The furthest. */
    static final int MAX_RADIUS = 192;

    /** The block east and south of the shrine's middle corner, in its chunk: the chunk's ninth column on each axis. */
    public static final int MIDDLE = 8;

    /** The shrine's offering, the restore's catalyst (#2164): one block of it in the dais, in front of the wreck. */
    public static final OreType OFFERING = OreType.FERMIUM;

    /** Where the offering lies in the shrine's own axes: the middle of the dais's front row, ahead of the pod. */
    public static final int OFFERING_U = 0;

    public static final int OFFERING_V = 2;

    /** Sets the shrine's draw apart from every other feature seeded from the world. */
    private static final long SALT = 2164_000L;

    private BadgerShrine() {}

    /** The one chunk of a world of {@code seed} that holds the shrine. */
    public static ChunkPos chunk(long seed) {
        WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(seed ^ SALT));
        double angle = random.nextDouble() * 2 * Math.PI;
        double radius = MIN_RADIUS + random.nextDouble() * (MAX_RADIUS - MIN_RADIUS);
        return ChunkPos.containing(new BlockPos(
                (int) Math.floor(radius * Math.cos(angle)), 0, (int) Math.floor(radius * Math.sin(angle))));
    }

    /** Whether {@code chunk} is the shrine's in a world of {@code seed}. */
    public static boolean isSite(long seed, ChunkPos chunk) {
        return chunk(seed).equals(chunk);
    }

    /** The block at {@code u}, {@code v} of the shrine's axes and {@code y}, in {@code chunk}. */
    public static BlockPos at(ChunkPos chunk, int u, int y, int v) {
        return new BlockPos(chunk.getMinBlockX() + MIDDLE + u, y, chunk.getMinBlockZ() + MIDDLE + v);
    }

    /** The offering's block: its catalyst's ore. */
    public static BlockState offering() {
        return OreRegistry.block(OFFERING).defaultBlockState();
    }
}
