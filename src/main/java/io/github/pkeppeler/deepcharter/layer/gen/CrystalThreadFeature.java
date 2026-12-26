package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.CrystalThreadBlock;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.Zones;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * The threads of layer 5's Switchboard (#2563): in some columns of a chunk, each run of open cells that reaches into
 * the zone is hung with one thread from its roof to its floor. A well that opens into the hall above is hung from the
 * hall's own roof, so the threads show a crew in the Singing Halls where the way down is.
 *
 * <p>It reads and writes only its own chunk (ADR 0088). It runs last, so a spire or a cluster in the way ends a run.
 *
 * @param layer   the layer, counted from 1
 * @param zone    the zone, 0 for the top one
 * @param columns how many columns of a chunk it tries
 * @param minRun  the fewest open cells worth a thread
 */
public record CrystalThreadFeature(int layer, int zone, int columns, int minRun) implements Feature {
    public static final MapCodec<CrystalThreadFeature> CODEC = RecordCodecBuilder.<CrystalThreadFeature>mapCodec(
                    instance -> instance.group(
                                    Codec.intRange(1, Integer.MAX_VALUE)
                                            .fieldOf("layer")
                                            .forGetter(CrystalThreadFeature::layer),
                                    Codec.intRange(0, Zones.MAX_COUNT - 1)
                                            .fieldOf("zone")
                                            .forGetter(CrystalThreadFeature::zone),
                                    Codec.intRange(1, 256).fieldOf("columns").forGetter(CrystalThreadFeature::columns),
                                    Codec.intRange(1, 256).fieldOf("min_run").forGetter(CrystalThreadFeature::minRun))
                            .apply(instance, CrystalThreadFeature::new))
            .validate(feature -> Zones.requireZone(feature.layer, feature.zone).map(zone -> feature));

    public static void register() {
        Registry.register(
                BuiltInRegistries.FEATURE_TYPE,
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "crystal_threads"),
                CODEC);
    }

    @Override
    public MapCodec<CrystalThreadFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        Band band = LayerChain.layerBand(generator, level, layer, "A crystal thread");
        ChunkAccess chunk = level.getChunk(origin);
        Zones.Span rows = Zones.span(band, zone);
        int low = Math.max(rows.low(), chunk.getMinY());
        int high = Math.min(rows.high(), chunk.getMinY() + chunk.getHeight() - 1);
        int top = Math.min(band.maxY(), chunk.getMinY() + chunk.getHeight() - 1);
        CrystalThreadBlock thread = (CrystalThreadBlock) LayerBlocks.CRYSTAL_THREAD;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        boolean placed = false;
        for (int i = 0; i < columns; i++) {
            pos.set(
                    chunk.getPos().getMinBlockX() + random.nextInt(16),
                    0,
                    chunk.getPos().getMinBlockZ() + random.nextInt(16));
            int y = low;
            while (y <= high) {
                if (!chunk.getBlockState(pos.setY(y)).isAir()) {
                    y++;
                    continue;
                }
                int end = y;
                while (end < top && chunk.getBlockState(pos.setY(end + 1)).isAir()) {
                    end++;
                }
                if (end - y + 1 >= minRun) {
                    for (int at = y; at <= end; at++) {
                        chunk.setBlockState(pos.setY(at), thread.at(at), Block.UPDATE_CLIENTS);
                    }
                    placed = true;
                }
                y = end + 1;
            }
        }
        return placed;
    }
}
