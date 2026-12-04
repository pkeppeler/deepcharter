package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.layer.CaveCrateBlock;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.RoomSeal;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Crate caves (#1653): in each chunk, one small cave in the solid rock of each built layer, away from every shaft, cave
 * and the Conduit, with deep crates ({@link CaveCrateBlock}) on its floor that roll the crate table of its layer. A
 * cave carves only where all of its box and a block round it are the layer's natural rock, so it never opens onto a
 * shaft or another cave, and stays hidden until a pod bores to it; the scanner glints at its crates from the tier that
 * glints at a find.
 *
 * <p>One feature serves every layer, listed last in decoration step 10 by every layer's biomes: a placed feature runs
 * once a chunk, and one that follows the claim features sorts after them, so no feature already in that step moves to
 * another index and grows differently (ADR 0015, {@code CampaignDecorationStepsTest}). It reads and writes only its own
 * chunk (ADR 0088): a cave's centre is moved in from the chunk's sides so its box and the rock round it fit inside.
 *
 * @param caves the cave of each layer
 */
public record CrateCaveFeature(List<Cave> caves) implements Feature {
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
                        Codec.intRange(1, 3).fieldOf("layer").forGetter(Cave::layer),
                        Codec.intRange(0, Integer.MAX_VALUE).fieldOf("min_row").forGetter(Cave::minRow),
                        Codec.intRange(0, Integer.MAX_VALUE).fieldOf("max_row").forGetter(Cave::maxRow),
                        Codec.intRange(1, 6).fieldOf("min_crates").forGetter(Cave::minCrates),
                        Codec.intRange(1, 6).fieldOf("max_crates").forGetter(Cave::maxCrates),
                        Codec.floatRange(0, 1).fieldOf("chance").forGetter(Cave::chance),
                        Codec.intRange(1, 64).fieldOf("tries").forGetter(Cave::tries),
                        Codec.intRange(1, 5).fieldOf("half_width").forGetter(Cave::halfWidth),
                        Codec.intRange(1, 3).fieldOf("half_height").forGetter(Cave::halfHeight))
                .apply(instance, Cave::new));
    }

    /** How far, in blocks across, a crate cave keeps from the Conduit's line. */
    static final int CONDUIT_CLEARANCE = 24;

    public static final MapCodec<CrateCaveFeature> CODEC = RecordCodecBuilder.mapCodec(
            instance -> instance.group(Cave.CODEC.listOf().fieldOf("caves").forGetter(CrateCaveFeature::caves))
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
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        ChunkAccess chunk = level.getChunk(origin);
        boolean placed = false;
        for (Cave cave : caves) {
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
                if (carve(level, chunk, random, at, cave, band.get())) {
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
    private static Optional<Band> bandOf(WorldGenLevel level, ChunkGenerator generator, int layer) {
        if (generator.getBiomeSource() instanceof BandBiomeSource source) {
            return layer <= source.layers().size()
                    ? Optional.of(LayerChain.layerBand(generator, level, layer, "A crate cave"))
                    : Optional.empty();
        }
        return LayerChain.layerAt(level.getLevel(), level.getMinY()).filter(band -> band.layer() == layer);
    }

    /** Carves one cave round {@code origin} and stands its crates on its floor, if the rock there allows it. */
    private static boolean carve(
            WorldGenLevel level, ChunkAccess chunk, RandomSource random, BlockPos origin, Cave cave, Band band) {
        ChunkPos chunkPos = chunk.getPos();
        int rx = cave.halfWidth() + random.nextInt(2);
        int rz = cave.halfWidth() + random.nextInt(2);
        int ry = cave.halfHeight();
        int cx = Math.clamp(origin.getX(), chunkPos.getMinBlockX() + rx + 1, chunkPos.getMaxBlockX() - rx - 1);
        int cz = Math.clamp(origin.getZ(), chunkPos.getMinBlockZ() + rz + 1, chunkPos.getMaxBlockZ() - rz - 1);
        int cy = origin.getY();
        if (cy - ry - 1 < chunk.getMinY() || cy + ry + 1 >= chunk.getMinY() + chunk.getHeight()) {
            return false;
        }
        if (nearConduit(level, cx, cz)) {
            return false;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -rx - 1; dx <= rx + 1; dx++) {
            for (int dy = -ry - 1; dy <= ry + 1; dy++) {
                for (int dz = -rz - 1; dz <= rz + 1; dz++) {
                    if (!isSolidGround(chunk.getBlockState(pos.set(cx + dx, cy + dy, cz + dz)))) {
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
        List<BlockPos> carved = new ArrayList<>();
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

    /**
     * Whether {@code (x, z)} is within {@link #CONDUIT_CLEARANCE} of the Conduit's line, when the colony has a site.
     */
    private static boolean nearConduit(WorldGenLevel level, int x, int z) {
        MinecraftServer server = level.getServer();
        if (server == null) {
            return false;
        }
        Optional<BlockPos> conduit = Colony.plannedAnchor(server, ColonyAnchor.CONDUIT);
        return conduit.isPresent()
                && Math.abs(conduit.get().getX() - x) <= CONDUIT_CLEARANCE
                && Math.abs(conduit.get().getZ() - z) <= CONDUIT_CLEARANCE;
    }
}
