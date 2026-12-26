package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.TestLevels;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Layers 4 and 5 are the same whichever chunk of a pair generates first (ADR 0088, #2162, #2563): layer 4's fill reads
 * a neighbour's cells across the chunk side, and that neighbour may or may not have flooded yet; a geode of layer 5 is
 * drawn by every chunk it reaches. {@code campaign_full} and {@code campaign_sample} generate the same blocks down to
 * Y -1312 ({@link StrataPrefillTest}), so each pair is loaded
 * west chunk first in one and east chunk first in the other, and every block of the two layers in both chunks is
 * compared.
 * Run red: a fill that took a neighbour's water for "no way out" placed lava, or not, by the order.
 */
public class DrownedDeepOrderTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(DrownedDeepOrderTest.class);
    private static final String FULL = "campaign_full";
    private static final String SAMPLE = "campaign_sample";
    private static final int PAIRS = 16;
    /** The west chunk of each pair; the east one is beside it. */
    private static final List<ChunkPos> WEST = pairs();

    @GameTest(environment = CampaignEnvironments.SYNC_CHUNK_LOAD, maxTicks = 2400)
    public void layersFourAndFiveAreTheSameWhicheverChunkOfAPairGeneratesFirst(GameTestHelper helper) {
        ServerLevel full = TestLevels.deepcharter(helper.getLevel().getServer(), FULL);
        ServerLevel sample = TestLevels.deepcharter(helper.getLevel().getServer(), SAMPLE);
        List<String> differ = new ArrayList<>();
        int compared = 0;
        for (ChunkPos west : WEST) {
            ChunkPos east = new ChunkPos(west.x() + 1, west.z());
            // sync-load: the order of these loads is what the test varies, so each runs here, one after the other,
            // in the sync-chunk-load batch the test has to itself
            LevelChunk westFirst = full.getChunk(west.x(), west.z());
            // sync-load: the second of the pair in the west-first world
            LevelChunk eastSecond = full.getChunk(east.x(), east.z());
            // sync-load: the east-first world, its first load
            LevelChunk eastFirst = sample.getChunk(east.x(), east.z());
            // sync-load: the second of the pair in the east-first world
            LevelChunk westSecond = sample.getChunk(west.x(), west.z());
            compared += compare(westFirst, westSecond, differ) + compare(eastSecond, eastFirst, differ);
        }
        LOGGER.info("[drowned-order] {} blocks compared in {} pairs, {} differ", compared, WEST.size(), differ.size());
        expect(
                helper,
                differ.isEmpty(),
                "%s blocks of layers 4 and 5 depend on which chunk generated first, the first: %s",
                differ.size(),
                differ.subList(0, Math.min(8, differ.size())));
        helper.succeed();
    }

    /** A row of pairs along x, three chunks apart, far from every other test and never loaded before. */
    private static List<ChunkPos> pairs() {
        List<ChunkPos> pairs = new ArrayList<>();
        for (int i = 0; i < PAIRS; i++) {
            pairs.add(new ChunkPos(1_000_700 + 3 * i, 1_000_700));
        }
        return pairs;
    }

    /** Compares every block of layers 4 and 5 in two copies of one chunk; adds each that differs to {@code differ}. */
    private static int compare(LevelChunk one, LevelChunk other, List<String> differ) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int count = 0;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = CampaignBands.LAYER_5.minY(); y <= CampaignBands.LAYER_4.maxY(); y++) {
                    at.set(one.getPos().getBlockX(x), y, one.getPos().getBlockZ(z));
                    count++;
                    if (one.getBlockState(at) != other.getBlockState(at)) {
                        differ.add(at.toShortString() + " " + one.getBlockState(at) + " / " + other.getBlockState(at));
                    }
                }
            }
        }
        return count;
    }
}
