package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.Checkpoint;
import io.github.pkeppeler.deepcharter.layer.FixedPlace;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.gen.AirFaceLiningFeature;
import io.github.pkeppeler.deepcharter.layer.gen.DrawsAfterLining;
import io.github.pkeppeler.deepcharter.layer.gen.OpenCells;
import io.github.pkeppeler.deepcharter.test.mixin.FixedSitesAccess;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestLevels;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.material.Fluids;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The layers are the same in whatever order their chunks are decorated (ADR 0088, #2162, #2563). The game decorates a
 * chunk's neighbours side by side, so the order two of them come in is luck, and to load one before the other does not
 * set it: a test that did so passed over geodes that hung on it. Here the test decorates the chunks itself, a block of
 * them that {@code campaign_full} and {@code campaign_sample} have made as far as their rock, first to last in one and
 * last to first in the other, and compares every block of every layer.
 * Run red: a lining that saw a neighbour's geode, 3 blocks here, and one that took a neighbour's spire for rock, 29;
 * and
 * at {@link #RIVERS} one that saw the bed of a neighbour's river in place of the cave it was (#2717).
 */
public class DrownedDeepOrderTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(DrownedDeepOrderTest.class);
    private static final String FULL = "campaign_full";
    private static final String SAMPLE = "campaign_sample";
    /** The low corner of the chunks compared, where geodes and spires stand across chunk sides, and how many. */
    private static final ChunkPos FIRST = new ChunkPos(6348, 6300);

    /** Chunks where hazards of layer 6 lie beside the beds of a neighbour's rivers. */
    private static final ChunkPos RIVERS = new ChunkPos(898, 8800);

    /** Chunks with rivers for the old ground's test: decorated chunks stay so, and each test needs its own. */
    private static final ChunkPos BORDER = new ChunkPos(898, 8900);

    /** With this in the environment, {@link #wideGround} runs: some minutes, by hand after a change to a layer. */
    private static final String WIDE_RUN = "DEEPCHARTER_ORDER_WIDE";

    /** As far as the lining of layers 4 and 5 looks for an open cell. */
    private static final int REACH = 1 + AirFaceLiningFeature.SEAL_MARGIN;

    private static final int WIDE = 6;
    private static final int DEEP = 4;

    /** Blocks that only a feature of layers 5 and 6 places: a run without one of them has not tried that feature. */
    private static final List<Block> GROWN = List.of(
            LayerBlocks.CHALCEDONY,
            LayerBlocks.LATTICE_CRYSTAL,
            LayerBlocks.CRYSTAL_CLUSTER,
            LayerBlocks.CRYSTAL_THREAD,
            LayerBlocks.ARTERY);

    /** What the stand-in level asks the real one: nothing that reads or changes a block. */
    private static final Set<String> FORWARDED = Set.of(
            "dimensionType",
            "enabledFeatures",
            "environmentAttributes",
            "getBiomeManager",
            "getLevel",
            "getSeaLevel",
            "getSeed",
            "getUncachedNoiseBiome",
            "registryAccess");

    @GameTest(environment = CampaignEnvironments.SYNC_CHUNK_LOAD, maxTicks = 2400)
    public void theLayersAreTheSameInWhateverOrderChunksAreDecorated(GameTestHelper helper) {
        List<ChunkPos> order = block(FIRST, WIDE, DEEP);
        Set<Block> seen = new HashSet<>();
        Map<ChunkPos, ChunkAccess> forward = expectOneWorld(helper, order, seen);
        expect(helper, seen.containsAll(GROWN), "the chunks hold no trace of a feature of layers 5 and 6: %s", GROWN);
        expectBanks(helper, forward, order);
        ServerLevel full = TestLevels.deepcharter(helper.getLevel().getServer(), FULL);
        ChunkPos inner = new ChunkPos(FIRST.x() + 1, FIRST.z() + 1);
        for (CampaignBands.Band band : List.of(CampaignBands.LAYER_4, CampaignBands.LAYER_5, CampaignBands.LAYER_6)) {
            expectOneAnswer(helper, standIn(full, forward, inner), Objects.requireNonNull(forward.get(inner)), band);
        }
        helper.succeed();
    }

    /** The same round a river of layer 6, where the lining has to know a bed that is not drawn yet. */
    @GameTest(environment = CampaignEnvironments.SYNC_CHUNK_LOAD, maxTicks = 2400)
    public void aRiversBedIsTheSameInWhateverOrder(GameTestHelper helper) {
        expectOneWorld(helper, block(RIVERS, WIDE, DEEP), new HashSet<>());
        helper.succeed();
    }

    /**
     * Old ground that is decorated beside new: the game runs a river's feature there too, for the biomes of the chunk
     * beside it, and no river may be drawn, since the new chunk was told of none (ADR 0285).
     */
    @GameTest(environment = CampaignEnvironments.SYNC_CHUNK_LOAD, maxTicks = 2400)
    public void oldGroundBesideNewGetsNoRiverInWhateverOrder(GameTestHelper helper) {
        List<ChunkPos> order = block(BORDER, WIDE, DEEP);
        // Every second one, so that each has new ground on its four sides.
        Predicate<ChunkPos> old = pos -> (pos.x() + pos.z()) % 2 == 0;
        Map<ChunkPos, ChunkAccess> made = expectOneWorld(helper, order, new HashSet<>(), old);
        int rivers = 0;
        for (ChunkPos pos : order) {
            ChunkAccess chunk = Objects.requireNonNull(made.get(pos));
            for (int row : new int[] {-1383, -1413, -1443}) {
                for (BlockPos at : BlockPos.betweenClosed(
                        pos.getMinBlockX(), row, pos.getMinBlockZ(), pos.getMaxBlockX(), row, pos.getMaxBlockZ())) {
                    if (chunk.getFluidState(at).isSource()
                            && chunk.getBlockState(at.above()).isAir()) {
                        rivers++;
                        expect(helper, !old.test(pos), "a river runs in old ground at %s", at);
                    }
                }
            }
        }
        expect(helper, rivers > 0, "no river runs in the new chunks");
        helper.succeed();
    }

    /**
     * And round Checkpoint's hall, whose shell closes the tubes it cuts. It is whole there, its sign over the gate, and
     * the lava of its floor channel has nowhere to flow. It is drawn at the seed's furthest site: the one it has in
     * these levels lies among the ground of other tests, which may come first and leave its chunks finished.
     */
    @GameTest(environment = CampaignEnvironments.SYNC_CHUNK_LOAD, maxTicks = 2400)
    public void checkpointIsTheSameInWhateverOrder(GameTestHelper helper) {
        ServerLevel full = TestLevels.deepcharter(helper.getLevel().getServer(), FULL);
        BlockPos middle = FixedPlace.CHECKPOINT
                .sites(full.getSeed(), TestLayers.band(full, Checkpoint.LAYER))
                .getLast();
        List<ChunkPos> hall = FixedPlace.CHECKPOINT.chunks(middle);
        ChunkPos low = hall.getFirst();
        ChunkPos high = hall.getLast();
        List<ChunkPos> order =
                block(new ChunkPos(low.x() - 1, low.z() - 1), high.x() - low.x() + 3, high.z() - low.z() + 3);
        Map<ResourceKey<Level>, BlockPos> middles = Objects.requireNonNull(
                FixedSitesAccess.deepcharter$middles().get(FixedPlace.CHECKPOINT), "every place has its map");
        Map<ResourceKey<Level>, BlockPos> settled = Map.copyOf(middles);
        Map<ChunkPos, ChunkAccess> chunks;
        try {
            middles.replaceAll((level, site) -> middle);
            chunks = expectOneWorld(helper, order, new HashSet<>());
        } finally {
            middles.putAll(settled);
        }
        int tiles = 0;
        int channel = 0;
        for (BlockPos pos : BlockPos.betweenClosed(
                middle.offset(-Checkpoint.HALF_LENGTH, -6, -Checkpoint.HALF_WIDTH),
                middle.offset(Checkpoint.HALF_LENGTH, Checkpoint.HEIGHT, Checkpoint.HALF_WIDTH))) {
            tiles += at(chunks, pos).getBlockState(pos).is(ColonyKit.ENAMEL_SIGN) ? 1 : 0;
            if (!at(chunks, pos).getFluidState(pos).isSource()) {
                continue;
            }
            channel++;
            expect(
                    helper,
                    !at(chunks, pos).getFluidTicks().hasScheduledTick(pos, Fluids.LAVA),
                    "the lava at %s waits to flow",
                    pos);
            for (Direction way : Direction.values()) {
                BlockPos beside = pos.relative(way);
                expect(
                        helper,
                        way == Direction.UP
                                || !at(chunks, beside).getFluidState(beside).isEmpty()
                                || !at(chunks, beside).getBlockState(beside).canBeReplaced(Fluids.LAVA),
                        "the lava at %s could flow %s",
                        pos,
                        way);
            }
        }
        expect(helper, tiles == 11, "the hall at %s has %s tiles of its sign", middle, tiles);
        expect(helper, channel == 17 * 3 * 8, "the hall's channel has %s blocks of lava", channel);
        expect(helper, at(chunks, middle).getBlockState(middle).isAir(), "the hall at %s is not open", middle);
        helper.succeed();
    }

    /** A hundred chunks at each of six places. */
    @GameTest(environment = CampaignEnvironments.SYNC_CHUNK_LOAD, maxTicks = 72_000)
    public void wideGround(GameTestHelper helper) {
        if (System.getenv(WIDE_RUN) != null) {
            for (ChunkPos first : List.of(
                    new ChunkPos(896, 8797),
                    new ChunkPos(-2210, 4100),
                    new ChunkPos(3120, -5040),
                    new ChunkPos(-7000, -1200),
                    new ChunkPos(12_000, 300),
                    new ChunkPos(250, 2500))) {
                expectOneWorld(helper, block(first, 10, 10), new HashSet<>());
            }
        }
        helper.succeed();
    }

    private static List<ChunkPos> block(ChunkPos first, int wide, int deep) {
        List<ChunkPos> order = new ArrayList<>();
        for (int x = 0; x < wide; x++) {
            for (int z = 0; z < deep; z++) {
                order.add(new ChunkPos(first.x() + x, first.z() + z));
            }
        }
        return order;
    }

    /**
     * Decorates {@code order} first to last and last to first and expects the same blocks; adds each block it meets to
     * {@code seen} and answers the chunks of the first.
     */
    private static Map<ChunkPos, ChunkAccess> expectOneWorld(
            GameTestHelper helper, List<ChunkPos> order, Set<Block> seen) {
        return expectOneWorld(helper, order, seen, pos -> false);
    }

    /** As {@link #expectOneWorld(GameTestHelper, List, Set)}, with ground from before the layers where {@code old}. */
    private static Map<ChunkPos, ChunkAccess> expectOneWorld(
            GameTestHelper helper, List<ChunkPos> order, Set<Block> seen, Predicate<ChunkPos> old) {
        Map<ChunkPos, ChunkAccess> forward =
                decorated(helper, TestLevels.deepcharter(helper.getLevel().getServer(), FULL), order, old);
        Map<ChunkPos, ChunkAccess> backward =
                decorated(helper, TestLevels.deepcharter(helper.getLevel().getServer(), SAMPLE), order.reversed(), old);
        List<String> differ = new ArrayList<>();
        int compared = 0;
        for (ChunkPos pos : order) {
            compared += compare(
                    Objects.requireNonNull(forward.get(pos)), Objects.requireNonNull(backward.get(pos)), differ, seen);
        }
        LOGGER.info(
                "[decoration-order] {}: {} blocks compared in {} chunks, {} differ",
                order.getFirst(),
                compared,
                order.size(),
                differ.size());
        expect(
                helper,
                differ.isEmpty(),
                "%s blocks depend on which chunk was decorated first, the first: %s",
                differ.size(),
                differ.subList(0, Math.min(8, differ.size())));
        return forward;
    }

    /**
     * The lining reads open cells in one of two ways, by how many seals a chunk holds, so both have to say the same
     * of every cell of {@code band}, those at the chunk's sides included.
     */
    private static void expectOneAnswer(
            GameTestHelper helper, WorldGenLevel level, ChunkAccess chunk, CampaignBands.Band band) {
        int low = band.minY();
        int high = low + band.height() - 1;
        // Of layer 6's rivers and hall too, in any band: a row of theirs is in none but their own.
        List<DrawsAfterLining.Drawn> later =
                DrawsAfterLining.all(List.of(feature("still_rivers"), feature("checkpoint")), level, chunk.getPos());
        OpenCells each = OpenCells.each(level, chunk, later);
        OpenCells map = OpenCells.map(level, chunk, low, high, REACH, later);
        int near = 0;
        int cells = 0;
        for (int y = low; y <= high; y++) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int distance = 1; distance <= REACH; distance++) {
                        boolean mapped = map.near(x, y, z, distance);
                        expect(
                                helper,
                                each.near(x, y, z, distance) == mapped,
                                "%s: an open cell within %s of %s %s %s is %s by the map alone",
                                band,
                                distance,
                                x,
                                y,
                                z,
                                mapped);
                        near += mapped ? 1 : 0;
                        cells++;
                    }
                }
            }
        }
        expect(helper, near > 0 && near < cells, "%s: %s of %s cells are near an open one", band, near, cells);
    }

    private static ResourceKey<Feature> feature(String path) {
        return ResourceKey.create(Registries.FEATURE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path));
    }

    /**
     * Gives {@code chunk} the biome that ground from before every layer has, as the ring round an old world's ground
     * has its rock and its caves and nothing grown in them (ADR 0285).
     */
    private static void makeOld(ServerLevel level, ChunkAccess chunk) {
        Holder<Biome> plains = level.registryAccess().getOrThrow(Biomes.PLAINS);
        chunk.fillBiomesFromNoise((x, y, z) -> plains);
    }

    /**
     * No river of layer 6 stands open beside old ground: each lava block at the side of a chunk there has rock across
     * the side, or ends short of it (ADR 0309).
     */
    private static void expectBanks(GameTestHelper helper, Map<ChunkPos, ChunkAccess> chunks, List<ChunkPos> order) {
        int rivers = 0;
        for (ChunkPos pos : order) {
            ChunkAccess chunk = Objects.requireNonNull(chunks.get(pos));
            for (BlockPos at : BlockPos.betweenClosed(
                    pos.getMinBlockX(),
                    CampaignBands.LAYER_6.minY(),
                    pos.getMinBlockZ(),
                    pos.getMaxBlockX(),
                    CampaignBands.LAYER_6.maxY(),
                    pos.getMaxBlockZ())) {
                if (!chunk.getFluidState(at).isSource()) {
                    continue;
                }
                rivers++;
                for (Direction way : Direction.Plane.HORIZONTAL) {
                    BlockPos beside = at.relative(way);
                    ChunkPos there = ChunkPos.containing(beside);
                    expect(
                            helper,
                            there.equals(pos)
                                    || order.contains(there)
                                    || !Objects.requireNonNull(chunks.get(there))
                                            .getBlockState(beside)
                                            .isAir(),
                            "lava at %s stands open beside old ground",
                            at);
                }
            }
        }
        expect(helper, rivers > 0, "the chunks hold no lava of layer 6");
    }

    /** The chunks of {@code order} in {@code level}, decorated in that order, with a ring of bare rock round them. */
    private static Map<ChunkPos, ChunkAccess> decorated(
            GameTestHelper helper, ServerLevel level, List<ChunkPos> order, Predicate<ChunkPos> old) {
        Map<ChunkPos, ChunkAccess> chunks = new HashMap<>();
        for (ChunkPos pos : order) {
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    ChunkPos at = new ChunkPos(pos.x() + x, pos.z() + z);
                    if (chunks.containsKey(at)) {
                        continue;
                    }
                    // sync-load: a chunk as it is before decoration, in a batch that each test has to itself
                    ChunkAccess chunk =
                            Objects.requireNonNull(level.getChunk(at.x(), at.z(), ChunkStatus.TERRAIN, true));
                    expect(
                            helper,
                            chunk.getPersistedStatus() == ChunkStatus.TERRAIN,
                            "another test has made the chunk at %s as far as %s: it takes no blocks here",
                            at,
                            chunk.getPersistedStatus());
                    chunks.put(at, chunk);
                    if (!order.contains(at) || old.test(at)) {
                        makeOld(level, chunk);
                    }
                }
            }
        }
        for (ChunkPos pos : order) {
            level.getChunkSource()
                    .getGenerator()
                    .applyBiomeDecoration(
                            standIn(level, chunks, pos),
                            Objects.requireNonNull(chunks.get(pos)),
                            level.structureManager());
        }
        return chunks;
    }

    /**
     * What a chunk is decorated through: {@code chunks} and nothing of the world round them. It is looser than the
     * game's {@code WorldGenRegion} in one way: a write into a neighbour of the chunk's neighbours, which the region
     * refuses, goes through here when that chunk is one of the block. Such a write makes the two orders differ all the
     * same, and a read past the block fails.
     */
    private static WorldGenLevel standIn(ServerLevel level, Map<ChunkPos, ChunkAccess> chunks, ChunkPos center) {
        RandomSource random = RandomSource.create(center.pack());
        InvocationHandler handler = (proxy, method, args) -> {
            switch (method.getName()) {
                case "getChunk" -> {
                    if (args.length > 1) {
                        return chunk(chunks, (int) args[0], (int) args[1]);
                    }
                }
                case "getBlockState" -> {
                    return at(chunks, (BlockPos) args[0]).getBlockState((BlockPos) args[0]);
                }
                case "getFluidState" -> {
                    return at(chunks, (BlockPos) args[0]).getFluidState((BlockPos) args[0]);
                }
                case "getBlockEntity" -> {
                    return at(chunks, (BlockPos) args[0]).getBlockEntity((BlockPos) args[0]);
                }
                case "setBlock" -> {
                    BlockPos pos = (BlockPos) args[0];
                    at(chunks, pos).setBlockState(pos, (BlockState) args[1], (int) args[2]);
                    return true;
                }
                case "getHeight" -> {
                    if (args != null && args.length == 3) {
                        int x = (int) args[1];
                        int z = (int) args[2];
                        return chunk(chunks, x >> 4, z >> 4).getHeight((Heightmap.Types) args[0], x & 15, z & 15) + 1;
                    }
                }
                case "getRandom" -> {
                    return random;
                }
                default -> {}
            }
            if (method.isDefault()) {
                return InvocationHandler.invokeDefault(proxy, method, args);
            }
            if (FORWARDED.contains(method.getName()) || method.getDeclaringClass() == Object.class) {
                try {
                    return method.invoke(level, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
            throw new UnsupportedOperationException("the stand-in level does not answer " + method);
        };
        return (WorldGenLevel) Proxy.newProxyInstance(
                WorldGenLevel.class.getClassLoader(), new Class<?>[] {WorldGenLevel.class}, handler);
    }

    private static ChunkAccess at(Map<ChunkPos, ChunkAccess> chunks, BlockPos pos) {
        return chunk(chunks, pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static ChunkAccess chunk(Map<ChunkPos, ChunkAccess> chunks, int x, int z) {
        return Objects.requireNonNull(
                chunks.get(new ChunkPos(x, z)),
                () -> "decoration reached past its neighbours, to chunk " + x + ", " + z);
    }

    /**
     * Compares every block of the layers in two copies of one chunk; adds each that differs to {@code differ} and what
     * stands there to {@code seen}.
     */
    private static int compare(ChunkAccess one, ChunkAccess other, List<String> differ, Set<Block> seen) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int count = 0;
        for (int y = CampaignBands.layer(CampaignBands.lastLayer()).minY();
                y < CampaignBands.layer(1).topExclusive();
                y++) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    at.set(one.getPos().getBlockX(x), y, one.getPos().getBlockZ(z));
                    count++;
                    BlockState state = one.getBlockState(at);
                    seen.add(state.getBlock());
                    if (state != other.getBlockState(at)) {
                        differ.add(at.toShortString() + " " + state + " / " + other.getBlockState(at));
                    }
                }
            }
        }
        return count;
    }
}
