package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.AirFaceLiningFeature;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for layer 4, the Drowned Deep (#2162), a band of the campaign world: each of its four zones has its
 * flooded cavern, the water is still sources with no tick waiting and nothing open is left dry beside it, no lava
 * stands near it, its zones are the biomes of the {@code deepcharter:drowned_deep} tag, and a bore down into a cavern
 * leaves the shaft above it dry. The band's edges, crust and zone biomes are {@link CampaignTerrainTest}'s, and its
 * fill's ore {@code OrePlacementTest}'s.
 */
public class DrownedDeepTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(DrownedDeepTest.class);
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 6000;
    private static final int LAYER = 4;
    /**
     * The low corner chunk of the sample, a square of {@link #SAMPLE_CHUNKS} chunks a side: no other campaign test
     * generates it.
     */
    private static final int SAMPLE_CHUNK = 60;

    private static final int SAMPLE_CHUNKS = 3;

    private static final TagKey<Biome> DROWNED_DEEP =
            TagKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "drowned_deep"));

    /**
     * The least share of each zone's cells that are water, top zone first: the Seep's pockets and fissures, the Drowned
     * Road's tunnel, Black Water's hall and the Basin's. Under about three quarters of what the sample measured (56%,
     * 66%, 83% and 76%), so a cavern that closes fails.
     */
    private static final double[] MIN_FLOODED = {0.4, 0.5, 0.65, 0.6};

    /** Ticks the water is watched for a change after the sample loads. */
    private static final int WATCH_TICKS = 60;

    /**
     * Each zone has its cavern, flooded: a share of its cells water (at least {@link #MIN_FLOODED}), every water cell a
     * still source, and no air cell left beside the water, so the flood missed nothing a cavern opened. Crate caves are
     * sealed rooms of air and keep their walls, so none of them touches the water either.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void everyZoneHasAFloodedCavernOfStillWater(GameTestHelper helper) {
        whenSampleLoaded(helper, () -> {
            ServerLevel level = TestLayers.level(helper, LAYER);
            LayerChain.Band band = TestLayers.band(level, LAYER);
            int zones = Zones.count(LAYER);
            long[] water = new long[zones];
            long[] cells = new long[zones];
            List<String> dry = new ArrayList<>();
            List<String> flowing = new ArrayList<>();
            for (BlockPos column : columns()) {
                for (int y = band.minY(); y <= band.maxY(); y++) {
                    int zone = Zones.index(band, y);
                    cells[zone]++;
                    BlockPos pos = column.atY(y);
                    BlockState state = state(level, pos);
                    if (!state.getFluidState().is(Fluids.WATER)) {
                        continue;
                    }
                    water[zone]++;
                    if (!state.getFluidState().isSource() && flowing.size() < 5) {
                        flowing.add(pos.toShortString());
                    }
                    for (Direction side : Direction.values()) {
                        BlockPos next = pos.relative(side);
                        if (inSample(next)
                                && next.getY() >= band.minY()
                                && next.getY() <= band.maxY()
                                && state(level, next).isAir()
                                && dry.size() < 5) {
                            dry.add(next.toShortString());
                        }
                    }
                }
            }
            for (int zone = 0; zone < zones; zone++) {
                double share = (double) water[zone] / cells[zone];
                LOGGER.info("[drowned-deep] zone {}: {} of {} cells water ({})", zone, water[zone], cells[zone], share);
                expect(
                        helper,
                        share >= MIN_FLOODED[zone],
                        "zone %s of layer 4 is %.3f water, under %.3f",
                        zone,
                        share,
                        MIN_FLOODED[zone]);
            }
            expect(helper, flowing.isEmpty(), "layer 4 holds flowing water at %s", flowing);
            expect(helper, dry.isEmpty(), "layer 4 has air beside its water at %s", dry);
            helper.succeed();
        });
    }

    /**
     * The flood is written with no fluid tick, as the zone fill's lava is (ADR 0015): no water of the sample has a tick
     * waiting, and over {@value #WATCH_TICKS} ticks none of it moves.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void theFloodWaitsWithNoTick(GameTestHelper helper) {
        whenSampleTicking(helper, () -> {
            ServerLevel level = TestLayers.level(helper, LAYER);
            List<BlockPos> water = waterOf(level);
            expect(helper, !water.isEmpty(), "the sample of layer 4 holds no water");
            for (BlockPos pos : water) {
                expect(
                        helper,
                        !level.getFluidTicks().hasScheduledTick(pos, Fluids.WATER),
                        "the water at %s has a tick waiting",
                        pos.toShortString());
            }
            helper.startSequence()
                    .thenIdle(WATCH_TICKS)
                    .thenExecute(() -> {
                        List<BlockPos> after = waterOf(level);
                        expect(helper, after.equals(water), "layer 4's water moved over %s ticks", WATCH_TICKS);
                    })
                    .thenSucceed();
        });
    }

    /**
     * No lava stands within the seal's reach of the water: the lining (siltstone over siltstone, so it seals and lines
     * nothing) turns lava within its depth plus {@link AirFaceLiningFeature#SEAL_MARGIN} of a cavern to rock, so no
     * lava lights or boils the flood.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void noLavaStandsNearTheWater(GameTestHelper helper) {
        whenSampleLoaded(helper, () -> {
            ServerLevel level = TestLayers.level(helper, LAYER);
            LayerChain.Band band = TestLayers.band(level, LAYER);
            int reach = 1 + AirFaceLiningFeature.SEAL_MARGIN;
            int lava = 0;
            for (BlockPos column : allColumns()) {
                for (int y = band.minY(); y <= band.maxY(); y++) {
                    BlockPos pos = column.atY(y);
                    if (!state(level, pos).is(Blocks.LAVA)) {
                        continue;
                    }
                    lava++;
                    for (Direction side : Direction.values()) {
                        for (int step = 1; step <= reach; step++) {
                            BlockPos near = pos.relative(side, step);
                            if (inSample(near)
                                    && state(level, near).getFluidState().is(Fluids.WATER)) {
                                throw failure(
                                        helper,
                                        "lava at %s is %d blocks from the water at %s",
                                        pos.toShortString(),
                                        step,
                                        near.toShortString());
                            }
                        }
                    }
                }
            }
            LOGGER.info("[drowned-deep] {} lava in the rock of the sample, none near the water", lava);
            expect(helper, lava > 0, "the sample of layer 4 holds no lava: the check saw nothing");
            helper.succeed();
        });
    }

    /**
     * The biome tag the creatures of layer 4 key on (#921, #922) holds every zone of the layer and no other shipped
     * biome, and the layer's rock is siltstone.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void theZonesAreTheDrownedDeepBiomes(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, LAYER);
        LayerChain.Band band = TestLayers.band(level, LAYER);
        Set<String> zones = new TreeSet<>();
        for (int zone = 0; zone < Zones.count(LAYER); zone++) {
            Zones.Span span = Zones.span(band, zone);
            zones.add(Zones.of(LAYER, band.minY(), band.height(), span.low())
                    .orElseThrow()
                    .id()
                    .toString());
        }
        Set<String> tagged = new TreeSet<>();
        for (var biome : level.registryAccess().lookupOrThrow(Registries.BIOME).getTagOrEmpty(DROWNED_DEEP)) {
            Identifier id = biome.unwrapKey().orElseThrow().identifier();
            if (id.getNamespace().equals(DeepCharter.MOD_ID)) {
                tagged.add(id.toString());
            }
        }
        expect(helper, zones.size() == 4, "layer 4 has %s zones, not four", zones);
        expect(helper, tagged.equals(zones), "the drowned_deep tag holds %s, the zones are %s", tagged, zones);
        expect(
                helper,
                LayerBlocks.layerGround(LAYER) == LayerBlocks.SILTSTONE,
                "layer 4's rock is %s",
                LayerBlocks.layerGround(LAYER));
        helper.succeed();
    }

    /**
     * A bore down through a cavern's roof leaves the shaft above it dry (#2162): water never rises. The roof over the
     * sample's shallowest water in Black Water is broken from above, a block at a time with every neighbour told, as a
     * drill breaks it; the water stays where it was and the shaft holds none.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aBoreDownIntoACavernLeavesTheShaftAboveDry(GameTestHelper helper) {
        whenSampleTicking(helper, () -> {
            ServerLevel level = TestLayers.level(helper, LAYER);
            LayerChain.Band band = TestLayers.band(level, LAYER);
            Zones.Span blackWater = Zones.span(band, 2);
            @Nullable BlockPos found = cavernSurface(level, blackWater);
            if (found == null) {
                throw failure(helper, "Black Water has no water under rock in the sample");
            }
            BlockPos surface = found;
            BlockPos top = surface.above();
            BlockPos shaftTop = top.above(5);
            for (BlockPos pos = shaftTop; pos.getY() >= top.getY(); pos = pos.below()) {
                level.destroyBlock(pos, false);
            }
            helper.startSequence()
                    .thenIdle(WATCH_TICKS)
                    .thenExecute(() -> {
                        for (BlockPos pos = shaftTop; pos.getY() >= top.getY(); pos = pos.below()) {
                            expect(
                                    helper,
                                    state(level, pos).getFluidState().isEmpty(),
                                    "the shaft at %s holds %s: the water rose",
                                    pos.toShortString(),
                                    state(level, pos));
                        }
                        expect(
                                helper,
                                state(level, surface).getFluidState().isSource(),
                                "the cavern's water at %s is gone",
                                surface.toShortString());
                    })
                    .thenSucceed();
        });
    }

    /**
     * A tunnel cut sideways into a cavern's wall lets the water in at the entry's row and never above it (#2162): a
     * tunnel {@value #TUNNEL} blocks long is broken into a cavern's wall from the rock, a block at a time with every
     * neighbour told, as a drill breaks it, then a shaft {@value #TUNNEL} blocks up from its far end. The water runs
     * along the tunnel; the shaft stays dry. The pod's liner has a lava path and no water one: water's answer is the
     * cab's seal (#2163), not a lining.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aTunnelIntoACavernWallTakesWaterOnlyAtItsRow(GameTestHelper helper) {
        whenSampleTicking(helper, () -> {
            ServerLevel level = TestLayers.level(helper, LAYER);
            LayerChain.Band band = TestLayers.band(level, LAYER);
            @Nullable Tunnel found = null;
            for (int zone = 0; zone < Zones.count(LAYER) && found == null; zone++) {
                found = wallTunnel(level, Zones.span(band, zone));
            }
            if (found == null) {
                throw failure(helper, "no cavern of the sample has a wall with %s blocks of rock beside it", TUNNEL);
            }
            Tunnel tunnel = found;
            for (int k = 1; k <= TUNNEL; k++) {
                level.destroyBlock(tunnel.entry().relative(tunnel.into(), k), false);
            }
            BlockPos end = tunnel.entry().relative(tunnel.into(), TUNNEL);
            for (int up = 1; up <= TUNNEL; up++) {
                level.destroyBlock(end.above(up), false);
            }
            helper.startSequence()
                    .thenIdle(WATCH_TICKS)
                    .thenExecute(() -> {
                        BlockPos first = tunnel.entry().relative(tunnel.into());
                        expect(
                                helper,
                                state(level, first).getFluidState().getType().isSame(Fluids.WATER),
                                "the tunnel's first cell %s holds %s: the water did not come in",
                                first.toShortString(),
                                state(level, first));
                        for (int up = 1; up <= TUNNEL; up++) {
                            BlockPos pos = end.above(up);
                            expect(
                                    helper,
                                    state(level, pos).getFluidState().isEmpty(),
                                    "the shaft at %s holds %s: the water rose above the tunnel's row",
                                    pos.toShortString(),
                                    state(level, pos));
                        }
                    })
                    .thenSucceed();
        });
    }

    /** Blocks a wall tunnel runs into the rock, and its shaft rises. */
    private static final int TUNNEL = 4;

    /** A cavern's water cell {@code entry} on the wall, and the side the tunnel runs into the rock from it. */
    private record Tunnel(BlockPos entry, Direction into) {}

    /**
     * The highest water source in {@code span} on the sample's middle columns with solid rock for the whole tunnel and
     * shaft: the tunnel's cells and the row over them, and the shaft's cells, its sides and its cap, so no other water
     * can reach the shaft.
     */
    private static @Nullable Tunnel wallTunnel(ServerLevel level, Zones.Span span) {
        int margin = 8;
        for (int y = span.high() - TUNNEL - 2; y >= span.low(); y--) {
            for (int x = (SAMPLE_CHUNK << 4) + margin; x < ((SAMPLE_CHUNK + SAMPLE_CHUNKS) << 4) - margin; x++) {
                for (int z = (SAMPLE_CHUNK << 4) + margin; z < ((SAMPLE_CHUNK + SAMPLE_CHUNKS) << 4) - margin; z++) {
                    BlockPos entry = new BlockPos(x, y, z);
                    if (!state(level, entry).getFluidState().isSource()) {
                        continue;
                    }
                    for (Direction into : Direction.Plane.HORIZONTAL) {
                        if (solidFor(level, entry, into)) {
                            return new Tunnel(entry, into);
                        }
                    }
                }
            }
        }
        return null;
    }

    private static boolean solidFor(ServerLevel level, BlockPos entry, Direction into) {
        for (int k = 1; k <= TUNNEL; k++) {
            BlockPos cell = entry.relative(into, k);
            if (!rock(level, cell) || !rock(level, cell.above()) || lavaBeside(level, cell)) {
                return false;
            }
        }
        BlockPos end = entry.relative(into, TUNNEL);
        for (int up = 1; up <= TUNNEL + 1; up++) {
            BlockPos cell = end.above(up);
            if (!rock(level, cell) || lavaBeside(level, cell)) {
                return false;
            }
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if (!rock(level, cell.relative(side))) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Whether a fluid other than {@code surface} stands beside {@code pos}, which a cut there would let in. */
    private static boolean fluidBeside(ServerLevel level, BlockPos pos, BlockPos surface) {
        for (Direction side : Direction.values()) {
            BlockPos next = pos.relative(side);
            if (!next.equals(surface) && !state(level, next).getFluidState().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** Whether lava stands beside {@code pos}: a cut there would open it, which is lava's hazard, not water's. */
    private static boolean lavaBeside(ServerLevel level, BlockPos pos) {
        for (Direction side : Direction.values()) {
            if (state(level, pos.relative(side)).getFluidState().is(Fluids.LAVA)) {
                return true;
            }
        }
        return false;
    }

    /** Solid ground with no fluid: the layer's rock, or ore or a hazard the fill put in it. */
    private static boolean rock(ServerLevel level, BlockPos pos) {
        BlockState there = state(level, pos);
        return !there.isAir() && !there.canBeReplaced() && there.getFluidState().isEmpty();
    }

    /**
     * The highest water cell in {@code span} with six rows of rock over it and no other fluid beside them, on the
     * sample's middle columns.
     */
    private static @Nullable BlockPos cavernSurface(ServerLevel level, Zones.Span span) {
        int margin = 8;
        for (int y = span.high() - 6; y >= span.low(); y--) {
            for (int x = (SAMPLE_CHUNK << 4) + margin; x < ((SAMPLE_CHUNK + SAMPLE_CHUNKS) << 4) - margin; x++) {
                for (int z = (SAMPLE_CHUNK << 4) + margin; z < ((SAMPLE_CHUNK + SAMPLE_CHUNKS) << 4) - margin; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!state(level, pos).getFluidState().isSource()) {
                        continue;
                    }
                    boolean roofed = true;
                    for (int up = 1; up <= 6 && roofed; up++) {
                        BlockPos cell = pos.above(up);
                        roofed = state(level, cell).is(LayerBlocks.GROUND) && !fluidBeside(level, cell, pos);
                    }
                    if (roofed) {
                        return pos;
                    }
                }
            }
        }
        return null;
    }

    private static List<BlockPos> waterOf(ServerLevel level) {
        LayerChain.Band band = TestLayers.band(level, LAYER);
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos column : columns()) {
            for (int y = band.minY(); y <= band.maxY(); y++) {
                BlockPos pos = column.atY(y);
                if (state(level, pos).getFluidState().is(Fluids.WATER)) {
                    out.add(pos);
                }
            }
        }
        return out;
    }

    private static boolean inSample(BlockPos pos) {
        int low = SAMPLE_CHUNK << 4;
        int high = (SAMPLE_CHUNK + SAMPLE_CHUNKS) << 4;
        return pos.getX() >= low && pos.getX() < high && pos.getZ() >= low && pos.getZ() < high;
    }

    private static Iterable<BlockPos> columns() {
        return grid(3);
    }

    private static Iterable<BlockPos> allColumns() {
        return grid(1);
    }

    /** Every {@code step}th column each way of the sample. */
    private static Iterable<BlockPos> grid(int step) {
        List<BlockPos> out = new ArrayList<>();
        int span = SAMPLE_CHUNKS * 16;
        for (int x = 0; x < span; x += step) {
            for (int z = 0; z < span; z += step) {
                out.add(new BlockPos((SAMPLE_CHUNK << 4) + x, 0, (SAMPLE_CHUNK << 4) + z));
            }
        }
        return out;
    }

    private static void whenSampleLoaded(GameTestHelper helper, Runnable body) {
        FarChunks.whenBlocksLoaded(
                helper,
                FarChunks.rect(
                        TestLayers.level(helper, LAYER),
                        SAMPLE_CHUNK - 1,
                        SAMPLE_CHUNK - 1,
                        SAMPLE_CHUNK + SAMPLE_CHUNKS,
                        SAMPLE_CHUNK + SAMPLE_CHUNKS),
                body);
    }

    /**
     * Runs {@code body} once every chunk of the sample is entity-ticking, so a fluid there gets its ticks: a test that
     * watches water move, or not, waits for this, not for the blocks alone.
     */
    private static void whenSampleTicking(GameTestHelper helper, Runnable body) {
        ServerLevel level = TestLayers.level(helper, LAYER);
        int y = TestLayers.band(level, LAYER).minY() + 128;
        List<BlockPos> centres = new ArrayList<>();
        for (int cx = SAMPLE_CHUNK; cx < SAMPLE_CHUNK + SAMPLE_CHUNKS; cx++) {
            for (int cz = SAMPLE_CHUNK; cz < SAMPLE_CHUNK + SAMPLE_CHUNKS; cz++) {
                centres.add(new BlockPos((cx << 4) + 8, y, (cz << 4) + 8));
            }
        }
        FarChunks.awaitAllEntityTicking(helper, level, centres, body);
    }

    private static BlockState state(ServerLevel level, BlockPos pos) {
        // sync-load: every caller waited with whenSampleLoaded or whenSampleTicking
        return level.getChunk(pos).getBlockState(pos);
    }
}
