package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyBlocks;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.ColonyTuning;
import io.github.pkeppeler.deepcharter.colony.Conduit;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.gen.CrateCaveClearance;
import io.github.pkeppeler.deepcharter.layer.gen.CrateCaveFeature;
import io.github.pkeppeler.deepcharter.ore.FindClearance;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Server GameTests for #1899: a crate cave never touches the Conduit's casing or its wall. The casing is set on a
 * chunk's load, after the cave was carved, so the load fills the part of a crate cave within
 * {@link FindClearance#BLOCKS} of the casing with the layer's rock, and leaves every other hollow alone.
 */
public class ConduitCrateCaveTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";

    /** A row of layer 1 the Conduit case carves in: rock, far from the band's crust and the colony's buildings. */
    private static final int CONDUIT_ROW = CampaignBands.LAYER_1.minY() + 60;

    /** The low corner of the chunk the clearance case builds in: claimed in layer 1 for this test alone. */
    private static final int SITE = 212992;

    /** The lowest row of the clearance case's hollows, in layer 1. */
    private static final int SITE_ROW = CampaignBands.LAYER_1.minY() + 40;

    /** How many rows over {@link #SITE_ROW} the clearance case fills with rock and builds its hollows in. */
    private static final int SITE_ROWS = 62;

    /** The middle column of the casing the clearance case clears round: the middle of its chunk. */
    private static final int MIDDLE = SITE + 8;

    /** The largest cave the feature carves, in layer 1. */
    private static final CrateCaveFeature.Cave LARGEST = new CrateCaveFeature.Cave(
            1, 0, 0, 2, 3, 1.0F, 1, CrateCaveFeature.MAX_HALF_WIDTH, CrateCaveFeature.MAX_HALF_HEIGHT);

    /**
     * The largest cave the feature can carve, carved by its own code as near the real Conduit's column as it moves a
     * cave in its chunk, is filled where it lies in the casing or its ring when the chunks load: the casing is whole,
     * the ring is the layer's rock, and the cave beyond the ring is as it was. Mutation run: no clearance call in
     * {@code Conduit.place} (the ring keeps the cave's air).
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void theLargestCaveByTheConduitIsFilledInItsRing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ColonySite.Placed colony = Colony.placed(level.getServer())
                .orElseThrow(() -> failure(helper, "the colony was not built when the server started"));
        BlockPos centre = TestColony.anchor(colony, ColonyAnchor.CONDUIT).atY(CONDUIT_ROW);
        FarChunks.whenBlocksLoaded(
                helper,
                FarChunks.overBlocks(
                        level, centre.getX() - 16, centre.getZ() - 16, centre.getX() + 16, centre.getZ() + 16),
                () -> {
                    Map<BlockPos, BlockState> was = new LinkedHashMap<>();
                    try {
                        checkAtTheConduit(helper, level, colony, centre, was);
                    } finally {
                        was.forEach((pos, state) -> level.setBlock(pos, state, Block.UPDATE_CLIENTS));
                    }
                    helper.succeed();
                });
    }

    private static void checkAtTheConduit(
            GameTestHelper helper,
            ServerLevel level,
            ColonySite.Placed colony,
            BlockPos centre,
            Map<BlockPos, BlockState> was) {
        int radius = ColonyTuning.DEFAULT.conduitRadius();
        int ring = radius + FindClearance.BLOCKS;
        ChunkPos home = ChunkPos.containing(centre);
        int halfHeight = CrateCaveFeature.MAX_HALF_HEIGHT;
        // Rock all through the cave's rows of the casing's chunk, so the feature has room for its largest cave.
        for (int x = home.getMinBlockX(); x <= home.getMaxBlockX(); x++) {
            for (int z = home.getMinBlockZ(); z <= home.getMaxBlockZ(); z++) {
                for (int y = CONDUIT_ROW - halfHeight - 1; y <= CONDUIT_ROW + halfHeight + 1; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    was.putIfAbsent(pos, level.getBlockState(pos));
                    level.setBlock(pos, rock(helper, level, y), Block.UPDATE_CLIENTS);
                }
            }
        }
        carveLargest(helper, loaded(helper, level, home.x(), home.z()), centre);
        Map<BlockPos, BlockState> carved = hollow(level, home, CONDUIT_ROW - halfHeight, CONDUIT_ROW + halfHeight);
        // The load: Conduit.place on every chunk the ring reaches, as a chunk's load runs it.
        for (int chunkX = (centre.getX() - ring) >> 4; chunkX <= (centre.getX() + ring) >> 4; chunkX++) {
            for (int chunkZ = (centre.getZ() - ring) >> 4; chunkZ <= (centre.getZ() + ring) >> 4; chunkZ++) {
                Conduit.place(level, loaded(helper, level, chunkX, chunkZ), colony, LayerChain.SURFACE);
            }
        }
        List<String> faults = new ArrayList<>();
        int inRing = 0;
        for (Map.Entry<BlockPos, BlockState> cell : carved.entrySet()) {
            BlockPos pos = cell.getKey();
            int dx = Math.abs(pos.getX() - centre.getX());
            int dz = Math.abs(pos.getZ() - centre.getZ());
            BlockState state = level.getBlockState(pos);
            BlockState want;
            if (dx <= radius && dz <= radius) {
                want = ColonyBlocks.CONDUIT.defaultBlockState();
            } else if (dx <= ring && dz <= ring) {
                want = rock(helper, level, pos.getY());
            } else {
                want = cell.getValue();
            }
            inRing += dx <= ring && dz <= ring ? 1 : 0;
            if (state != want) {
                faults.add(pos + " is " + state + ", not " + want);
            }
        }
        if (inRing == 0) {
            throw failure(
                    helper, "the cave carved by the Conduit at %s reaches neither its casing nor its ring", centre);
        }
        expectNone(helper, faults, "by the Conduit, after the load,");
    }

    /**
     * The clearance fills only crate caves, and only their part in the casing or its ring, round a casing in the
     * middle of a chunk built for it:
     *
     * <ul>
     *   <li>the largest cave the feature carves, on the casing's axis, is filled in the ring and keeps its cells
     *       beyond;
     *   <li>a small cave beside the casing is filled in the ring and keeps its cells and its crate beyond;
     *   <li>left alone: a hollow with no crate; a tunnel with a crate that reaches its chunk's side; one that stops
     *       inside the {@link CrateCaveFeature#EDGE} blocks a cave keeps from that side; one wider than the largest
     *       cave; a bore taller than it, with a crate at its foot and its top; a cave a pilot opened onto a shaft.
     * </ul>
     *
     * <p>Mutations run, each failing it: the crate rule off (the hollow with no crate is filled); the chunk-side rule
     * off (the tunnel to the side); the chunk-side rule on the outermost cell only (the tunnel that stops short of the
     * side); the width rule off (the wide tunnel); the height rule off (the bore and the opened cave); a search that
     * meets a cell an earlier search judged skips it instead of stopping (the bore's top, which its first search did
     * not reach, is filled); the whole cave filled, not its part in the ring (the beside cave's crate); the ring one
     * block narrower (both caves keep a ring cell).
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void theClearanceFillsOnlyCrateCavesInTheRing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        FarChunks.whenBlocksLoaded(helper, FarChunks.overBlocks(level, SITE, SITE, SITE + 15, SITE + 15), () -> {
            checkTheClearance(helper, level);
            helper.succeed();
        });
    }

    private static void checkTheClearance(GameTestHelper helper, ServerLevel level) {
        int radius = ColonyTuning.DEFAULT.conduitRadius();
        int ring = radius + FindClearance.BLOCKS;
        ChunkPos site = ChunkPos.containing(new BlockPos(SITE, SITE_ROW, SITE));
        for (int x = SITE; x <= SITE + 15; x++) {
            for (int z = SITE; z <= SITE + 15; z++) {
                for (int y = SITE_ROW - 1; y <= SITE_ROW + SITE_ROWS; y++) {
                    level.setBlock(new BlockPos(x, y, z), rock(helper, level, y), Block.UPDATE_CLIENTS);
                }
            }
        }
        LevelChunk chunk = loaded(helper, level, site.x(), site.z());
        int edge = MIDDLE - ring;
        carveLargest(helper, chunk, new BlockPos(MIDDLE, SITE_ROW + 4, MIDDLE));
        // Beside: one cell of its width in the ring, two beyond it, with its crate on the far one.
        BlockPos beside = new BlockPos(edge - 1, SITE_ROW + 12, MIDDLE);
        box(level, beside, 1, 0);
        BlockPos besideCrate = beside.west();
        crate(level, besideCrate);
        // No crate: a cave's size and shape, partly in the ring.
        box(level, new BlockPos(edge, SITE_ROW + 18, MIDDLE), 1, 0);
        // To the chunk's side: a short tunnel from the ring's outer row to the chunk's west side, a crate in it.
        int sideRow = SITE_ROW + 23;
        for (int x = SITE; x <= edge; x++) {
            air(level, new BlockPos(x, sideRow, MIDDLE));
        }
        crate(level, new BlockPos(SITE + 3, sideRow, MIDDLE));
        // Near the side: the same tunnel beside it, stopping where a cave's air may not reach, its last cell
        // EDGE - 1 blocks from the chunk's west side, so a rule that checks only the outermost cell would fill it.
        int nearSideZ = MIDDLE + 2;
        for (int x = SITE + CrateCaveFeature.EDGE - 1; x <= edge; x++) {
            air(level, new BlockPos(x, sideRow, nearSideZ));
        }
        crate(level, new BlockPos(SITE + CrateCaveFeature.EDGE, sideRow, nearSideZ));
        // Too wide: a tunnel along the ring's outer row, one cell longer than the widest cave, off the chunk's sides.
        int wideRow = SITE_ROW + 28;
        for (int z = SITE + 3; z <= SITE + 3 + 2 * (CrateCaveFeature.MAX_HALF_WIDTH + 1) + 1; z++) {
            air(level, new BlockPos(edge, wideRow, z));
        }
        crate(level, new BlockPos(edge, wideRow, MIDDLE));
        // Too tall: a bore in the ring's outer row, with a crate at its foot and its top.
        int boreFoot = SITE_ROW + 33;
        int boreTop = boreFoot + 11;
        for (int y = boreFoot; y <= boreTop; y++) {
            air(level, new BlockPos(edge, y, MIDDLE));
        }
        crate(level, new BlockPos(edge, boreFoot, MIDDLE));
        crate(level, new BlockPos(edge, boreTop, MIDDLE));
        // Opened: a small cave partly in the ring, with a crate, and a pilot's shaft rising from its roof.
        BlockPos opened = new BlockPos(edge, SITE_ROW + 50, MIDDLE);
        box(level, opened, 1, 1);
        crate(level, opened.below());
        for (int y = opened.getY() + 2; y <= opened.getY() + 9; y++) {
            air(level, new BlockPos(opened.getX() - 1, y, opened.getZ()));
        }
        Map<BlockPos, BlockState> before = hollow(level, site, SITE_ROW, SITE_ROW + SITE_ROWS - 1);
        CrateCaveClearance.clear(
                level,
                chunk,
                new BlockPos(MIDDLE - radius, SITE_ROW - 1, MIDDLE - radius),
                new BlockPos(MIDDLE + radius, SITE_ROW + SITE_ROWS, MIDDLE + radius));
        // The two caves lie at and below the beside cave's row; every hollow above them is no cave.
        List<String> faults = new ArrayList<>();
        for (Map.Entry<BlockPos, BlockState> cell : before.entrySet()) {
            BlockPos pos = cell.getKey();
            boolean inRing = Math.abs(pos.getX() - MIDDLE) <= ring && Math.abs(pos.getZ() - MIDDLE) <= ring;
            BlockState want = inRing && pos.getY() <= beside.getY() ? rock(helper, level, pos.getY()) : cell.getValue();
            if (level.getBlockState(pos) != want) {
                faults.add(pos + " is " + level.getBlockState(pos) + ", not " + want);
            }
        }
        if (!level.getBlockState(besideCrate).is(LayerBlocks.CAVE_CRATE)) {
            faults.add("the beside cave's crate beyond the ring is " + level.getBlockState(besideCrate));
        }
        expectNone(helper, faults, "in the built chunk, after the clearance,");
    }

    /**
     * Carves the largest cave {@link CrateCaveFeature} makes round {@code at} with its own code: a random whose two
     * width draws both add their block.
     */
    private static void carveLargest(GameTestHelper helper, LevelChunk chunk, BlockPos at) {
        long seed = 0;
        while (!widest(seed)) {
            seed++;
        }
        LayerChain.Band band = LayerChain.layerAt(chunk.getLevel(), at.getY())
                .orElseThrow(() -> failure(helper, "row %s is in no layer", at.getY()));
        if (!CrateCaveFeature.carve(chunk, RandomSource.create(seed), at, LARGEST, band, List.of())) {
            throw failure(helper, "the feature would not carve its largest cave at %s", at);
        }
    }

    /** Whether a random of {@code seed} gives both of a cave's width draws their extra block. */
    private static boolean widest(long seed) {
        RandomSource random = RandomSource.create(seed);
        int alongX = random.nextInt(2);
        int alongZ = random.nextInt(2);
        return alongX == 1 && alongZ == 1;
    }

    /** Every cell of {@code chunk} from row {@code fromY} to {@code toY} that is air or a cave crate, as it is now. */
    private static Map<BlockPos, BlockState> hollow(ServerLevel level, ChunkPos chunk, int fromY, int toY) {
        Map<BlockPos, BlockState> cells = new LinkedHashMap<>();
        for (int x = chunk.getMinBlockX(); x <= chunk.getMaxBlockX(); x++) {
            for (int z = chunk.getMinBlockZ(); z <= chunk.getMaxBlockZ(); z++) {
                for (int y = fromY; y <= toY; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir() || state.is(LayerBlocks.CAVE_CRATE)) {
                        cells.put(pos, state);
                    }
                }
            }
        }
        return cells;
    }

    /** A box of air {@code halfWidth} out from {@code at} along x and z and {@code halfHeight} along y. */
    private static void box(ServerLevel level, BlockPos at, int halfWidth, int halfHeight) {
        for (BlockPos pos : BlockPos.betweenClosed(
                at.offset(-halfWidth, -halfHeight, -halfWidth), at.offset(halfWidth, halfHeight, halfWidth))) {
            air(level, pos);
        }
    }

    private static void air(ServerLevel level, BlockPos pos) {
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    private static void crate(ServerLevel level, BlockPos pos) {
        level.setBlock(pos, LayerBlocks.CAVE_CRATE.in(1, Direction.NORTH), Block.UPDATE_CLIENTS);
    }

    private static BlockState rock(GameTestHelper helper, ServerLevel level, int y) {
        return LayerBlocks.layerGroundOf(level, y)
                .orElseThrow(() -> failure(helper, "row %s is in no layer", y))
                .defaultBlockState();
    }

    private static LevelChunk loaded(GameTestHelper helper, ServerLevel level, int chunkX, int chunkZ) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
        if (chunk == null) {
            throw failure(helper, "chunk %s, %s is not loaded", chunkX, chunkZ);
        }
        return chunk;
    }

    private static void expectNone(GameTestHelper helper, List<String> faults, String where) {
        if (!faults.isEmpty()) {
            throw failure(
                    helper,
                    "%s %d cells are wrong, first %s",
                    where,
                    faults.size(),
                    faults.subList(0, Math.min(4, faults.size())));
        }
    }
}
