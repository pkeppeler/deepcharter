package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.MapCodec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.BadgerShrine;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.RoomSeal;
import io.github.pkeppeler.deepcharter.layer.Zones;
import java.util.ArrayList;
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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * The Badger's shrine (#2164), in the one chunk of the Quiet that {@link BadgerShrine#chunk} draws from the world's
 * seed: a clearing on the cavern floor where the wreck lies, ringed by eight kneeling shapes bowed toward it, with the
 * offering (one block of the restore's catalyst ore) set in the floor before its drill, three prayer cards against its
 * nose, and glowcaps at the corners. The pod itself is set on the clearing when the chunk first loads ({@code
 * BadgerWreck}).
 *
 * <p>It stands in layer 3's own step after the crate caves, where it sorts after every feature already there, so it
 * reseeds none of them (ADR 0015), and it runs after the fill, the lining and the growth, so it clears and builds on
 * what they made. It draws nothing from the decoration random: its place is the seed's alone. It reads and writes only
 * its own chunk, {@link CrateCaveFeature#EDGE} blocks clear of its sides, so the lining of a neighbour reads the same
 * cells whichever chunk is built first (ADR 0088).
 */
public record BadgerShrineFeature() implements Feature {
    public static final MapCodec<BadgerShrineFeature> CODEC = MapCodec.unit(BadgerShrineFeature::new);

    /** The clearing, in the shrine's axes: {@code u} and {@code v} from -4 to 3, eight blocks across. */
    private static final int LOW = -4;

    private static final int HIGH = 3;

    /** Rows of air the clearing keeps over its floor: the pod's three and room to stand on its roof. */
    private static final int ROOM = 7;

    /** The floor is looked for this many rows over the Quiet's lowest. */
    private static final int FLOOR_SEARCH = 40;

    /** Where the floor goes when the clearing's columns hold no floor at all: rows over the Quiet's lowest. */
    private static final int FALLBACK_FLOOR = 6;

    /** The kneeling shapes: {u, v} and the way each faces, toward the wreck. */
    private static final List<Kneeler> KNEELERS = List.of(
            new Kneeler(-4, -2, Direction.EAST),
            new Kneeler(-4, 1, Direction.EAST),
            new Kneeler(3, -2, Direction.WEST),
            new Kneeler(3, 1, Direction.WEST),
            new Kneeler(-2, -4, Direction.SOUTH),
            new Kneeler(1, -4, Direction.SOUTH),
            new Kneeler(-2, 3, Direction.NORTH),
            new Kneeler(1, 3, Direction.NORTH));

    /** The prayer cards before the pod's nose, beside the offering: one for each of the crew. */
    private static final int[][] CARDS = {{-2, 2}, {-1, 2}, {1, 2}};

    /** The glowcaps at the clearing's corners: the shrine's only light, cold. */
    private static final int[][] GLOWCAPS = {{LOW, LOW}, {HIGH, LOW}, {LOW, HIGH}, {HIGH, HIGH}};

    private record Kneeler(int u, int v, Direction facing) {}

    public static void register() {
        Registry.register(
                BuiltInRegistries.FEATURE_TYPE,
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "badger_shrine"),
                CODEC);
    }

    @Override
    public MapCodec<BadgerShrineFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource unused, BlockPos origin) {
        ChunkAccess chunk = level.getChunk(origin);
        if (!BadgerShrine.isSite(level.getSeed(), chunk.getPos())) {
            return false;
        }
        Optional<Band> band = CrateCaveFeature.bandOf(level, generator, BadgerShrine.LAYER);
        if (band.isEmpty()) {
            return false;
        }
        Zones.Span quiet = Zones.span(band.get().minY(), band.get().height(), BadgerShrine.ZONE);
        build(chunk, band.get(), floor(chunk, quiet));
        return true;
    }

    /**
     * The row the clearing stands on: the middle of the rows where its columns first meet open air over the rock, low
     * in the Quiet, so most of it already stands on the cavern's own floor.
     */
    static int floor(ChunkAccess chunk, Zones.Span quiet) {
        ChunkPos pos = chunk.getPos();
        List<Integer> floors = new ArrayList<>();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int u = LOW; u <= HIGH; u++) {
            for (int v = LOW; v <= HIGH; v++) {
                BlockPos column = BadgerShrine.at(pos, u, 0, v);
                for (int y = quiet.low() + 1; y <= Math.min(quiet.high(), quiet.low() + FLOOR_SEARCH); y++) {
                    boolean open = chunk.getBlockState(at.set(column.getX(), y, column.getZ()))
                            .isAir();
                    if (open
                            && !chunk.getBlockState(at.set(column.getX(), y - 1, column.getZ()))
                                    .isAir()) {
                        floors.add(y);
                        break;
                    }
                }
            }
        }
        if (floors.isEmpty()) {
            return quiet.low() + FALLBACK_FLOOR;
        }
        floors.sort(Integer::compare);
        return floors.get(floors.size() / 2);
    }

    private static void build(ChunkAccess chunk, Band band, int floor) {
        ChunkPos pos = chunk.getPos();
        // Seal the shell first, as every hollow cut in a layer is (the M2 rules): lava and gas the fill left next to
        // the clearing become the rock of the row.
        for (int u = LOW - 1; u <= HIGH + 1; u++) {
            for (int v = LOW - 1; v <= HIGH + 1; v++) {
                for (int y = floor - 1; y <= floor + ROOM; y++) {
                    BlockPos at = BadgerShrine.at(pos, u, y, v);
                    if (RoomSeal.needsSealing(chunk.getBlockState(at))) {
                        set(chunk, at, LayerBlocks.stratum(band, y).defaultBlockState());
                    }
                }
            }
        }
        for (int u = LOW; u <= HIGH; u++) {
            for (int v = LOW; v <= HIGH; v++) {
                BlockPos ground = BadgerShrine.at(pos, u, floor - 1, v);
                BlockState under = chunk.getBlockState(ground);
                if (under.isAir() || !under.getFluidState().isEmpty()) {
                    set(chunk, ground, LayerBlocks.stratum(band, floor - 1).defaultBlockState());
                }
                for (int y = floor; y < floor + ROOM; y++) {
                    BlockPos at = BadgerShrine.at(pos, u, y, v);
                    if (!chunk.getBlockState(at).isAir()) {
                        set(chunk, at, Blocks.AIR.defaultBlockState());
                    }
                }
            }
        }
        set(
                chunk,
                BadgerShrine.at(pos, BadgerShrine.OFFERING_U, floor - 1, BadgerShrine.OFFERING_V),
                BadgerShrine.offering());
        for (Kneeler kneeler : KNEELERS) {
            set(
                    chunk,
                    BadgerShrine.at(pos, kneeler.u(), floor, kneeler.v()),
                    LayerBlocks.KNEELING_SHAPE
                            .defaultBlockState()
                            .setValue(HorizontalDirectionalBlock.FACING, kneeler.facing()));
        }
        for (int[] card : CARDS) {
            // A card facing south leans on the north side of its block: against the pod's nose.
            set(
                    chunk,
                    BadgerShrine.at(pos, card[0], floor, card[1]),
                    LayerBlocks.PRAYER_CARD
                            .defaultBlockState()
                            .setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH));
        }
        for (int[] glowcap : GLOWCAPS) {
            set(chunk, BadgerShrine.at(pos, glowcap[0], floor, glowcap[1]), LayerBlocks.GLOWCAP.defaultBlockState());
        }
    }

    private static void set(ChunkAccess chunk, BlockPos at, BlockState state) {
        chunk.setBlockState(at, state, Block.UPDATE_CLIENTS);
    }
}
