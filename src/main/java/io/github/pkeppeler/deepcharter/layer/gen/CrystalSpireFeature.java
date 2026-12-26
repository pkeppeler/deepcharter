package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.LatticeCrystalBlock;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.Zones;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * The spires of layer 5's Singing Halls (#2563): tapered shafts of crystal, a little out of true, that stand on a
 * hall's floor or hang from its roof, with points round the foot of each. It looks up or down a column of the zone for
 * the hall's floor or roof, so it places nothing where there is no hall.
 *
 * <p>A spire is cut off at its chunk's sides, and its middle keeps clear of them, so a chunk writes and reads only its
 * own blocks (ADR 0088).
 *
 * @param layer   the layer, counted from 1
 * @param zone    the zone, 0 for the top one
 * @param hanging how many hang from the roof of a chunk, at most
 * @param standing how many stand on its floor, at most
 * @param minLength the least blocks from a spire's foot to its tip
 * @param maxLength the most
 */
public record CrystalSpireFeature(int layer, int zone, int hanging, int standing, int minLength, int maxLength)
        implements Feature {
    /** Chunks a side of a cell that holds one clearing. */
    private static final int CLEARINGS = 6;

    private static final long CLEARING_SALT = 0x4C41545449434CL;

    /** Columns a spire's middle keeps from its chunk's sides. */
    private static final int INSET = 3;

    /** Rows of open space a spire leaves before the far side, so that a pod always gets by over or under it. */
    private static final int CLEAR = 10;

    /** The most a spire leans, in blocks across for each block along. */
    private static final double LEAN = 0.22;

    /** How fast a spire comes to its point: over the last 1 / this of its length. */
    private static final double POINT = 3;

    /** Tries at points round the foot of a spire. */
    private static final int POINTS = 14;

    public static final MapCodec<CrystalSpireFeature> CODEC = RecordCodecBuilder.<CrystalSpireFeature>mapCodec(
                    instance -> instance.group(
                                    Codec.intRange(1, Integer.MAX_VALUE)
                                            .fieldOf("layer")
                                            .forGetter(CrystalSpireFeature::layer),
                                    Codec.intRange(0, Zones.MAX_COUNT - 1)
                                            .fieldOf("zone")
                                            .forGetter(CrystalSpireFeature::zone),
                                    Codec.intRange(0, 16).fieldOf("hanging").forGetter(CrystalSpireFeature::hanging),
                                    Codec.intRange(0, 16).fieldOf("standing").forGetter(CrystalSpireFeature::standing),
                                    Codec.intRange(2, 64)
                                            .fieldOf("min_length")
                                            .forGetter(CrystalSpireFeature::minLength),
                                    Codec.intRange(2, 64)
                                            .fieldOf("max_length")
                                            .forGetter(CrystalSpireFeature::maxLength))
                            .apply(instance, CrystalSpireFeature::new))
            .validate(feature -> feature.minLength > feature.maxLength
                    ? DataResult.error(
                            () -> "min_length " + feature.minLength + " is over max_length " + feature.maxLength)
                    : Zones.requireZone(feature.layer, feature.zone).map(zone -> feature));

    public static void register() {
        Registry.register(
                BuiltInRegistries.FEATURE_TYPE,
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "crystal_spires"),
                CODEC);
    }

    @Override
    public MapCodec<CrystalSpireFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        Band band = LayerChain.layerBand(generator, level, layer, "A crystal spire");
        ChunkAccess chunk = level.getChunk(origin);
        if (clearing(level.getSeed(), chunk.getPos())) {
            return false;
        }
        Zones.Span rows = Zones.span(band, zone);
        int low = Math.max(rows.low(), chunk.getMinY());
        int high = Math.min(rows.high(), chunk.getMinY() + chunk.getHeight() - 1);
        boolean placed = false;
        for (int i = 0; i < hanging + standing; i++) {
            placed |= grow(chunk, low, high, i < hanging ? -1 : 1, random);
        }
        return placed;
    }

    /**
     * Whether {@code chunk} lies in one of the clearings, two chunks a side and one to every {@value #CLEARINGS} chunks
     * each way, where no spire grows: open floor for whatever needs the room (#929).
     */
    public static boolean clearing(long seed, ChunkPos chunk) {
        long mixed = RandomSupport.mixStafford13(seed
                ^ ChunkPos.pack(Math.floorDiv(chunk.x(), CLEARINGS), Math.floorDiv(chunk.z(), CLEARINGS))
                ^ CLEARING_SALT);
        int atX = (int) Math.floorMod(mixed, CLEARINGS - 1L);
        int atZ = (int) Math.floorMod(mixed >> 20, CLEARINGS - 1L);
        int x = Math.floorMod(chunk.x(), CLEARINGS) - atX;
        int z = Math.floorMod(chunk.z(), CLEARINGS) - atZ;
        return (x == 0 || x == 1) && (z == 0 || z == 1);
    }

    /** One spire, up from the floor for {@code way} 1 and down from the roof for -1; true when it found one. */
    private boolean grow(ChunkAccess chunk, int low, int high, int way, RandomSource random) {
        int x = chunk.getPos().getMinBlockX() + random.nextIntBetweenInclusive(INSET, 15 - INSET);
        int z = chunk.getPos().getMinBlockZ() + random.nextIntBetweenInclusive(INSET, 15 - INSET);
        int length = random.nextIntBetweenInclusive(minLength, maxLength);
        double leanX = LEAN * (2 * random.nextDouble() - 1);
        double leanZ = LEAN * (2 * random.nextDouble() - 1);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, 0, z);
        // From the middle of the zone toward the surface it stands on.
        int foot = (low + high) / 2;
        if (!chunk.getBlockState(pos.setY(foot)).isAir()) {
            return false;
        }
        while (foot >= low
                && foot <= high
                && chunk.getBlockState(pos.setY(foot)).isAir()) {
            foot -= way;
        }
        if (foot < low || foot > high || !chunk.getBlockState(pos.setY(foot)).is(LayerBlocks.GROUND)) {
            return false;
        }
        int open = 0;
        while (open < length + CLEAR
                && foot + way * (open + 1) >= low
                && foot + way * (open + 1) <= high
                && chunk.getBlockState(pos.setY(foot + way * (open + 1))).isAir()) {
            open++;
        }
        length = Math.min(length, open - CLEAR);
        if (length < minLength) {
            return false;
        }
        BlockState crystal = LayerBlocks.LATTICE_CRYSTAL.defaultBlockState();
        double thick = 0.55 + length / 12.0;
        // The foot goes a little into the rock, so an uneven floor leaves no gap under it.
        for (int along = -2; along <= length; along++) {
            // A shaft of one width, and a point over its last third.
            double radius = thick * Math.min(1, POINT * (length + 1 - along) / (length + 1));
            double midX = x + 0.5 + leanX * along;
            double midZ = z + 0.5 + leanZ * along;
            int coreX = Mth.floor(midX);
            int coreZ = Mth.floor(midZ);
            // Where the point is one block wide and steps aside, the step keeps to the block under it.
            int underX = Mth.floor(midX - leanX);
            int underZ = Mth.floor(midZ - leanZ);
            pos.setY(foot + way * along);
            if (pos.getY() < low || pos.getY() > high) {
                continue;
            }
            for (int dx = Mth.floor(midX - radius) - 1; dx <= Mth.floor(midX + radius) + 1; dx++) {
                for (int dz = Mth.floor(midZ - radius) - 1; dz <= Mth.floor(midZ + radius) + 1; dz++) {
                    double offX = dx + 0.5 - midX;
                    double offZ = dz + 0.5 - midZ;
                    boolean core = (dx == coreX || dx == underX) && (dz == coreZ || dz == underZ);
                    if ((core || offX * offX + offZ * offZ <= radius * radius)
                            && dx >> 4 == chunk.getPos().x()
                            && dz >> 4 == chunk.getPos().z()) {
                        pos.setX(dx).setZ(dz);
                        BlockState there = chunk.getBlockState(pos);
                        if (there.isAir() || there.is(LayerBlocks.GROUND)) {
                            // A neighbour's lining still has to know that the cave was open here.
                            chunk.setBlockState(
                                    pos,
                                    crystal.setValue(LatticeCrystalBlock.GROWN, there.isAir()),
                                    Block.UPDATE_CLIENTS);
                        }
                    }
                }
            }
        }
        int round = Mth.ceil(thick) + 2;
        for (int i = 0; i < POINTS; i++) {
            int px = x + random.nextIntBetweenInclusive(-round, round);
            int pz = z + random.nextIntBetweenInclusive(-round, round);
            int py = foot + way * random.nextIntBetweenInclusive(0, 3);
            if (px >> 4 == chunk.getPos().x() && pz >> 4 == chunk.getPos().z() && py >= low && py <= high) {
                GeodeFeature.growPoints(chunk, pos.set(px, py, pz), random);
            }
        }
        return true;
    }
}
