package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.Zones;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.feature.Feature;
import org.jspecify.annotations.Nullable;

/**
 * The geodes of layer 5's Geode Fields (#2563): closed hollow balls in the rock, a pale shell round a lining of crystal
 * round open space. Nothing of one shows from outside, so a crew finds them by the scanner's caves or by chance.
 *
 * <p>The zone is cut into cells of {@code spacing} by {@code spacing} columns and {@code level_rows} rows, and each
 * cell holds at most one geode, drawn from the world's seed and the cell alone. A chunk draws every geode that can
 * reach it and writes the part that lies in it, so a geode is whole across chunk sides while every chunk still writes
 * only its own blocks, in whatever order they come (ADR 0088).
 *
 * <p>It runs before the zone fill, so ore and hazards roll in the rock that is left. It changes only the layer's rock.
 *
 * @param layer     the layer, counted from 1
 * @param zone      the zone, 0 for the top one
 * @param spacing   columns of a cell, each way
 * @param levelRows rows of a cell
 * @param chance    the chance that a cell holds a geode
 * @param minRadius the least radius of a geode, out to the edge of its shell
 * @param maxRadius the most
 */
public record GeodeFeature(
        int layer, int zone, int spacing, int levelRows, double chance, double minRadius, double maxRadius)
        implements Feature {
    /** How far an axis of a geode may be from its radius, as a share. */
    private static final double SQUASH = 0.18;

    /** Blocks of crystal, inside the shell. */
    private static final double LINING = 1.3;

    /**
     * Blocks of shell: with the crystal, a wall that the layer's lining never looks through, along the most squashed
     * axis too. A chunk cannot tell whether its neighbour has drawn its part of a geode yet, so a thinner wall let the
     * lining turn a hazard beside a geode to rock in one order of chunks and leave it in the other.
     */
    private static final double SHELL = CrateCaveFeature.EDGE / (1 - SQUASH) - LINING + 0.01;

    /** The share of the lining's inner faces that points grow on. */
    private static final float POINTS = 0.4F;

    /** The share of the lining that is bare shell, so that the crystal is broken and the rock shows between. */
    private static final float BARE = 0.5F;

    /** Rows of rock kept over and under every geode, inside its zone. */
    private static final int MARGIN = 4;

    /** Separates this draw from any other that hashes the seed. */
    private static final long DOMAIN = 0x67_656F_6465L;

    public static final MapCodec<GeodeFeature> CODEC = RecordCodecBuilder.<GeodeFeature>mapCodec(instance ->
                    instance.group(
                                    Codec.intRange(1, Integer.MAX_VALUE)
                                            .fieldOf("layer")
                                            .forGetter(GeodeFeature::layer),
                                    Codec.intRange(0, Zones.MAX_COUNT - 1)
                                            .fieldOf("zone")
                                            .forGetter(GeodeFeature::zone),
                                    Codec.intRange(8, 256).fieldOf("spacing").forGetter(GeodeFeature::spacing),
                                    Codec.intRange(8, 256).fieldOf("level_rows").forGetter(GeodeFeature::levelRows),
                                    Codec.doubleRange(0, 1).fieldOf("chance").forGetter(GeodeFeature::chance),
                                    Codec.doubleRange(4, 64)
                                            .fieldOf("min_radius")
                                            .forGetter(GeodeFeature::minRadius),
                                    Codec.doubleRange(4, 64)
                                            .fieldOf("max_radius")
                                            .forGetter(GeodeFeature::maxRadius))
                            .apply(instance, GeodeFeature::new))
            .validate(feature -> feature.minRadius > feature.maxRadius
                    ? DataResult.error(
                            () -> "min_radius " + feature.minRadius + " is over max_radius " + feature.maxRadius)
                    : Zones.requireZone(feature.layer, feature.zone).map(zone -> feature));

    /** One geode: its middle, its radius and how far each axis is stretched. */
    record Geode(double x, double y, double z, double radius, double wide, double tall, double deep) {
        /** How far out ({@code x}, {@code y}, {@code z}) lies, in blocks of a round geode of this radius. */
        double out(double x, double y, double z) {
            double dx = (x - this.x) / wide;
            double dy = (y - this.y) / tall;
            double dz = (z - this.z) / deep;
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }

        boolean open(int x, int y, int z) {
            return out(x + 0.5, y + 0.5, z + 0.5) < radius - SHELL - LINING;
        }
    }

    public static void register() {
        Registry.register(
                BuiltInRegistries.FEATURE_TYPE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "geodes"), CODEC);
    }

    @Override
    public MapCodec<GeodeFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        Band band = LayerChain.layerBand(generator, level, layer, "A geode");
        ChunkAccess chunk = level.getChunk(origin);
        int firstX = chunk.getPos().getMinBlockX();
        int firstZ = chunk.getPos().getMinBlockZ();
        List<Geode> geodes = reaching(level.getSeed(), Zones.span(band, zone), firstX, firstZ);
        boolean placed = false;
        for (Geode geode : geodes) {
            placed |= write(chunk, geode, geodes, random);
        }
        return placed;
    }

    /** Every geode that can have a block in the chunk whose first column is ({@code firstX}, {@code firstZ}). */
    List<Geode> reaching(long seed, Zones.Span rows, int firstX, int firstZ) {
        int reach = Mth.ceil(maxRadius * (1 + SQUASH));
        List<Geode> found = new ArrayList<>();
        for (int cellX = Math.floorDiv(firstX - reach, spacing);
                cellX <= Math.floorDiv(firstX + 15 + reach, spacing);
                cellX++) {
            for (int cellZ = Math.floorDiv(firstZ - reach, spacing);
                    cellZ <= Math.floorDiv(firstZ + 15 + reach, spacing);
                    cellZ++) {
                for (int cellY = 0; cellY < rows.size() / levelRows; cellY++) {
                    Geode geode = draw(seed, rows, cellX, cellY, cellZ);
                    if (geode != null
                            && geode.x() + reach >= firstX
                            && geode.x() - reach <= firstX + 16
                            && geode.z() + reach >= firstZ
                            && geode.z() - reach <= firstZ + 16) {
                        found.add(geode);
                    }
                }
            }
        }
        return found;
    }

    private @Nullable Geode draw(long seed, Zones.Span rows, int cellX, int cellY, int cellZ) {
        RandomSource random = new XoroshiroRandomSource(
                RandomSupport.mixStafford13(seed ^ DOMAIN),
                RandomSupport.mixStafford13(BlockPos.asLong(cellX, cellY, cellZ)));
        if (random.nextDouble() >= chance) {
            return null;
        }
        // The larger ones are the rarer.
        double radius = minRadius + (maxRadius - minRadius) * random.nextDouble() * random.nextDouble();
        double tall = 1 - SQUASH * random.nextDouble();
        double low = rows.low() + MARGIN + radius;
        double high = rows.high() - MARGIN - radius;
        double y = rows.low() + (cellY + random.nextDouble()) * levelRows;
        return new Geode(
                (cellX + random.nextDouble()) * spacing,
                Math.clamp(y, low, Math.max(low, high)),
                (cellZ + random.nextDouble()) * spacing,
                radius,
                1 + SQUASH * (2 * random.nextDouble() - 1),
                tall,
                1 + SQUASH * (2 * random.nextDouble() - 1));
    }

    private static boolean write(ChunkAccess chunk, Geode geode, List<Geode> all, RandomSource random) {
        double reach = geode.radius() * (1 + SQUASH);
        int firstX = chunk.getPos().getMinBlockX();
        int firstZ = chunk.getPos().getMinBlockZ();
        int fromX = Math.max(firstX, Mth.floor(geode.x() - reach));
        int toX = Math.min(firstX + 15, Mth.ceil(geode.x() + reach));
        int fromZ = Math.max(firstZ, Mth.floor(geode.z() - reach));
        int toZ = Math.min(firstZ + 15, Mth.ceil(geode.z() + reach));
        // A level cut to part of a band (the cost test's windows, ADR 0086) holds only some of its rows.
        int fromY = Math.max(chunk.getMinY(), Mth.floor(geode.y() - reach));
        int toY = Math.min(chunk.getMinY() + chunk.getHeight() - 1, Mth.ceil(geode.y() + reach));
        BlockState shell = LayerBlocks.CHALCEDONY.defaultBlockState();
        BlockState crystal = LayerBlocks.LATTICE_CRYSTAL.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        ChunkWrites writes = new ChunkWrites(chunk);
        boolean placed = false;
        for (int y = fromY; y <= toY; y++) {
            for (int x = fromX; x <= toX; x++) {
                for (int z = fromZ; z <= toZ; z++) {
                    double out = geode.out(x + 0.5, y + 0.5, z + 0.5);
                    if (out >= geode.radius()) {
                        continue;
                    }
                    pos.set(x, y, z);
                    BlockState there = chunk.getBlockState(pos);
                    boolean open = out < geode.radius() - SHELL - LINING;
                    // Two that meet are one room: the open space of either wins over the wall of the other.
                    if (there.isAir() || (!open && opens(all, x, y, z))) {
                        continue;
                    }
                    BlockState state;
                    if (open) {
                        state = air;
                    } else if (out < geode.radius() - SHELL && random.nextFloat() >= BARE) {
                        state = crystal;
                    } else {
                        state = shell;
                    }
                    writes.set(x & 15, y, z & 15, state);
                    placed = true;
                }
            }
        }
        for (int y = fromY; y <= toY; y++) {
            for (int x = fromX; x <= toX; x++) {
                for (int z = fromZ; z <= toZ; z++) {
                    if (geode.open(x, y, z) && random.nextFloat() < POINTS) {
                        growPoints(chunk, pos.set(x, y, z), random);
                    }
                }
            }
        }
        return placed;
    }

    private static boolean opens(List<Geode> all, int x, int y, int z) {
        for (Geode geode : all) {
            if (geode.open(x, y, z)) {
                return true;
            }
        }
        return false;
    }

    /** Points of crystal in the open cell {@code at}, on a face of crystal or shell beside it in its own chunk. */
    static void growPoints(ChunkAccess chunk, BlockPos at, RandomSource random) {
        if (!chunk.getBlockState(at).isAir()) {
            return;
        }
        Direction from = Direction.getRandom(random);
        for (int turn = 0; turn < Direction.values().length; turn++) {
            Direction side = Direction.values()[(from.ordinal() + turn) % Direction.values().length];
            BlockPos on = at.relative(side);
            if (on.getX() >> 4 != chunk.getPos().x()
                    || on.getZ() >> 4 != chunk.getPos().z()
                    || on.getY() < chunk.getMinY()
                    || on.getY() >= chunk.getMinY() + chunk.getHeight()) {
                continue;
            }
            BlockState wall = chunk.getBlockState(on);
            if (wall.is(LayerBlocks.LATTICE_CRYSTAL)
                    || wall.is(LayerBlocks.CHALCEDONY)
                    || wall.is(LayerBlocks.HORNFELS)) {
                chunk.setBlockState(
                        at,
                        LayerBlocks.CRYSTAL_CLUSTER
                                .defaultBlockState()
                                .setValue(AmethystClusterBlock.FACING, side.getOpposite()),
                        Block.UPDATE_CLIENTS);
                return;
            }
        }
    }
}
