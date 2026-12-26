package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.MapCodec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.NoteBlock;
import io.github.pkeppeler.deepcharter.layer.ConvoyNine;
import io.github.pkeppeler.deepcharter.layer.DrownedPodBlock;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.Zones;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Convoy Nine (#2550) on the Drowned Road, in the few chunks of a world that {@link ConvoyNine#line} runs through: the
 * drowned pods, each on the road's floor and nosed toward the one before it, and at the line's head a clearing for the
 * Hauler, with Captain Okoro's log on the floor before it and the hymn sheet behind it. The Hauler itself is no block:
 * {@code wreck/ConvoyWreck} sets it there.
 *
 * <p>It stands in a decoration step of its own, after the flood and before the crate caves, so it lays its pods in
 * still water and leaves still water where it clears. It draws nothing from the decoration random: its places are the
 * seed's alone. It writes only its own chunk, {@link CrateCaveFeature#EDGE} blocks clear of its sides (ADR 0088).
 */
public record ConvoyNineFeature() implements Feature {
    public static final MapCodec<ConvoyNineFeature> CODEC = MapCodec.unit(ConvoyNineFeature::new);

    /** Note N16, Captain Okoro's log. */
    public static final int LOG = 16;

    /** Note N17, the hymn sheet. */
    public static final int HYMN_SHEET = 17;

    /** The head's clearing, in blocks from its middle corner: four each way, eight across. */
    static final int HALF = 4;

    /** Rows of water the clearing keeps over its floor: the Hauler's four and room to hook it from above. */
    static final int ROOM = 8;

    /**
     * The light in the water at the head, inside the Hauler: its lamps burn, and an entity lights nothing round it. It
     * stays when the Hauler is towed off.
     */
    // test-seam: the test reads the light the feature leaves
    public static final int LAMP_LIGHT = 12;

    /** Rows over the zone's lowest where a pod stands when its columns hold no floor. */
    private static final int FALLBACK_FLOOR = 14;

    /** Rows over the zone's lowest where the search for the road's floor starts, going down: the road's own middle. */
    private static final int ROAD_MIDDLE = 28;

    public static void register() {
        Registry.register(
                BuiltInRegistries.FEATURE_TYPE,
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "convoy_nine"),
                CODEC);
    }

    @Override
    public MapCodec<ConvoyNineFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource unused, BlockPos origin) {
        ChunkAccess chunk = level.getChunk(origin);
        ChunkPos pos = chunk.getPos();
        ConvoyNine.Line line = ConvoyNine.line(level.getLevel());
        boolean head = line.head().chunk().equals(pos);
        List<Integer> followers = line.followersIn(pos);
        if (!head && followers.isEmpty()) {
            return false;
        }
        Optional<Band> band = CrateCaveFeature.bandOf(level, generator, ConvoyNine.LAYER);
        if (band.isEmpty()) {
            return false;
        }
        Zones.Span road = Zones.span(band.get(), ConvoyNine.ROAD_ZONE);
        for (int place : followers) {
            pod(chunk, band.get(), road, line.stops().get(place));
        }
        if (head) {
            clearing(chunk, band.get(), road, line.head());
        }
        return true;
    }

    private static void pod(ChunkAccess chunk, Band band, Zones.Span road, ConvoyNine.Stop stop) {
        int reach = DrownedPodBlock.REACH;
        FloodedFloor floor = FloodedFloor.below(
                chunk,
                stop.x() - reach,
                stop.z() - reach,
                2 * reach + 1,
                road.low() + ROAD_MIDDLE,
                road.low() + 1,
                road.low() + FALLBACK_FLOOR);
        floor.lay(chunk, band);
        for (BlockPos at : BlockPos.betweenClosed(-reach, -reach, -reach, reach, reach, reach)) {
            FloodedFloor.set(
                    chunk,
                    new BlockPos(stop.x() + at.getX(), floor.y() + reach + at.getY(), stop.z() + at.getZ()),
                    DrownedPodBlock.cell(stop.facing(), at.getX(), at.getY(), at.getZ()));
        }
    }

    private static void clearing(ChunkAccess chunk, Band band, Zones.Span road, ConvoyNine.Stop head) {
        FloodedFloor floor = FloodedFloor.below(
                chunk,
                head.x() - HALF,
                head.z() - HALF,
                2 * HALF,
                road.low() + ROAD_MIDDLE,
                road.low() + 1,
                road.low() + FALLBACK_FLOOR);
        floor.lay(chunk, band);
        floor.clear(chunk, band, ROOM);
        FloodedFloor.set(
                chunk,
                new BlockPos(head.x(), floor.y() + 2, head.z()),
                Blocks.LIGHT
                        .defaultBlockState()
                        .setValue(LightBlock.LEVEL, LAMP_LIGHT)
                        .setValue(LightBlock.WATERLOGGED, true));
        FloodedFloor.set(chunk, beside(head, floor.y(), true), NoteBlock.underWater(LOG));
        FloodedFloor.set(chunk, beside(head, floor.y(), false), NoteBlock.underWater(HYMN_SHEET));
    }

    /**
     * A block on the floor one clear of the Hauler, on its middle line: before its nose, or behind it. The head is a
     * corner, so west and north of it start a block further out.
     */
    public static BlockPos beside(ConvoyNine.Stop head, int y, boolean before) {
        Direction way = before ? head.facing() : head.facing().getOpposite();
        int out = way.getAxisDirection() == Direction.AxisDirection.POSITIVE ? HALF - 1 : HALF;
        return new BlockPos(head.x() + way.getStepX() * out, y, head.z() + way.getStepZ() * out);
    }
}
