package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.CaveCrateBlock;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.RoomSeal;
import io.github.pkeppeler.deepcharter.layer.gen.DrawsAfterLining.Cell;
import io.github.pkeppeler.deepcharter.layer.gen.DrawsAfterLining.Drawn;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Crate caves (#1653): in each chunk, a small sealed cave with deep crates ({@link CaveCrateBlock}) in the rock of each
 * built layer. One feature serves every layer, so it sorts last in its decoration step (ADR 0015). It reads and writes
 * only its own chunk (ADR 0088): a cave's centre is moved in from the chunk's sides so its box and the rock round it
 * fit inside, and its air stays out of a neighbour's lining's reach ({@link #EDGE}).
 *
 * @param caves   the cave of each layer
 * @param clearOf features of the layer whose ground no cave cuts, though it looks like any rock: a river's bank and bed
 *                (#2717)
 */
public record CrateCaveFeature(List<Cave> caves, List<ResourceKey<Feature>> clearOf) implements Feature {
    /** Sets the caves' random apart from any other feature seeded from the same chunk. */
    private static final int SALT = 1653_000;

    /**
     * How far a cave's air keeps from its chunk's sides: past the reach of layer 3's lining and its seals (depth 1 in
     * line_hollows.json, plus {@link AirFaceLiningFeature#SEAL_MARGIN}). A neighbour chunk lined before or after the
     * cave then reads the same cells, so the world does not hang on the order chunks generate in. A 9-wide cave still
     * fits.
     */
    public static final int EDGE = 1 + AirFaceLiningFeature.SEAL_MARGIN;

    /** The random blocks a cave's half width gains along x and z, each drawn apart: 0 up to this. */
    private static final int WIDTH_JITTER = 1;

    /**
     * The widest a cave's air reaches from its centre along x or z: the most that fits its chunk with {@link #EDGE}
     * blocks of rock to each side, so the centre {@code carve} clamps into always has room.
     */
    private static final int MAX_RADIUS = (16 - 1 - 2 * EDGE) / 2;

    /** The most {@link Cave#halfWidth()} may be: with its jitter, it still fits {@link #MAX_RADIUS}. */
    public static final int MAX_HALF_WIDTH = MAX_RADIUS - WIDTH_JITTER;

    /** The most {@link Cave#halfHeight()} may be. */
    public static final int MAX_HALF_HEIGHT = 3;

    /** The most cells a cave's air spans along x or z. */
    static final int MAX_SPAN = 2 * MAX_RADIUS + 1;

    /** The most rows a cave's air spans. */
    static final int MAX_HEIGHT = 2 * MAX_HALF_HEIGHT + 1;

    /**
     * The crate cave of one layer.
     *
     * @param layer     the layer, counted from 1, whose rows it carves in and whose crate table its crates roll
     * @param minRow    the lowest row of its centre, above the layer's floor
     * @param maxRow    the highest
     * @param minCrates the fewest crates on its floor
     * @param maxCrates the most
     * @param chance    the share of chunks that try for one
     * @param tries     places tried in such a chunk until one is solid all round: more where the layer is mostly
     *                  cavern
     * @param halfWidth half the cave's width along x and z, before a random block more
     * @param halfHeight half its height
     */
    public record Cave(
            int layer,
            int minRow,
            int maxRow,
            int minCrates,
            int maxCrates,
            float chance,
            int tries,
            int halfWidth,
            int halfHeight) {
        static final Codec<Cave> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Codec.intRange(1, CaveCrateBlock.DEEPEST_LAYER)
                                .fieldOf("layer")
                                .forGetter(Cave::layer),
                        Codec.intRange(0, Integer.MAX_VALUE).fieldOf("min_row").forGetter(Cave::minRow),
                        Codec.intRange(0, Integer.MAX_VALUE).fieldOf("max_row").forGetter(Cave::maxRow),
                        Codec.intRange(1, 6).fieldOf("min_crates").forGetter(Cave::minCrates),
                        Codec.intRange(1, 6).fieldOf("max_crates").forGetter(Cave::maxCrates),
                        Codec.floatRange(0, 1).fieldOf("chance").forGetter(Cave::chance),
                        Codec.intRange(1, 64).fieldOf("tries").forGetter(Cave::tries),
                        Codec.intRange(1, MAX_HALF_WIDTH).fieldOf("half_width").forGetter(Cave::halfWidth),
                        Codec.intRange(1, MAX_HALF_HEIGHT)
                                .fieldOf("half_height")
                                .forGetter(Cave::halfHeight))
                .apply(instance, Cave::new));
    }

    public static final MapCodec<CrateCaveFeature> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                    Cave.CODEC.listOf().fieldOf("caves").forGetter(CrateCaveFeature::caves),
                    ResourceKey.codec(Registries.FEATURE)
                            .listOf()
                            .optionalFieldOf("clear_of", List.of())
                            .forGetter(CrateCaveFeature::clearOf))
            .apply(instance, CrateCaveFeature::new));

    public static void register() {
        Registry.register(
                BuiltInRegistries.FEATURE_TYPE,
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "crate_cave"),
                CODEC);
    }

    @Override
    public MapCodec<CrateCaveFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource unused, BlockPos origin) {
        ChunkAccess chunk = level.getChunk(origin);
        // Not the decoration random: it is seeded by the feature's index in its step, and this one feature sits at
        // another index in a world with fewer bands (a cost window), which would carve other caves there. Each cave
        // entry draws from the world seed and the chunk alone.
        WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(0L));
        long decoration = random.setDecorationSeed(
                level.getSeed(), chunk.getPos().getMinBlockX(), chunk.getPos().getMinBlockZ());
        boolean placed = false;
        List<Drawn> drawn = DrawsAfterLining.all(clearOf, level, chunk.getPos());
        for (int entry = 0; entry < caves.size(); entry++) {
            Cave cave = caves.get(entry);
            random.setFeatureSeed(decoration, entry, SALT);
            Optional<Band> band = bandOf(level, generator, cave.layer());
            if (band.isEmpty() || random.nextFloat() >= cave.chance()) {
                continue;
            }
            // A try fails where the box meets a cave, a shaft or anything placed; more tries let the cavernous
            // layers hold caves too.
            for (int attempt = 0; attempt < cave.tries(); attempt++) {
                int row = random.nextIntBetweenInclusive(cave.minRow(), cave.maxRow());
                BlockPos at = new BlockPos(
                        chunk.getPos().getMinBlockX() + random.nextInt(16),
                        band.get().minY() + row,
                        chunk.getPos().getMinBlockZ() + random.nextInt(16));
                if (carve(chunk, random, at, cave, band.get(), drawn)) {
                    placed = true;
                    break;
                }
            }
        }
        return placed;
    }

    /**
     * The band of {@code layer} in this level: a band of a campaign world, or the whole of a layer dimension that is
     * that layer; empty where the level has no such layer.
     */
    static Optional<Band> bandOf(WorldGenLevel level, ChunkGenerator generator, int layer) {
        if (generator.getBiomeSource() instanceof BandBiomeSource source) {
            return layer <= source.layers().size()
                    ? Optional.of(LayerChain.layerBand(generator, level, layer, "A crate cave"))
                    : Optional.empty();
        }
        return LayerChain.layerAt(level.getLevel(), level.getMinY()).filter(band -> band.layer() == layer);
    }

    /**
     * Carves one cave round {@code origin} and stands its crates on its floor, if the rock there allows it: its half
     * width gains {@code 0} to {@link #WIDTH_JITTER} blocks along each of x and z, drawn in that order first, and its
     * centre moves in from the chunk's sides to fit.
     */
    public static boolean carve(ChunkAccess chunk, RandomSource random, BlockPos origin, Cave cave, Band band) {
        return carve(chunk, random, origin, cave, band, List.of());
    }

    private static boolean carve(
            ChunkAccess chunk, RandomSource random, BlockPos origin, Cave cave, Band band, List<Drawn> drawn) {
        ChunkPos chunkPos = chunk.getPos();
        int rx = cave.halfWidth() + random.nextInt(WIDTH_JITTER + 1);
        int rz = cave.halfWidth() + random.nextInt(WIDTH_JITTER + 1);
        int ry = cave.halfHeight();
        int cx = Math.clamp(origin.getX(), chunkPos.getMinBlockX() + rx + EDGE, chunkPos.getMaxBlockX() - rx - EDGE);
        int cz = Math.clamp(origin.getZ(), chunkPos.getMinBlockZ() + rz + EDGE, chunkPos.getMaxBlockZ() - rz - EDGE);
        int cy = origin.getY();
        if (cy - ry - 1 < chunk.getMinY() || cy + ry + 1 >= chunk.getMinY() + chunk.getHeight()) {
            return false;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -rx - 1; dx <= rx + 1; dx++) {
            for (int dy = -ry - 1; dy <= ry + 1; dy++) {
                for (int dz = -rz - 1; dz <= rz + 1; dz++) {
                    if (!isSolidGround(chunk.getBlockState(pos.set(cx + dx, cy + dy, cz + dz)))
                            || DrawsAfterLining.at(drawn, cx + dx, cy + dy, cz + dz) != Cell.LEFT) {
                        return false;
                    }
                }
            }
        }
        // Seal the box first, as every hollow cut in a layer is (the M2 rules): lava and gas the zone fill left in it
        // become the rock of the row, so none of it is next to the carved air.
        for (int dx = -rx - 1; dx <= rx + 1; dx++) {
            for (int dy = -ry - 1; dy <= ry + 1; dy++) {
                for (int dz = -rz - 1; dz <= rz + 1; dz++) {
                    if (RoomSeal.needsSealing(chunk.getBlockState(pos.set(cx + dx, cy + dy, cz + dz)))) {
                        chunk.setBlockState(
                                pos, LayerBlocks.stratum(band, cy + dy).defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
        Set<BlockPos> carved = new LinkedHashSet<>();
        for (int dx = -rx; dx <= rx; dx++) {
            for (int dy = -ry; dy <= ry; dy++) {
                for (int dz = -rz; dz <= rz; dz++) {
                    double shape =
                            (double) dx * dx / (rx * rx) + (double) dy * dy / (ry * ry) + (double) dz * dz / (rz * rz);
                    if (shape <= 1.0) {
                        chunk.setBlockState(
                                pos.set(cx + dx, cy + dy, cz + dz),
                                Blocks.AIR.defaultBlockState(),
                                Block.UPDATE_CLIENTS);
                        carved.add(pos.immutable());
                    }
                }
            }
        }
        // The floor: carved cells on rock, where a crate stands.
        List<BlockPos> floor = new ArrayList<>(
                carved.stream().filter(at -> !carved.contains(at.below())).toList());
        int crates = Math.min(
                floor.size(),
                random.nextIntBetweenInclusive(cave.minCrates(), Math.max(cave.minCrates(), cave.maxCrates())));
        for (int i = 0; i < crates; i++) {
            BlockPos at = floor.remove(random.nextInt(floor.size()));
            Direction facing = Direction.Plane.HORIZONTAL.getRandomDirection(random);
            chunk.setBlockState(at, LayerBlocks.CAVE_CRATE.in(cave.layer(), facing), Block.UPDATE_CLIENTS);
        }
        return true;
    }

    /**
     * What a crate cave may be cut into: the layer's rock and what the zone fill put in it (ore, a find, Densestone,
     * gas, a lava source), but no air, no flowing fluid and nothing placed. So a cave never opens onto a cave, a shaft,
     * a structure or a lava fall.
     */
    private static boolean isSolidGround(BlockState state) {
        if (state.is(Blocks.LAVA)) {
            return state.getFluidState().isSource();
        }
        return state.is(HazardBlocks.NATURAL_ROCK)
                || state.is(HazardBlocks.COMPANY_ROCK)
                || state.is(FindRegistry.FINDS);
    }
}
