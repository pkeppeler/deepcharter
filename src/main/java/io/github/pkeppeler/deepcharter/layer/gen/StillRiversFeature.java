package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.ArteryBlock;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.OreBlock;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.synth.Noise;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

/**
 * The lava rivers of layer 6's Arteries (#2717) and the arteries that join them. Each river winds along the middle of
 * its hall, where the hall's own noise is near 0, and stands at one row. The feature cuts the channel itself: a column
 * of the river is lava from its row down to its bed, every other column of the hall is rock up to that row, and the bed
 * and the banks hold no hazard. So each source has rock or lava on every side and air above it only, whatever the
 * noise did, and no update finds it a way to flow.
 *
 * <p>An artery is a pillar of {@link ArteryBlock} with lava inside, from a river up through its hall's roof. It keeps
 * inside its chunk, and the feature reads and writes only its own chunk (ADR 0088).
 *
 * @param layer    the layer, counted from 1
 * @param depth    blocks of lava in a river, from its surface to its bed
 * @param width    how far from 0 the noise is at a river's bank
 * @param hall     how far from 0 the noise is where a hall has ended, and three blocks more
 * @param arteries one chunk in this many tries for an artery in each hall
 * @param rivers   the rivers, top first
 */
public record StillRiversFeature(int layer, int depth, double width, double hall, int arteries, List<River> rivers)
        implements Feature {
    /**
     * One river: the noise its hall follows, the row of its surface, and the row an artery that stands in it ends at,
     * in the rock over the hall.
     */
    public record River(ResourceKey<NormalNoise> noise, int surface, int arteryTop) {
        static final Codec<River> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        ResourceKey.codec(Registries.NOISE).fieldOf("noise").forGetter(River::noise),
                        Codec.INT.fieldOf("surface").forGetter(River::surface),
                        Codec.INT.fieldOf("artery_top").forGetter(River::arteryTop))
                .apply(instance, River::new));
    }

    /**
     * Rows of plain rock under a river's lava, down past the lowest open cell of a hall. A neighbour that has its river
     * and one that has not yet look different to the lining (its air is lava or rock then), so no block that the lining
     * may change by that is left in these rows.
     */
    private static final int BED = 4;

    /** Blocks from an artery's middle to the outside of its wall. */
    private static final double RADIUS = 2.4;

    private static final double CORE = 1.2;

    /** Columns from an artery's middle to its chunk's side, so that no neighbour's lining reads its wall. */
    private static final int INSET = 5;

    public static final MapCodec<StillRiversFeature> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                    Codec.intRange(1, Integer.MAX_VALUE).fieldOf("layer").forGetter(StillRiversFeature::layer),
                    Codec.intRange(1, 8).fieldOf("depth").forGetter(StillRiversFeature::depth),
                    Codec.doubleRange(0, 1).fieldOf("width").forGetter(StillRiversFeature::width),
                    Codec.doubleRange(0, 2).fieldOf("hall").forGetter(StillRiversFeature::hall),
                    Codec.intRange(1, 1024).fieldOf("arteries").forGetter(StillRiversFeature::arteries),
                    River.CODEC.listOf().fieldOf("rivers").forGetter(StillRiversFeature::rivers))
            .apply(instance, StillRiversFeature::new));

    public StillRiversFeature {
        rivers = List.copyOf(rivers);
    }

    public static void register() {
        Registry.register(
                BuiltInRegistries.FEATURE_TYPE,
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "still_rivers"),
                CODEC);
    }

    @Override
    public MapCodec<StillRiversFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        ChunkAccess chunk = level.getChunk(origin);
        ChunkWrites writes = new ChunkWrites(chunk);
        BlockState rock = LayerBlocks.layerGround(layer).defaultBlockState();
        BlockState lava = Blocks.LAVA.defaultBlockState();
        boolean placed = false;
        for (River river : rivers) {
            boolean stands = random.nextInt(arteries) == 0;
            int middleX = INSET + random.nextInt(16 - 2 * INSET);
            int middleZ = INSET + random.nextInt(16 - 2 * INSET);
            int low = river.surface() - depth - BED + 1;
            // A level cut to part of the band (the cost test's floors, ADR 0086) may hold none of its rows.
            if (low < chunk.getMinY() || river.arteryTop() >= chunk.getMinY() + chunk.getHeight()) {
                continue;
            }
            Noise noise = level.getLevel().getChunkSource().randomState().getOrCreateNoise(river.noise());
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    double off = Math.abs(noise.get(
                            chunk.getPos().getBlockX(x), 0, chunk.getPos().getBlockZ(z)));
                    if (off > hall) {
                        continue;
                    }
                    for (int y = low; y <= river.surface(); y++) {
                        if (off < width && y > river.surface() - depth) {
                            writes.set(x, y, z, lava);
                        } else if (!(chunk.getSection(chunk.getSectionIndex(y))
                                        .getBlockState(x, y & 15, z)
                                        .getBlock()
                                instanceof OreBlock)) {
                            // An ore holds lava back as rock does, and shows in the bank.
                            writes.set(x, y, z, rock);
                        }
                    }
                    placed = true;
                }
            }
            double off = Math.abs(noise.get(
                    chunk.getPos().getBlockX(middleX), 0, chunk.getPos().getBlockZ(middleZ)));
            if (stands && off < width) {
                artery(writes, middleX, middleZ, river);
            }
        }
        return placed;
    }

    private void artery(ChunkWrites writes, int middleX, int middleZ, River river) {
        ArteryBlock wall = (ArteryBlock) LayerBlocks.ARTERY;
        int reach = (int) Math.ceil(RADIUS);
        int bottom = river.surface() - depth + 1;
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                double far = Math.sqrt(dx * dx + dz * dz);
                if (far > RADIUS) {
                    continue;
                }
                for (int y = bottom; y <= river.arteryTop(); y++) {
                    boolean core = far <= CORE && y < river.arteryTop();
                    writes.set(middleX + dx, y, middleZ + dz, core ? Blocks.LAVA.defaultBlockState() : wall.at(y));
                }
            }
        }
    }
}
