package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.PlainLightMap;
import io.github.pkeppeler.deepcharter.test.support.TestLevels;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.LightChunk;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@code SharedSectionMap} gives the same light as vanilla's map, byte for byte (#1175, ADR 0308). Two light engines of
 * the game light the same patch of the whole campaign world, surface to the last layer, one with each map. After every
 * step the published light of every section is compared: each column as it is lit, glowing blocks taken away and put
 * back, a light set in the dark, and a column, then the whole patch, unloaded and loaded again from the light it saved.
 */
public class SharedSectionMapLightTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(SharedSectionMapLightTest.class);
    /** The low corner of the patch and its side, in chunks. Far from every other test. */
    private static final int CORNER = 1_002_000;

    private static final int SIDE = 4;
    /** Glowing blocks of each kind taken away and put back in each layer, one at a time. */
    private static final int LIGHTS_A_KIND = 4;

    @GameTest(environment = CampaignEnvironments.SYNC_CHUNK_LOAD, maxTicks = 2400)
    public void aGeneratedPatchIsLitTheSameWithEitherMap(GameTestHelper helper) {
        ServerLevel level = TestLevels.deepcharter(helper.getLevel().getServer(), "campaign_full");
        Map<ChunkPos, LevelChunk> chunks = new HashMap<>();
        List<ChunkPos> order = new ArrayList<>();
        for (int x = 0; x < SIDE; x++) {
            for (int z = 0; z < SIDE; z++) {
                ChunkPos pos = new ChunkPos(CORNER + x, CORNER + z);
                // sync-load: the patch is generated here, in the sync-chunk-load batch, and read on this same tick
                chunks.put(pos, level.getChunk(pos.x(), pos.z()));
                order.add(pos);
            }
        }
        Pair pair = new Pair(helper, level, chunks);
        for (ChunkPos pos : order) {
            pair.light(pos);
            pair.compare("lit " + pos);
        }
        expect(helper, pair.sections > 0, "no section held light: the comparison saw nothing");

        Map<Glow, List<BlockPos>> glows = glows(level, chunks.values());
        LOGGER.info("[same-light] {} sections with light, glowing blocks taken {}", pair.sections, glows);
        expect(
                helper,
                glows.containsKey(new Glow(5, LayerBlocks.LATTICE_CRYSTAL)),
                "layer 5's crystal does not glow in this patch, only %s: choose another",
                glows.keySet());
        for (List<BlockPos> lights : glows.values()) {
            for (BlockPos at : lights) {
                BlockState was = pair.swap(at, Blocks.AIR.defaultBlockState());
                pair.compare("the light at " + at + " taken away");
                pair.swap(at, was);
                pair.compare("the light at " + at + " put back");
                BlockPos bright = at.above(3);
                BlockState there = pair.swap(bright, Blocks.GLOWSTONE.defaultBlockState());
                pair.compare("a light set at " + bright);
                pair.swap(bright, there);
                pair.compare("the light at " + bright + " taken away");
            }
        }

        pair.reload(List.of(order.get(SIDE + 1)));
        int before = pair.sections;
        // One column's neighbours keep its sections alive, so only the whole patch going away empties the maps.
        expect(helper, pair.reload(order) == 0, "light was left after the whole patch was unloaded");
        expect(helper, pair.sections == before, "%s sections came back lit, of %s", pair.sections, before);
        expect(helper, PlainLightMap.copies() > order.size(), "the second engine did not run on vanilla's map");
        helper.succeed();
    }

    /** A block that gives light, in a layer: 0 is the surface. */
    private record Glow(int layer, Block block) {}

    /** Blocks that give light, a few of each kind in each layer. */
    private static Map<Glow, List<BlockPos>> glows(ServerLevel level, Iterable<LevelChunk> chunks) {
        Map<Glow, List<BlockPos>> glows = new LinkedHashMap<>();
        for (LevelChunk chunk : chunks) {
            chunk.findBlockLightSources((at, state) -> {
                int layer = LayerChain.bandAt(level, at.getY())
                        .map(LayerChain.Band::layer)
                        .orElse(0);
                List<BlockPos> lights =
                        glows.computeIfAbsent(new Glow(layer, state.getBlock()), key -> new ArrayList<>());
                if (lights.size() < LIGHTS_A_KIND) {
                    lights.add(at.immutable());
                }
            });
        }
        return glows;
    }

    /** The two engines over one patch, given the same calls. */
    private static final class Pair {
        private final GameTestHelper helper;
        private final Map<ChunkPos, LevelChunk> chunks;
        private final LevelLightEngine ours;
        private final LevelLightEngine vanillas;
        private int sections;

        Pair(GameTestHelper helper, ServerLevel level, Map<ChunkPos, LevelChunk> chunks) {
            this.helper = helper;
            this.chunks = chunks;
            LightChunkGetter patch = new LightChunkGetter() {
                @Override
                public @Nullable LightChunk getChunkForLighting(int x, int z) {
                    return chunks.get(new ChunkPos(x, z));
                }

                @Override
                public BlockGetter getLevel() {
                    return level;
                }
            };
            ours = new LevelLightEngine(patch, true, true);
            vanillas = PlainLightMap.with(() -> new LevelLightEngine(patch, true, true));
        }

        private List<LevelLightEngine> both() {
            return List.of(ours, vanillas);
        }

        private LevelChunk chunk(ChunkPos pos) {
            LevelChunk chunk = chunks.get(pos);
            if (chunk == null) {
                throw failure(helper, "%s is outside the patch", pos);
            }
            return chunk;
        }

        private void run() {
            for (LevelLightEngine engine : both()) {
                while (engine.hasLightWork()) {
                    engine.runLightUpdates();
                }
            }
        }

        private void sections(ChunkPos pos, boolean gone) {
            LevelChunk chunk = chunk(pos);
            for (LevelLightEngine engine : both()) {
                for (int i = 0; i < chunk.getSectionsCount(); i++) {
                    engine.updateSectionStatus(
                            SectionPos.of(pos, chunk.getSectionYFromSectionIndex(i)),
                            gone || chunk.getSection(i).hasOnlyAir());
                }
            }
        }

        /** As the server lights a new chunk. */
        void light(ChunkPos pos) {
            sections(pos, false);
            for (LevelLightEngine engine : both()) {
                engine.setLightEnabled(pos, true);
                engine.propagateLightSources(pos);
            }
            run();
        }

        /** Sets a block behind the level's back, so nothing else hears of it, and says what stood there. */
        BlockState swap(BlockPos at, BlockState state) {
            LevelChunk chunk = chunk(ChunkPos.containing(at));
            LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(at.getY()));
            BlockState was = section.setBlockState(at.getX() & 15, at.getY() & 15, at.getZ() & 15, state);
            for (LevelLightEngine engine : both()) {
                engine.checkBlock(at);
            }
            run();
            return was;
        }

        /** As the server drops chunks and later loads them with their light. Says how many sections stayed between. */
        int reload(List<ChunkPos> away) {
            Map<LevelLightEngine, Map<SectionPos, Map<LightLayer, byte[]>>> saved = new HashMap<>();
            for (LevelLightEngine engine : both()) {
                Map<SectionPos, Map<LightLayer, byte[]>> light = new HashMap<>();
                for (ChunkPos pos : away) {
                    for (int y = engine.getMinLightSection(); y < engine.getMaxLightSection(); y++) {
                        SectionPos at = SectionPos.of(pos, y);
                        for (LightLayer layer : LightLayer.values()) {
                            byte[] held = light(engine, layer, at);
                            if (held != null) {
                                light.computeIfAbsent(at, key -> new HashMap<>())
                                        .put(layer, held);
                            }
                        }
                    }
                }
                saved.put(engine, light);
            }
            for (ChunkPos pos : away) {
                for (LevelLightEngine engine : both()) {
                    engine.retainData(pos, false);
                    engine.setLightEnabled(pos, false);
                }
                sections(pos, true);
            }
            run();
            compare(away + " unloaded");
            int left = sections;
            for (LevelLightEngine engine : both()) {
                away.forEach(pos -> engine.retainData(pos, true));
                saved.getOrDefault(engine, Map.of())
                        .forEach((at, layers) -> layers.forEach(
                                (layer, light) -> engine.queueSectionData(layer, at, new DataLayer(light))));
            }
            for (ChunkPos pos : away) {
                sections(pos, false);
                for (LevelLightEngine engine : both()) {
                    engine.setLightEnabled(pos, true);
                    engine.retainData(pos, false);
                }
            }
            run();
            compare(away + " loaded again");
            return left;
        }

        private static byte @Nullable [] light(LevelLightEngine engine, LightLayer layer, SectionPos at) {
            // light-wait-ok: this test runs its two engines itself, on this thread, until they have no work left
            DataLayer light = engine.getLayerListener(layer).getDataLayerData(at);
            return light == null ? null : light.copy().getData().clone();
        }

        /** Every section of the patch and of the chunks round it, which light reaches too. */
        void compare(String when) {
            sections = 0;
            for (int x = CORNER - 1; x <= CORNER + SIDE; x++) {
                for (int z = CORNER - 1; z <= CORNER + SIDE; z++) {
                    for (int y = ours.getMinLightSection(); y < ours.getMaxLightSection(); y++) {
                        SectionPos at = SectionPos.of(x, y, z);
                        for (LightLayer layer : LightLayer.values()) {
                            byte[] mine = light(ours, layer, at);
                            if (!Arrays.equals(mine, light(vanillas, layer, at))) {
                                throw failure(helper, "%s: the %s light of section %s differs", when, layer, at);
                            }
                            sections += mine == null ? 0 : 1;
                        }
                    }
                }
            }
        }
    }
}
