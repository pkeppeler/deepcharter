package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.layer.ArteryBlock;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.OreBlock;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.Noise;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import org.jspecify.annotations.Nullable;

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
 * @param siphons  one chunk in this many tries for a Company siphon pipe in each hall
 * @param rivers   the rivers, top first
 */
public record StillRiversFeature(
        int layer, int depth, double width, double hall, int arteries, int siphons, List<River> rivers)
        implements DrawsAfterLining {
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

    /** Rows of plain rock under a river's lava, down past the lowest open cell of a hall. */
    private static final int BED = 4;

    private static final TagKey<Biome> LAYER_BIOMES =
            TagKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "magma_belt"));

    /** Blocks from an artery's middle to the outside of its wall. */
    private static final double RADIUS = 2.4;

    private static final double CORE = 1.2;

    /** Columns from an artery's middle to its chunk's side, so that no neighbour's lining reads its wall. */
    private static final int INSET = 5;

    /** Columns across a chunk and those beside it. */
    private static final int SPAN = 3 * 16;

    public static final MapCodec<StillRiversFeature> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                    Codec.intRange(1, Integer.MAX_VALUE).fieldOf("layer").forGetter(StillRiversFeature::layer),
                    Codec.intRange(1, 8).fieldOf("depth").forGetter(StillRiversFeature::depth),
                    Codec.doubleRange(0, 1).fieldOf("width").forGetter(StillRiversFeature::width),
                    Codec.doubleRange(0, 2).fieldOf("hall").forGetter(StillRiversFeature::hall),
                    Codec.intRange(1, 1024).fieldOf("arteries").forGetter(StillRiversFeature::arteries),
                    Codec.intRange(1, 1024).fieldOf("siphons").forGetter(StillRiversFeature::siphons),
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
        // The game runs the features of the biomes round a chunk in it too, so old ground beside new gets here.
        if (Dams.isOld(
                level, chunk.getPos().x(), chunk.getPos().z(), rivers.getFirst().surface())) {
            return false;
        }
        ChunkWrites writes = new ChunkWrites(chunk);
        BlockState rock = LayerBlocks.layerGround(layer).defaultBlockState();
        BlockState lava = Blocks.LAVA.defaultBlockState();
        Dams dams = Dams.of(level, chunk, rivers.getFirst().surface());
        boolean placed = false;
        for (River river : rivers) {
            boolean stands = random.nextInt(arteries) == 0;
            int middleX = INSET + random.nextInt(16 - 2 * INSET);
            int middleZ = INSET + random.nextInt(16 - 2 * INSET);
            boolean tapped = random.nextInt(siphons) == 0;
            int tapX = INSET + random.nextInt(16 - 2 * INSET);
            int tapZ = INSET + random.nextInt(16 - 2 * INSET);
            if (!isHeldBy(level, river)) {
                continue;
            }
            int low = low(river);
            Noise noise = level.getLevel().getChunkSource().randomState().getOrCreateNoise(river.noise());
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    double off = Math.abs(noise.get(
                            chunk.getPos().getBlockX(x), 0, chunk.getPos().getBlockZ(z)));
                    if (off > hall) {
                        continue;
                    }
                    for (int y = low; y <= river.surface(); y++) {
                        if (off < width && y > river.surface() - depth && !dams.at(x, z)) {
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
            } else if (tapped
                    && Math.abs(noise.get(
                                    chunk.getPos().getBlockX(tapX),
                                    0,
                                    chunk.getPos().getBlockZ(tapZ)))
                            < width) {
                siphon(chunk, writes, tapX, tapZ, river);
            }
        }
        return placed;
    }

    /** The lowest row that {@code river} draws: its bed's. */
    private int low(River river) {
        return river.surface() - depth - BED + 1;
    }

    /** A level cut to part of the band (the cost test's floors, ADR 0086) may hold none of the river's rows. */
    private boolean isHeldBy(WorldGenLevel level, River river) {
        return low(river) >= level.getMinY() && river.arteryTop() < level.getMinY() + level.getHeight();
    }

    /**
     * Each cell of a river's rows under its hall ends as lava, rock or ore, and so closed. An artery and a siphon stand
     * further from their chunk's sides than a lining reads.
     */
    @Override
    public Optional<Drawn> around(WorldGenLevel level, ChunkPos home) {
        RandomState noises = level.getLevel().getChunkSource().randomState();
        List<River> held =
                rivers.stream().filter(river -> isHeldBy(level, river)).toList();
        List<Noise> noise = held.stream()
                .map(river -> noises.getOrCreateNoise(river.noise()))
                .toList();
        // By chunk, from the one to the north west of home: whether it is ground that no river runs in.
        Boolean[] old = new Boolean[9];
        // By river and column of those chunks: a river's course does not depend on the row, and asking the noise once
        // for each of its rows took as long as all the rest of the lining.
        @Nullable Cell[][] course = new Cell[held.size()][SPAN * SPAN];
        return Optional.of(new Drawn() {
            @Override
            public boolean hasRow(int y) {
                return riverOf(y) >= 0;
            }

            private int riverOf(int y) {
                for (int i = 0; i < held.size(); i++) {
                    if (y >= low(held.get(i)) && y <= held.get(i).surface()) {
                        return i;
                    }
                }
                return -1;
            }

            @Override
            public Cell at(int x, int y, int z) {
                int river = riverOf(y);
                int column = (x - home.getMinBlockX() + 16) * SPAN + z - home.getMinBlockZ() + 16;
                Cell cell = course[river][column];
                if (cell == null) {
                    cell = isUnder(river, x, z) ? Cell.CLOSED : Cell.LEFT;
                    course[river][column] = cell;
                }
                return cell;
            }

            private boolean isUnder(int river, int x, int z) {
                int chunkX = x >> 4;
                int chunkZ = z >> 4;
                int index = (chunkX - home.x() + 1) * 3 + chunkZ - home.z() + 1;
                Boolean known = old[index];
                if (known == null) {
                    known = Dams.isOld(level, chunkX, chunkZ, rivers.getFirst().surface());
                    old[index] = known;
                }
                return !known && Math.abs(noise.get(river).get(x, 0, z)) <= hall;
            }
        });
    }

    /**
     * The sides of a chunk where its neighbour is ground from before layer 6: that one has the hall's air, or none, and
     * no river nor bed, since {@link #place} refuses it (ADR 0285), so a bank of rock ends the river there.
     */
    private record Dams(boolean west, boolean east, boolean north, boolean south) {
        private static Dams of(WorldGenLevel level, ChunkAccess chunk, int row) {
            ChunkPos pos = chunk.getPos();
            return new Dams(
                    isOld(level, pos.x() - 1, pos.z(), row),
                    isOld(level, pos.x() + 1, pos.z(), row),
                    isOld(level, pos.x(), pos.z() - 1, row),
                    isOld(level, pos.x(), pos.z() + 1, row));
        }

        private static boolean isOld(WorldGenLevel level, int chunkX, int chunkZ, int row) {
            return !level.getChunk(chunkX, chunkZ)
                    .getNoiseBiome(QuartPos.fromSection(chunkX), QuartPos.fromBlock(row), QuartPos.fromSection(chunkZ))
                    .is(LAYER_BIOMES);
        }

        private boolean at(int x, int z) {
            return (west && x == 0) || (east && x == 15) || (north && z == 0) || (south && z == 15);
        }
    }

    /**
     * A Company pipe from the river's surface up through its hall's roof, with a brass length at the lava and one
     * under the roof. A hall whose roof is out of reach gets none.
     */
    private static void siphon(ChunkAccess chunk, ChunkWrites writes, int x, int z, River river) {
        int roof = river.surface() + 1;
        while (roof <= river.arteryTop() && isAir(chunk, x, roof, z)) {
            roof++;
        }
        if (roof > river.arteryTop() || roof < river.surface() + 6) {
            return;
        }
        BlockState pipe = ColonyKit.PIPE.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
        BlockState brass = ColonyKit.PIPE_BRASS.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
        for (int y = river.surface() + 1; y <= roof + 1; y++) {
            writes.set(x, y, z, y == river.surface() + 1 || y == roof - 1 ? brass : pipe);
        }
    }

    private static boolean isAir(ChunkAccess chunk, int x, int y, int z) {
        return chunk.getSection(chunk.getSectionIndex(y))
                .getBlockState(x, y & 15, z)
                .isAir();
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
