package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.Zones;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Sealed pockets of lava in the rock of a zone of layer 6 (#2717): bodies of lava a scanner shows from afar, in place of
 * lone blocks all through the rock. A pocket keeps inside its chunk and is left out where anything within
 * {@value #SHELL} blocks of it is open, so none of it can flow until somebody bores into it.
 *
 * @param layer the layer, counted from 1
 * @param zone  the zone, 0 for the top one
 * @param tries pockets a chunk tries for
 */
public record LavaBlistersFeature(int layer, int zone, int tries) implements Feature {
    private static final int SHELL = 2;
    private static final int MOST = 3;

    public static final MapCodec<LavaBlistersFeature> CODEC = RecordCodecBuilder.<LavaBlistersFeature>mapCodec(
                    instance -> instance.group(
                                    Codec.intRange(1, Integer.MAX_VALUE)
                                            .fieldOf("layer")
                                            .forGetter(LavaBlistersFeature::layer),
                                    Codec.intRange(0, Zones.MAX_COUNT - 1)
                                            .fieldOf("zone")
                                            .forGetter(LavaBlistersFeature::zone),
                                    Codec.intRange(1, 64).fieldOf("tries").forGetter(LavaBlistersFeature::tries))
                            .apply(instance, LavaBlistersFeature::new))
            .validate(feature -> Zones.requireZone(feature.layer, feature.zone).map(zone -> feature));

    public static void register() {
        Registry.register(
                BuiltInRegistries.FEATURE_TYPE,
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "lava_blisters"),
                CODEC);
    }

    @Override
    public MapCodec<LavaBlistersFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        Band band = LayerChain.layerBand(generator, level, layer, "A lava blister");
        ChunkAccess chunk = level.getChunk(origin);
        Zones.Span rows = Zones.span(band, zone);
        int low = rows.low() + MOST + SHELL;
        // The first rows under the breach stay clear, so its shaft is dry.
        int high = rows.high() - MOST - SHELL - 6;
        ChunkWrites writes = new ChunkWrites(chunk);
        boolean placed = false;
        for (int i = 0; i < tries; i++) {
            int wide = 2 + random.nextInt(MOST - 1);
            int tall = 1 + random.nextInt(2);
            int inset = wide + SHELL;
            int x = inset + random.nextInt(16 - 2 * inset);
            int z = inset + random.nextInt(16 - 2 * inset);
            int y = low + random.nextInt(high - low + 1);
            // A level cut to part of the band (the cost test's floors, ADR 0086) holds only some of the rows.
            if (y - tall - SHELL < chunk.getMinY()
                    || y + tall + SHELL >= chunk.getMinY() + chunk.getHeight()
                    || !solid(chunk, x, y, z, inset, tall + SHELL)) {
                continue;
            }
            for (int dx = -wide; dx <= wide; dx++) {
                for (int dy = -tall; dy <= tall; dy++) {
                    for (int dz = -wide; dz <= wide; dz++) {
                        double across = (dx * dx + dz * dz) / ((wide + 0.3) * (wide + 0.3));
                        if (across + dy * dy / ((tall + 0.3) * (tall + 0.3)) <= 1) {
                            writes.set(x + dx, y + dy, z + dz, Blocks.LAVA.defaultBlockState());
                        }
                    }
                }
            }
            placed = true;
        }
        return placed;
    }

    private static boolean solid(ChunkAccess chunk, int x, int y, int z, int wide, int tall) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -wide; dx <= wide; dx++) {
            for (int dy = -tall; dy <= tall; dy++) {
                for (int dz = -wide; dz <= wide; dz++) {
                    pos.set(
                            chunk.getPos().getBlockX(x + dx),
                            y + dy,
                            chunk.getPos().getBlockZ(z + dz));
                    if (chunk.getBlockState(pos).isAir()) {
                        return false;
                    }
                }
            }
        }
        return true;
    }
}
