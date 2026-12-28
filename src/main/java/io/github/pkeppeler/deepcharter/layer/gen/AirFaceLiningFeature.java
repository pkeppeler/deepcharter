package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.LatticeCrystalBlock;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Lines the faces of a layer's rock that are open to its caverns (#504): every block of {@code rock} in the band of {@code layer} within
 * {@code depth} blocks of an open cell, straight along an axis, becomes {@code lining}. The edge cell counts: a block exactly {@code depth}
 * blocks from an open cell is lined, one more is not. Layer 3's columns line its caves this way, and the cheap dark cubes of its rock stay
 * between them, as the user decided on #504; what closes a column's corners is its model (ADR 0259).
 *
 * <p>A block of {@code seals} the zone fill left within that depth of an open cell is lined too, and one up to {@link #SEAL_MARGIN} blocks
 * further in becomes {@code rock}: the lining passes light, and lava behind it would light thousands of open
 * cells, the most costly thing in the band to generate (#972). In layer 3 lava stays inside the rock, a hazard for the drill and not a lamp.
 *
 * <p>Open is air, growth or flood water ({@link #OPEN}), never a block the zone fill or the noise placed, so a chunk
 * decides the same whatever its neighbours have already grown or flooded: a stalk a neighbour grew into a cave still
 * leaves the cave open. What a later feature closes or cuts there it is told ({@code before}). A chunk changes only
 * its own blocks and reads its neighbours' across its sides.
 *
 * <p>A lining that is the rock itself only seals: layer 4 (#2162) keeps its siltstone plain and uses the lining to turn
 * lava near its flooded caverns to rock, so no lava lights the water.
 *
 * <p>Like the zone fill it runs once per chunk, placed in each zone biome of the layer with no placement modifiers. It first reads which
 * cells are open, in the chunk and as far into its neighbours as a seal reaches, a section at a time and skipping sections with nothing
 * open, then lines the rock of the chunk's sections from those cells. Reading each rock block's neighbours one at a time through the
 * level cost more than the rest of the layer's features together (#972).
 *
 * @param layer  the layer whose band it lines, counted from 1
 * @param rock   the rock it lines
 * @param lining the block a lined rock becomes
 * @param depth  how many blocks deep the lining goes from an open face, from 1
 * @param seals  blocks besides the rock that the lining replaces where they face a cavern, and that become rock up to
 *               {@link #SEAL_MARGIN} blocks further in
 * @param before features that run after it and draw where it reads: it takes each cell of theirs as they will leave it
 *               ({@link DrawsAfterLining})
 */
public record AirFaceLiningFeature(
        int layer, Block rock, Block lining, int depth, List<Block> seals, List<ResourceKey<Feature>> before)
        implements Feature {
    /**
     * Growth in a cave that leaves it open to the lining: what the layers' features grow into air, and the water layer
     * 4's flood turns its air into (#2162), so a chunk whose neighbour is already flooded seals its lava as one whose
     * neighbour is not.
     */
    public static final TagKey<Block> OPEN =
            TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "open_to_lining"));

    /** The deepest lining: a neighbour chunk is the furthest the feature may read. */
    private static final int MAX_DEPTH = 8;

    /**
     * How many blocks past the lining a seal still becomes rock. One row let lava light the caverns around it; two keep the light in
     * the rock (#972).
     */
    public static final int SEAL_MARGIN = 2;

    public static final MapCodec<AirFaceLiningFeature> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                    Codec.intRange(1, Integer.MAX_VALUE).fieldOf("layer").forGetter(AirFaceLiningFeature::layer),
                    BuiltInRegistries.BLOCK.byNameCodec().fieldOf("rock").forGetter(AirFaceLiningFeature::rock),
                    BuiltInRegistries.BLOCK.byNameCodec().fieldOf("lining").forGetter(AirFaceLiningFeature::lining),
                    Codec.intRange(1, MAX_DEPTH).fieldOf("depth").forGetter(AirFaceLiningFeature::depth),
                    BuiltInRegistries.BLOCK
                            .byNameCodec()
                            .listOf()
                            .fieldOf("seals")
                            .forGetter(AirFaceLiningFeature::seals),
                    ResourceKey.codec(Registries.FEATURE)
                            .listOf()
                            .optionalFieldOf("before", List.of())
                            .forGetter(AirFaceLiningFeature::before))
            .apply(instance, AirFaceLiningFeature::new));

    public AirFaceLiningFeature {
        seals = List.copyOf(seals);
        before = List.copyOf(before);
    }

    public static void register() {
        Registry.register(
                BuiltInRegistries.FEATURE_TYPE,
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "air_face_lining"),
                CODEC);
    }

    @Override
    public MapCodec<AirFaceLiningFeature> codec() {
        return CODEC;
    }

    /** Air, or growth that leaves a cave open. */
    public static boolean isOpen(BlockState state) {
        return state.isAir() || isGrowth(state);
    }

    /**
     * What a feature put into a cave's open space: {@link #OPEN}, and the crystal of a spire, which unlike the same
     * crystal in a geode's wall stands where there was air.
     */
    public static boolean isGrowth(BlockState state) {
        return state.is(OPEN) || LatticeCrystalBlock.isGrown(state);
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        Band band = LayerChain.layerBand(generator, level, layer, "An air-face lining");
        ChunkAccess chunk = level.getChunk(origin);
        // A level cut to part of a band (the cost test's floors, ADR 0086) holds only some of its rows. Every shipped
        // level holds whole bands, so this changes nothing there.
        int low = Math.max(band.minY(), chunk.getMinY());
        int high = Math.min(band.minY() + band.height() - 1, chunk.getMinY() + chunk.getHeight() - 1);
        if (low > high) {
            return false;
        }
        int sealReach = depth + SEAL_MARGIN;
        if (rock == lining) {
            return sealOnly(level, chunk, low, high, sealReach);
        }
        BlockState lined = lining.defaultBlockState();
        ChunkWrites writes = new ChunkWrites(chunk);
        OpenCells open =
                OpenCells.map(level, chunk, low, high, sealReach, DrawsAfterLining.all(before, level, chunk.getPos()));
        boolean placed = false;
        for (int index = chunk.getSectionIndex(low); index <= chunk.getSectionIndex(high); index++) {
            LevelChunkSection section = chunk.getSection(index);
            if (section.hasOnlyAir() || !section.maybeHas(state -> state.is(rock) || seals(state))) {
                continue;
            }
            int sectionY = chunk.getSectionYFromSectionIndex(index) << 4;
            for (int y = Math.max(low, sectionY); y <= Math.min(high, sectionY + 15); y++) {
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        BlockState state = section.getBlockState(x, y & 15, z);
                        boolean seal = seals(state);
                        if (!seal && !state.is(rock)) {
                            continue;
                        }
                        if (open.near(x, y, z, depth)) {
                            writes.set(section, x, y, z, lined);
                            placed = true;
                        } else if (seal && open.near(x, y, z, sealReach)) {
                            writes.set(section, x, y, z, rock.defaultBlockState());
                            placed = true;
                        }
                    }
                }
            }
        }
        return placed;
    }

    /**
     * The lining of a rock as itself, which changes no rock: each seal within {@code reach} blocks of an open cell
     * becomes the rock. It finds the chunk's seals first, since how many there are decides how their cells are read
     * ({@link OpenCells#forSeals}). A sealed cell was closed and stays closed, so the order does not matter.
     */
    private boolean sealOnly(WorldGenLevel level, ChunkAccess chunk, int low, int high, int reach) {
        IntArrayList found = new IntArrayList();
        for (int index = chunk.getSectionIndex(low); index <= chunk.getSectionIndex(high); index++) {
            LevelChunkSection section = chunk.getSection(index);
            if (section.hasOnlyAir() || !section.maybeHas(this::seals)) {
                continue;
            }
            int sectionY = chunk.getSectionYFromSectionIndex(index) << 4;
            for (int y = Math.max(low, sectionY); y <= Math.min(high, sectionY + 15); y++) {
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        if (seals(section.getBlockState(x, y & 15, z))) {
                            found.add((y - low) << 8 | x << 4 | z);
                        }
                    }
                }
            }
        }
        if (found.isEmpty()) {
            return false;
        }
        BlockState sealed = rock.defaultBlockState();
        ChunkWrites writes = new ChunkWrites(chunk);
        OpenCells open = OpenCells.forSeals(
                found.size(), level, chunk, low, high, reach, DrawsAfterLining.all(before, level, chunk.getPos()));
        boolean placed = false;
        for (int i = 0; i < found.size(); i++) {
            int cell = found.getInt(i);
            int x = cell >> 4 & 15;
            int y = low + (cell >> 8);
            int z = cell & 15;
            if (open.near(x, y, z, reach)) {
                writes.set(x, y, z, sealed);
                placed = true;
            }
        }
        return placed;
    }

    /** Whether {@code state} is one of the blocks the lining seals. */
    private boolean seals(BlockState state) {
        for (Block seal : seals) {
            if (state.is(seal)) {
                return true;
            }
        }
        return false;
    }
}
