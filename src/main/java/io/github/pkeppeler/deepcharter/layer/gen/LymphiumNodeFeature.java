package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.MapCodec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.ConvoyNine;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.LymphiumNodeBlock;
import io.github.pkeppeler.deepcharter.layer.Zones;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * The world's one Lymphium node (#2550), on the Basin's floor in the chunk under the head of Convoy Nine ({@link
 * ConvoyNine}): a clearing of still water ten blocks across with a mound of the layer's rock in it and the node on top.
 * Like the convoy it draws nothing from the decoration random and keeps {@link CrateCaveFeature#EDGE} blocks clear of
 * its chunk's sides (ADR 0088). What guards it is not here (#922).
 */
public record LymphiumNodeFeature() implements Feature {
    public static final MapCodec<LymphiumNodeFeature> CODEC = MapCodec.unit(LymphiumNodeFeature::new);

    /** Blocks from the node's column to the west and north sides of the clearing; the other two are one nearer. */
    private static final int HALF = 5;

    /** Rows of water the clearing keeps over its floor, the node's mound in them. */
    private static final int ROOM = 9;

    /** Rows over the zone's lowest where the search for the floor starts, going down: in the hall's open middle. */
    private static final int HALL_MIDDLE = 34;

    /** Rows of the layer's own floor under the lowest the node may stand on: the breach crust and a few over it. */
    public static final int OVER_FLOOR = 6;

    /** Rows over the zone's lowest where the clearing's floor goes when its columns hold none. */
    private static final int FALLBACK_FLOOR = 12;

    public static void register() {
        Registry.register(
                BuiltInRegistries.FEATURE_TYPE,
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "lymphium_node"),
                CODEC);
    }

    @Override
    public MapCodec<LymphiumNodeFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource unused, BlockPos origin) {
        ChunkAccess chunk = level.getChunk(origin);
        ConvoyNine.Stop head = ConvoyNine.line(level.getLevel()).head();
        if (!head.chunk().equals(chunk.getPos())) {
            return false;
        }
        Optional<Band> band = CrateCaveFeature.bandOf(level, generator, ConvoyNine.LAYER);
        if (band.isEmpty()) {
            return false;
        }
        Zones.Span basin = Zones.span(band.get(), ConvoyNine.BASIN_ZONE);
        FloodedFloor floor = FloodedFloor.below(
                chunk,
                head.x() - HALF,
                head.z() - HALF,
                2 * HALF,
                basin.low() + HALL_MIDDLE,
                basin.low() + OVER_FLOOR,
                basin.low() + FALLBACK_FLOOR);
        floor.lay(chunk, band.get());
        floor.clear(chunk, band.get(), ROOM);
        mound(chunk, band.get(), new BlockPos(head.x(), floor.y(), head.z()));
        return true;
    }

    /** Two rows of rock, the lower a plus wider, and the node on them. */
    private static void mound(ChunkAccess chunk, Band band, BlockPos foot) {
        for (BlockPos at : BlockPos.betweenClosed(-2, 0, -2, 2, 1, 2)) {
            int out = Math.abs(at.getX()) + Math.abs(at.getZ());
            if (out + at.getY() * 2 <= 2) {
                BlockPos rock = foot.offset(at);
                FloodedFloor.set(
                        chunk, rock, LayerBlocks.stratum(band, rock.getY()).defaultBlockState());
            }
        }
        FloodedFloor.set(chunk, foot.above(2), LymphiumNodeBlock.underWater());
    }
}
