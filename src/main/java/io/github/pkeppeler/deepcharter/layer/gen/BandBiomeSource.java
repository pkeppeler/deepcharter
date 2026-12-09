package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.FloorCrust;
import io.github.pkeppeler.deepcharter.layer.Zones;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;

/**
 * The biomes of the campaign world, one source for every band (#742, ADR 0059): the surface's own {@code multi_noise} from
 * {@code surface_min_y} up, the zone biomes of each layer by height (the rule of {@link ZoneBiomeSource}), and one empty biome for the
 * unbuilt rock below the layers. Only the surface reads noise, so a layer's zones are the same everywhere across it and nothing below the
 * surface costs a climate lookup. A biome cell is 4 blocks tall and is judged by its middle block; every band edge is on a 16-block
 * section edge, so no cell straddles two bands.
 *
 * <p>Registered as {@code deepcharter:bands}: {@code surface_min_y}, {@code surface} (a {@code multi_noise} source without its type),
 * {@code layers} (each its {@code min_y}, {@code height}, one biome per zone, top to bottom, and an optional {@code floor_crust}, ending at or
 * below {@code surface_min_y}) and {@code unbuilt}.
 */
public final class BandBiomeSource extends BiomeSource {
    /**
     * One layer's span, its zone biomes top to bottom, and what its layer data says about the crust at its floor ({@code floor_crust},
     * {@code draw} when left out): the boundary to the band below.
     */
    public record Layer(int minY, int height, List<Holder<Biome>> biomes, FloorCrust floorCrust) {
        private static final Codec<Layer> CODEC = RecordCodecBuilder.<Layer>create(instance -> instance.group(
                                Codec.INT.fieldOf("min_y").forGetter(Layer::minY),
                                Codec.intRange(1, Integer.MAX_VALUE)
                                        .fieldOf("height")
                                        .forGetter(Layer::height),
                                Biome.CODEC.listOf().fieldOf("biomes").forGetter(Layer::biomes),
                                FloorCrust.CODEC
                                        .optionalFieldOf("floor_crust", FloorCrust.DRAW)
                                        .forGetter(Layer::floorCrust))
                        .apply(instance, Layer::new))
                .validate(Layer::onePerZone);

        public Layer {
            biomes = List.copyOf(biomes);
        }

        private static DataResult<Layer> onePerZone(Layer layer) {
            return layer.biomes.size() >= 1
                            && layer.biomes.size() <= Zones.MAX_COUNT
                            && layer.height >= layer.biomes.size()
                    ? DataResult.success(layer)
                    : DataResult.error(() -> "A layer has 1 to " + Zones.MAX_COUNT
                            + " zones, one biome each and at least a block each, got " + layer.biomes.size());
        }

        private boolean contains(int y) {
            return y >= minY && y < minY + height;
        }
    }

    public static final MapCodec<BandBiomeSource> CODEC = RecordCodecBuilder.<BandBiomeSource>mapCodec(
                    instance -> instance.group(
                                    Codec.INT.fieldOf("surface_min_y").forGetter(source -> source.surfaceMinY),
                                    MultiNoiseBiomeSource.CODEC
                                            .codec()
                                            .fieldOf("surface")
                                            .forGetter(source -> source.surface),
                                    Layer.CODEC.listOf().fieldOf("layers").forGetter(source -> source.layers),
                                    Biome.CODEC.fieldOf("unbuilt").forGetter(source -> source.unbuilt))
                            .apply(instance, BandBiomeSource::new))
            .validate(BandBiomeSource::layersBelowTheSurface);

    private final int surfaceMinY;
    private final MultiNoiseBiomeSource surface;
    private final List<Layer> layers;
    private final Holder<Biome> unbuilt;

    public BandBiomeSource(int surfaceMinY, MultiNoiseBiomeSource surface, List<Layer> layers, Holder<Biome> unbuilt) {
        this.surfaceMinY = surfaceMinY;
        this.surface = surface;
        this.layers = List.copyOf(layers);
        this.unbuilt = unbuilt;
    }

    public static void register() {
        Registry.register(
                BuiltInRegistries.BIOME_SOURCE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "bands"), CODEC);
    }

    private static DataResult<BandBiomeSource> layersBelowTheSurface(BandBiomeSource source) {
        // The layers are listed top first, layer 1 first, and each has one biome per zone its layer has.
        for (int index = 0; index < source.layers.size(); index++) {
            DataResult<Integer> zones = Zones.requireZones(
                    index + 1, source.layers.get(index).biomes.size());
            if (zones.isError()) {
                return zones.map(count -> source);
            }
        }
        for (Layer layer : source.layers) {
            if (layer.minY + layer.height > source.surfaceMinY) {
                return DataResult.error(() -> "A layer must end at or below surface_min_y " + source.surfaceMinY);
            }
            for (Layer other : source.layers) {
                if (layer != other
                        && layer.minY < other.minY + other.height
                        && other.minY < layer.minY + layer.height) {
                    return DataResult.error(() -> "Layers overlap: " + layer.minY + " and " + other.minY);
                }
            }
        }
        return DataResult.success(source);
    }

    /** The layers of the world, top to bottom: the first is layer 1. */
    public List<Layer> layers() {
        return layers;
    }

    @Override
    protected MapCodec<? extends BiomeSource> codec() {
        return CODEC;
    }

    @Override
    protected Stream<Holder<Biome>> collectPossibleBiomes() {
        return Stream.of(
                        surface.possibleBiomes().stream(),
                        layers.stream().flatMap(layer -> layer.biomes.stream()),
                        Stream.of(unbuilt))
                .flatMap(stream -> stream);
    }

    /** The biome of the cell whose middle block is at {@code y}, for a block below the surface. */
    private Holder<Biome> bandBiome(int y) {
        for (Layer layer : layers) {
            if (layer.contains(y)) {
                return layer.biomes.get(Zones.index(layer.biomes.size(), layer.minY, layer.height, y));
            }
        }
        return unbuilt;
    }

    @Override
    public BiomeResolver createResolver(Climate.Sampler sampler) {
        BiomeResolver surfaceResolver = surface.createResolver(sampler);
        // Below the surface a biome depends on the cell's height alone, so the bands are looked up once, for the cells
        // from the lowest layer up to the surface; a cell under the lowest layer is the unbuilt rock.
        int lowestQuart =
                QuartPos.fromBlock(layers.stream().mapToInt(Layer::minY).min().orElse(surfaceMinY));
        int surfaceQuart = Math.floorDiv(surfaceMinY - 3, 4) + 1;
        List<Holder<Biome>> bands = IntStream.range(lowestQuart, surfaceQuart)
                .mapToObj(quartY -> bandBiome(QuartPos.toBlock(quartY) + 2))
                .toList();
        return (quartX, quartY, quartZ) -> {
            int y = QuartPos.toBlock(quartY) + 2;
            if (y >= surfaceMinY) {
                return surfaceResolver.getNoiseBiome(quartX, quartY, quartZ);
            }
            return quartY < lowestQuart ? unbuilt : bands.get(quartY - lowestQuart);
        };
    }
}
