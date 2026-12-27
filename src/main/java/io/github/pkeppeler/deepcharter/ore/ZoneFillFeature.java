package io.github.pkeppeler.deepcharter.ore;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.AirFaceLiningFeature;
import io.github.pkeppeler.deepcharter.layer.gen.BandBiomeSource;
import io.github.pkeppeler.deepcharter.layer.gen.ChunkWrites;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.material.FluidState;
import org.jspecify.annotations.Nullable;

/**
 * Fills one zone of a layer, one stone block at a time: each block becomes an ore with the chance of its entry
 * (the first entry that the roll falls in), and a block that is not ore becomes a hazard in the same way with a
 * second roll. The chances come from the original game's rows (see the zone tables in ADR 0015), so a block is
 * judged on its own, as a tile was.
 *
 * <p>It is a placed feature of the zone's own biome with no placement modifiers, so it runs once for each chunk, at
 * the chunk's corner, and it only touches that chunk's blocks of {@code zone} (a part of the layer, by
 * {@link Zones#index}). Only the layer's own rock ({@link LayerBlocks#GROUND}) is replaced: caves, the crust and anything an earlier step
 * placed stay as they are. An ore, and Company rock, is placed in the rock it replaces ({@link OreBlock#in}, {@link CompanyRockBlock#in}).
 * A fluid hazard is not placed where it would face a cell it could flow into: the rock stays
 * ({@link #wouldFlow}, #1966).
 *
 * <p>The zone is a third of {@code layer}, counted from 1. In a layer dimension the layer is the whole level. In a campaign world (its
 * generator's biome source is a {@link BandBiomeSource}) it is a band of the level, so the fill finds its rows there (#743).
 *
 * @param layer   the layer the zone is in, counted from 1
 * @param zone    0 for the top zone of the layer, {@code Zones.count(layer) - 1} for the bottom
 * @param ores    ore blocks and the chance of each for a block of stone
 * @param hazards hazard blocks and the chance of each for a block of stone that is not ore
 */
public record ZoneFillFeature(int layer, int zone, List<Entry<OreBlock>> ores, List<Entry<Block>> hazards)
        implements Feature {
    /** A block and the chance of it for one stone block. */
    public record Entry<B extends Block>(B block, double chance) {
        static <B extends Block> Codec<Entry<B>> codec(Codec<B> blocks) {
            return RecordCodecBuilder.create(instance -> instance.group(
                            blocks.fieldOf("block").forGetter(Entry::block),
                            Codec.doubleRange(0, 1).fieldOf("chance").forGetter(Entry::chance))
                    .apply(instance, Entry::new));
        }
    }

    /** An ore entry names an ore block, so the fill can always give it a host. */
    private static final Codec<Entry<OreBlock>> ORE_ENTRY = Entry.codec(BuiltInRegistries.BLOCK
            .byNameCodec()
            .flatXmap(
                    block -> block instanceof OreBlock ore
                            ? DataResult.success(ore)
                            : DataResult.error(() -> block + " is not an ore block"),
                    ore -> DataResult.<Block>success(ore)));

    private static final Codec<Entry<Block>> HAZARD_ENTRY = Entry.codec(BuiltInRegistries.BLOCK.byNameCodec());

    public static final MapCodec<ZoneFillFeature> CODEC = RecordCodecBuilder.<ZoneFillFeature>mapCodec(instance ->
                    instance.group(
                                    Codec.intRange(1, Integer.MAX_VALUE)
                                            .fieldOf("layer")
                                            .forGetter(ZoneFillFeature::layer),
                                    Codec.intRange(0, Zones.MAX_COUNT - 1)
                                            .fieldOf("zone")
                                            .forGetter(ZoneFillFeature::zone),
                                    ORE_ENTRY.listOf().fieldOf("ores").forGetter(ZoneFillFeature::ores),
                                    HAZARD_ENTRY.listOf().fieldOf("hazards").forGetter(ZoneFillFeature::hazards))
                            .apply(instance, ZoneFillFeature::new))
            .validate(feature -> !within(feature.ores) || !within(feature.hazards)
                    ? DataResult.error(() ->
                            "The chances of a zone fill's ores, and of its hazards, must each add up to at most 1")
                    : Zones.requireZone(feature.layer, feature.zone).map(zone -> feature));

    private static boolean within(List<? extends Entry<?>> entries) {
        return entries.stream().mapToDouble(Entry::chance).sum() <= 1.0 + 1e-9;
    }

    @Override
    public MapCodec<ZoneFillFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        Band band = LayerChain.layerBand(generator, level, layer, "A zone fill");
        int minY = band.minY();
        int height = band.height();
        int firstX = origin.getX() >> 4 << 4;
        int firstZ = origin.getZ() >> 4 << 4;
        // The chunk itself, not the region: a block lookup through the region costs several times as much, and this
        // reads every block of a zone of the layer. The chunk's own writes keep its heightmaps and light sources.
        ChunkAccess chunk = level.getChunk(origin);
        boolean placed = false;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        // The zone is a run of rows (a part of the layer); find its ends once.
        int low = minY;
        int zones = Zones.count(layer);
        while (Zones.index(zones, minY, height, low) != zone) {
            low++;
        }
        int high = low;
        while (high + 1 < minY + height && Zones.index(zones, minY, height, high + 1) == zone) {
            high++;
        }
        // A level cut to part of a band (the cost test's floors, ADR 0086) holds only some of the zone's rows. Every
        // shipped level holds whole bands, so this changes nothing there.
        low = Math.max(low, chunk.getMinY());
        high = Math.min(high, chunk.getMinY() + chunk.getHeight() - 1);
        // The rolls and the states they place do not change from block to block, and a zone holds few rocks, so each
        // rock's ore states are worked out once (ZoneFillHosts). A section that holds nothing but ground is not read
        // block by block: its blocks are only rolled for, and the few that place something are read.
        double[] oreFloors = floors(ores);
        double[] hazardFloors = floors(hazards);
        ChunkWrites writes = new ChunkWrites(chunk);
        ZoneFillHosts hosts = new ZoneFillHosts(ores.size(), hazards.size());
        for (int index = chunk.getSectionIndex(low); index <= chunk.getSectionIndex(high); index++) {
            LevelChunkSection section = chunk.getSection(index);
            if (section.hasOnlyAir() || !section.maybeHas(state -> state.is(LayerBlocks.GROUND))) {
                continue;
            }
            boolean onlyGround = !section.maybeHas(state -> !state.is(LayerBlocks.GROUND));
            int sectionY = chunk.getSectionYFromSectionIndex(index) << 4;
            for (int y = Math.max(low, sectionY); y <= Math.min(high, sectionY + 15); y++) {
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        @Nullable BlockState rock = null;
                        if (!onlyGround) {
                            rock = section.getBlockState(x, y & 15, z);
                            if (!hosts.select(rock)) {
                                continue;
                            }
                        }
                        int ore = roll(oreFloors, random);
                        int hazard = ore >= 0 ? -1 : roll(hazardFloors, random);
                        if (ore < 0 && hazard < 0) {
                            continue;
                        }
                        if (rock == null) {
                            rock = section.getBlockState(x, y & 15, z);
                            hosts.select(rock);
                        }
                        BlockState state;
                        if (ore >= 0) {
                            @Nullable BlockState[] oreStates = hosts.oreStates();
                            state = oreStates[ore];
                            if (state == null) {
                                state = ores.get(ore).block().in(rock);
                                oreStates[ore] = state;
                            }
                        } else {
                            @Nullable BlockState[] hazardStates = hosts.hazardStates();
                            state = hazardStates[hazard];
                            if (state == null) {
                                Block block = hazards.get(hazard).block();
                                state = block instanceof CompanyRockBlock company
                                        ? company.in(rock)
                                        : block.defaultBlockState();
                                hazardStates[hazard] = state;
                            }
                        }
                        pos.set(firstX + x, y, firstZ + z);
                        if (ore < 0 && wouldFlow(level, chunk, state, pos, x, z)) {
                            continue;
                        }
                        writes.set(x, y, z, state);
                        placed = true;
                    }
                }
            }
        }
        return placed;
    }

    /**
     * True when {@code state} is a fluid that would face, at {@code pos} (column {@code x, z} of the chunk), a cell it
     * could flow into: below it or beside it, air, growth ({@link AirFaceLiningFeature#isGrowth}) or any other block a
     * fluid replaces that holds no fluid itself. The fill leaves the rock there instead (#1966). A fluid written into a
     * chunk being generated gets no tick of its own, so lava the fill left facing a cave hung on the wall as a still
     * source until something beside it changed; making each such source pour as the chunk loaded flooded layer 2's
     * caverns and the structures in them. In the rock, lava waits for the drill or a hand to open it, and the opening
     * updates it, so it flows. Layer 3's lining already seals its cavern faces this way. Growth counts as open, as for
     * the lining, so a cell a neighbour grew into reads the same whichever chunk generated first; a cell across the
     * chunk's side is read through the level.
     */
    private static boolean wouldFlow(
            WorldGenLevel level, ChunkAccess chunk, BlockState state, BlockPos pos, int x, int z) {
        FluidState fluid = state.getFluidState();
        if (fluid.isEmpty()) {
            return false;
        }
        boolean edge = x == 0 || x == 15 || z == 0 || z == 15;
        for (Direction side : FLOW_SIDES) {
            BlockPos next = pos.relative(side);
            if (next.getY() < chunk.getMinY()) {
                continue;
            }
            BlockState there = edge ? level.getBlockState(next) : chunk.getBlockState(next);
            // An open cell is a way out whatever the order its chunk was filled in: a neighbour's flood water (#2162)
            // reads as the air it replaced. Any other fluid beside it is no way out: lava does not flow into lava,
            // and a liquid block counts as replaceable. The cheap fluid check goes first, so a cell with no fluid,
            // nearly every one, asks the tag only as it did before the flood.
            if (there.getFluidState().isEmpty()
                    ? AirFaceLiningFeature.isGrowth(there) || there.canBeReplaced(fluid.getType())
                    : AirFaceLiningFeature.isGrowth(there)) {
                return true;
            }
        }
        return false;
    }

    /** The cells a fluid can flow into: below and the four sides, never up. */
    private static final Direction[] FLOW_SIDES = {
        Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST
    };

    /** The running totals of the entries' chances, so that a roll finds its entry the way a sum over the list would. */
    private static double[] floors(List<? extends Entry<?>> entries) {
        double[] floors = new double[entries.size()];
        double floor = 0;
        for (int i = 0; i < floors.length; i++) {
            floor += entries.get(i).chance();
            floors[i] = floor;
        }
        return floors;
    }

    /** One roll over the running totals: the index of the first one the roll falls below, or -1 for none. No entries, no roll. */
    private static int roll(double[] floors, RandomSource random) {
        if (floors.length == 0) {
            return -1;
        }
        double roll = random.nextDouble();
        for (int i = 0; i < floors.length; i++) {
            if (roll < floors[i]) {
                return i;
            }
        }
        return -1;
    }
}
