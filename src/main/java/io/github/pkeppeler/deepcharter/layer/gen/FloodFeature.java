package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import java.util.Arrays;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Floods a layer's caverns (#2162): every air cell of the band of {@code layer} in the chunk becomes {@code fluid}, a
 * still source. It is written into the chunk being generated, so it gets no fluid tick, as the zone fill's lava gets
 * none (ADR 0015): the water stays where it is until a neighbour changes, so a bore through a cavern's roof finds it
 * waiting and a shaft above stays dry, since water never rises.
 *
 * <p>It runs once per chunk, placed in each zone biome of the layer with no placement modifiers, after the zone fill
 * and the seal that turns lava near a cavern to rock, so no lava faces the water. It reads and writes only its own
 * chunk (ADR 0088). A section of the band with no air in it is skipped unread.
 *
 * @param layer the layer whose band it floods, counted from 1
 * @param fluid the still fluid each open cell becomes
 */
public record FloodFeature(int layer, BlockState fluid) implements Feature {
    public static final MapCodec<FloodFeature> CODEC = RecordCodecBuilder.<FloodFeature>mapCodec(instance ->
                    instance.group(
                                    Codec.intRange(1, Integer.MAX_VALUE)
                                            .fieldOf("layer")
                                            .forGetter(FloodFeature::layer),
                                    BlockState.CODEC.fieldOf("fluid").forGetter(FloodFeature::fluid))
                            .apply(instance, FloodFeature::new))
            .validate(feature -> feature.fluid.getFluidState().isSource()
                    ? DataResult.success(feature)
                    : DataResult.error(() -> "A flood places a fluid source, not " + feature.fluid));

    public static void register() {
        Registry.register(
                BuiltInRegistries.FEATURE_TYPE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "flood"), CODEC);
    }

    @Override
    public MapCodec<FloodFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        Band band = LayerChain.layerBand(generator, level, layer, "A flood");
        ChunkAccess chunk = level.getChunk(origin);
        int firstX = chunk.getPos().getMinBlockX();
        int firstZ = chunk.getPos().getMinBlockZ();
        // A level cut to part of a band (the cost test's windows, ADR 0086) holds only some of its rows.
        int low = Math.max(band.minY(), chunk.getMinY());
        int high = Math.min(band.maxY(), chunk.getMinY() + chunk.getHeight() - 1);
        boolean placed = false;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int[] below = directBelow(chunk);
        for (int index = chunk.getSectionIndex(low); index <= chunk.getSectionIndex(high) && low <= high; index++) {
            LevelChunkSection section = chunk.getSection(index);
            if (!section.maybeHas(BlockState::isAir)) {
                continue;
            }
            int sectionY = chunk.getSectionYFromSectionIndex(index) << 4;
            for (int y = Math.max(low, sectionY); y <= Math.min(high, sectionY + 15); y++) {
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        if (!section.getBlockState(x, y & 15, z).isAir()) {
                            continue;
                        }
                        if (y < below[x * 16 + z]) {
                            // false: no ThreadingDetector lock, as ADR 0090's surface writes; nothing else changes.
                            section.setBlockState(x, y & 15, z, fluid, false);
                        } else {
                            chunk.setBlockState(pos.set(firstX + x, y, firstZ + z), fluid, Block.UPDATE_CLIENTS);
                        }
                        placed = true;
                    }
                }
            }
        }
        return placed;
    }

    /**
     * For each column of {@code chunk} ({@code x * 16 + z}), the Y below which a write goes straight into the section:
     * there {@code ProtoChunk.setBlockState} would only write the section, since a chunk not yet lit keeps no light,
     * and every heightmap it keeps ignores a block two or more under its height ({@code Heightmap.update}). The flood
     * writes most of its water deep under the column's top, so it skips the lock and the heightmaps' work (#2162, as
     * ADR 0090 does for the surface rule). A chunk that is no plain unlit {@code ProtoChunk}, or lacks a heightmap,
     * gets none.
     */
    private static int[] directBelow(ChunkAccess chunk) {
        int[] below = new int[256];
        Arrays.fill(below, Integer.MIN_VALUE);
        if (chunk.getClass() != ProtoChunk.class
                || chunk.getPersistedStatus().isOrAfter(ChunkStatus.INITIALIZE_LIGHT)) {
            return below;
        }
        Set<Heightmap.Types> kept = chunk.getPersistedStatus().heightmapsAfter();
        for (Heightmap.Types type : kept) {
            if (!chunk.hasPrimedHeightmap(type)) {
                return below;
            }
        }
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int lowest = Integer.MAX_VALUE;
                for (Heightmap.Types type : kept) {
                    lowest = Math.min(lowest, chunk.getHeight(type, x, z));
                }
                below[x * 16 + z] = lowest;
            }
        }
        return below;
    }
}
