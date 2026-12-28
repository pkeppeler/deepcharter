package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.gen.ChunkWrites;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LevelLightEngine;

/**
 * {@link ChunkWrites} leaves a chunk as {@code ProtoChunk.setBlockState} does (#2563), at each edge of its guard: the
 * rows round each heightmap's top, a chunk with no heightmap yet, and one that already keeps light. The chunks are
 * built by hand and belong to no level's chunk map.
 */
public class ChunkWritesTest {
    private static final int CHUNK = 1_000_300;
    private static final BlockState ROCK = LayerBlocks.HORNFELS.defaultBlockState();
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final List<BlockState> WRITTEN = List.of(
            AIR,
            ROCK,
            Blocks.LAVA.defaultBlockState(),
            Blocks.WATER.defaultBlockState(),
            LayerBlocks.LATTICE_CRYSTAL.defaultBlockState());

    /** A write in the row a heightmap points at, the one under it and the one over it, in every column. */
    @GameTest
    public void aWriteRoundAHeightmapsTopIsVanillas(GameTestHelper helper) {
        for (Heightmap.Types type : ChunkStatus.TERRAIN.heightmapsAfter()) {
            for (int over = -1; over <= 1; over++) {
                for (BlockState state : WRITTEN) {
                    ProtoChunk fast = primed(helper);
                    ProtoChunk slow = primed(helper);
                    ChunkWrites writes = new ChunkWrites(fast);
                    for (int x = 0; x < 16; x++) {
                        for (int z = 0; z < 16; z++) {
                            int y = slow.getHeight(type, x, z) + over;
                            writes.set(x, y, z, state);
                            slow.setBlockState(at(slow, x, y, z), state, Block.UPDATE_CLIENTS);
                        }
                    }
                    expectSame(helper, fast, slow, state + " at " + type + " " + over);
                }
            }
        }
        helper.succeed();
    }

    /** A column opened from its top down: each write lowers the heightmap the next one is judged by. */
    @GameTest
    public void aColumnOpenedFromItsTopDownIsVanillas(GameTestHelper helper) {
        ProtoChunk fast = primed(helper);
        ProtoChunk slow = primed(helper);
        ChunkWrites writes = new ChunkWrites(fast);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int top = slow.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z);
                for (int y = top; y > top - 6; y--) {
                    writes.set(x, y, z, AIR);
                    slow.setBlockState(at(slow, x, y, z), AIR, Block.UPDATE_CLIENTS);
                }
            }
        }
        expectSame(helper, fast, slow, "opened from the top");
        helper.succeed();
    }

    /** To read a heightmap that a chunk has not got yet makes it: vanilla's write does that, not the guard. */
    @GameTest
    public void aChunkWithNoHeightmapIsLeftToVanilla(GameTestHelper helper) {
        ProtoChunk fast = unprimed(helper);
        ProtoChunk slow = unprimed(helper);
        ChunkWrites writes = new ChunkWrites(fast);
        for (Heightmap.Types type : ChunkStatus.TERRAIN.heightmapsAfter()) {
            expect(helper, !fast.hasPrimedHeightmap(type), "%s was made before any write", type);
        }
        int y = fast.getMinY() + 2; // level-height: a hand-built chunk of the test level, no layer
        writes.set(3, y, 5, AIR);
        slow.setBlockState(at(slow, 3, y, 5), AIR, Block.UPDATE_CLIENTS);
        for (Heightmap.Types type : ChunkStatus.TERRAIN.heightmapsAfter()) {
            expect(helper, fast.hasPrimedHeightmap(type), "the first write did not make %s, as vanilla's does", type);
        }
        expectSame(helper, fast, slow, "no heightmap");
        helper.succeed();
    }

    /** Under a roof of glass the sky's light reaches below every heightmap, so a lit chunk's write there moves it. */
    @GameTest
    public void aLitChunkKeepsItsLight(GameTestHelper helper) {
        ProtoChunk fast = lit(helper);
        ProtoChunk slow = lit(helper);
        ChunkWrites writes = new ChunkWrites(fast);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int y = top(fast, x, z);
                int before = slow.getSkyLightSources().getLowestSourceY(x, z);
                writes.set(x, y, z, AIR);
                slow.setBlockState(at(slow, x, y, z), AIR, Block.UPDATE_CLIENTS);
                int vanilla = slow.getSkyLightSources().getLowestSourceY(x, z);
                expect(helper, vanilla < before, "the write at %s moved no light: the case tests nothing", y);
                int ours = fast.getSkyLightSources().getLowestSourceY(x, z);
                expect(helper, ours == vanilla, "column %s %s is lit down to %s, vanilla's to %s", x, z, ours, vanilla);
            }
        }
        expectSame(helper, fast, slow, "lit");
        helper.succeed();
    }

    /** A live chunk is written vanilla's way, which marks it to be saved. */
    @GameTest
    public void aLiveChunkIsMarkedToBeSaved(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        LevelChunk live = new LevelChunk(level, new ChunkPos(CHUNK, CHUNK));
        int y = live.getMinY() + 2; // level-height: a hand-built chunk of the test level, no layer
        live.setBlockState(at(live, 3, y + 20, 5), ROCK, Block.UPDATE_CLIENTS);
        live.tryMarkSaved();
        expect(helper, !live.isUnsaved(), "the chunk still waits to be saved, so the case tests nothing");
        new ChunkWrites(live).set(3, y, 5, ROCK);
        expect(helper, live.getBlockState(at(live, 3, y, 5)) == ROCK, "the write did not reach the chunk");
        expect(helper, live.isUnsaved(), "a write into a live chunk was not marked to be saved");
        helper.succeed();
    }

    private static void expectSame(GameTestHelper helper, ProtoChunk fast, ProtoChunk slow, String what) {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int minY = fast.getMinY(); // level-height: a hand-built chunk of the test level, no layer
                for (int y = minY; y < minY + 60; y++) {
                    BlockState ours = fast.getBlockState(at(fast, x, y, z));
                    BlockState vanilla = slow.getBlockState(at(slow, x, y, z));
                    expect(helper, ours == vanilla, "%s: %s at %s %s %s, vanilla's %s", what, ours, x, y, z, vanilla);
                }
                for (Heightmap.Types type : fast.getPersistedStatus().heightmapsAfter()) {
                    int ours = fast.getHeight(type, x, z);
                    int vanilla = slow.getHeight(type, x, z);
                    expect(
                            helper,
                            ours == vanilla,
                            "%s: %s %s at %s %s, vanilla's %s",
                            what,
                            type,
                            ours,
                            x,
                            z,
                            vanilla);
                }
            }
        }
        for (int i = 0; i < fast.getSectionsCount(); i++) {
            LevelChunkSection ours = fast.getSection(i);
            LevelChunkSection vanilla = slow.getSection(i);
            expect(
                    helper,
                    ours.hasOnlyAir() == vanilla.hasOnlyAir()
                            && ours.isRandomlyTickingBlocks() == vanilla.isRandomlyTickingBlocks()
                            && ours.isRandomlyTickingFluids() == vanilla.isRandomlyTickingFluids(),
                    "%s: the counts of section %s differ",
                    what,
                    i);
        }
    }

    /** The highest rock of a column, another in each of its neighbours, and not the same with x and z changed about. */
    private static int top(ChunkAccess chunk, int x, int z) {
        return chunk.getMinY() + 20 + (3 * x + 5 * z) % 11 + x / 2; // level-height: a hand-built chunk, no layer
    }

    /** Rock with a cap of {@code cap} on some columns, before the chunk keeps a heightmap. */
    private static ProtoChunk built(GameTestHelper helper, BlockState cap, int every) {
        ServerLevel level = helper.getLevel();
        ProtoChunk chunk = new ProtoChunk(
                new ChunkPos(CHUNK, CHUNK), UpgradeData.EMPTY, level, level.palettedContainerFactory(), null);
        chunk.setPersistedStatus(ChunkStatus.BIOMES);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int top = top(chunk, x, z);
                int capped = (x + 2 * z) % every == 0 ? top + 4 : top;
                for (int y = chunk.getMinY(); y <= capped; y++) { // level-height: a hand-built chunk, no layer
                    chunk.setBlockState(at(chunk, x, y, z), y <= top ? ROCK : cap, Block.UPDATE_CLIENTS);
                }
            }
        }
        return chunk;
    }

    private static ProtoChunk unprimed(GameTestHelper helper) {
        // Water counts for one of the heightmaps and not for the other, so the two differ where it stands.
        ProtoChunk chunk = built(helper, Blocks.WATER.defaultBlockState(), 3);
        chunk.setPersistedStatus(ChunkStatus.TERRAIN);
        return chunk;
    }

    private static ProtoChunk primed(GameTestHelper helper) {
        ProtoChunk chunk = unprimed(helper);
        Heightmap.primeHeightmaps(chunk, ChunkStatus.TERRAIN.heightmapsAfter());
        return chunk;
    }

    private static ProtoChunk lit(GameTestHelper helper) {
        ProtoChunk chunk = built(helper, Blocks.GLASS.defaultBlockState(), 1);
        chunk.setPersistedStatus(ChunkStatus.INITIALIZE_LIGHT);
        Heightmap.primeHeightmaps(chunk, ChunkStatus.INITIALIZE_LIGHT.heightmapsAfter());
        chunk.setLightEngine(LevelLightEngine.EMPTY);
        chunk.initializeLightSources();
        return chunk;
    }

    private static BlockPos at(ChunkAccess chunk, int x, int y, int z) {
        return new BlockPos(chunk.getPos().getBlockX(x), y, chunk.getPos().getBlockZ(z));
    }
}
