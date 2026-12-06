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
import io.github.pkeppeler.deepcharter.ore.FindClearance;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Server GameTests for #1899: a crate cave never touches the Conduit's casing or its wall. The casing is set on a
 * chunk's load, after the cave was carved, so the load fills the part of a crate cave within
 * {@link FindClearance#BLOCKS} of the casing with the layer's rock.
 */
public class ConduitCrateCaveTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";

    /** A row of layer 1 the test carves in: rock, far from the band's crust and the colony's buildings. */
    private static final int CAVE_ROW = CampaignBands.LAYER_1.minY() + 60;

    /** The row of the cave beside the casing: above the one on its axis, so the two never meet. */
    private static final int BESIDE_ROW = CAVE_ROW + 6;

    /** The bore's lowest row: above both caves, so the hollows never meet. */
    private static final int BORE_ROW = BESIDE_ROW + 6;

    /** The bore's height: taller than any crate cave, so it is no cave, crate or not. */
    private static final int BORE_HEIGHT = 12;

    /** Half the test caves' width along x and z, and their height: small, so each fits inside its chunk. */
    private static final int HALF_WIDTH = 2;

    private static final int HALF_HEIGHT = 1;

    /**
     * A cave carved on the casing's axis and one beside it, each a sealed hollow of air with a cave crate as the
     * feature cuts one, are kept out of the casing and its ring when their chunks load: the ring is the layer's rock
     * and the casing is whole, while the beside cave's cells and crate beyond the ring stay. A crate in a bore beside
     * the casing, taller than any crate cave, is no cave and stays. The mutations run: no clearance (the ring keeps the
     * caves' air), filling every hollow in the ring (the bore is filled), and a ring one block narrower (the wall is
     * left open).
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aCrateCaveNeverTouchesTheConduitOrItsRing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ColonySite.Placed colony = Colony.placed(level.getServer())
                .orElseThrow(() -> failure(helper, "the colony was not built when the server started"));
        BlockPos centre = TestColony.anchor(colony, ColonyAnchor.CONDUIT).atY(CAVE_ROW);
        int radius = ColonyTuning.DEFAULT.conduitRadius();
        int ring = radius + FindClearance.BLOCKS;
        int reach = ring + 2 * HALF_WIDTH + 4;
        FarChunks.whenBlocksLoaded(
                helper,
                FarChunks.overBlocks(
                        level,
                        centre.getX() - reach,
                        centre.getZ() - reach,
                        centre.getX() + reach,
                        centre.getZ() + reach),
                () -> {
                    Map<BlockPos, BlockState> was = new LinkedHashMap<>();
                    try {
                        check(helper, level, colony, centre, radius, ring, was);
                    } finally {
                        was.forEach((pos, state) -> level.setBlock(pos, state, Block.UPDATE_CLIENTS));
                    }
                    helper.succeed();
                });
    }

    private static void check(
            GameTestHelper helper,
            ServerLevel level,
            ColonySite.Placed colony,
            BlockPos centre,
            int radius,
            int ring,
            Map<BlockPos, BlockState> was) {
        BlockState rock = LayerBlocks.layerGroundOf(level, CAVE_ROW)
                .orElseThrow(() -> failure(helper, "row %s is in no layer", CAVE_ROW))
                .defaultBlockState();
        // On the axis: centred on the casing's column, moved in from its chunk's sides as the feature moves a cave.
        BlockPos axis = inChunk(centre, ChunkPos.containing(centre));
        // Beside: one block of its half width in the ring, the rest outside it, on a side whose chunk holds it.
        Direction side = null;
        for (Direction each : Direction.Plane.HORIZONTAL) {
            if (fitsAlong(centre.relative(each, ring + HALF_WIDTH - 1), each)) {
                side = each;
                break;
            }
        }
        if (side == null) {
            throw failure(helper, "no side of the Conduit at %s has room for a cave in one chunk", centre);
        }
        BlockPos besideAt = centre.relative(side, ring + HALF_WIDTH - 1).atY(BESIDE_ROW);
        BlockPos beside = inChunk(besideAt, ChunkPos.containing(besideAt));
        BlockPos crate = beside.relative(side, HALF_WIDTH).below(HALF_HEIGHT);
        Set<BlockPos> hollow = new HashSet<>();
        carveCave(level, axis, rock, was, hollow);
        carveCave(level, beside, rock, was, hollow);
        set(level, axis.below(HALF_HEIGHT), LayerBlocks.CAVE_CRATE.in(1, Direction.NORTH), was);
        set(level, crate, LayerBlocks.CAVE_CRATE.in(1, Direction.NORTH), was);
        // The bore: a column of air in the ring's outer row on the same side, over the beside cave's footprint (so in
        // its chunk, off the sides) and as near the casing's middle as that allows, with a crate at its foot.
        BlockPos ringRow = centre.relative(side, ring);
        BlockPos bore = side.getAxis() == Direction.Axis.X
                ? new BlockPos(
                        ringRow.getX(),
                        BORE_ROW,
                        Math.clamp(centre.getZ(), beside.getZ() - HALF_WIDTH, beside.getZ() + HALF_WIDTH))
                : new BlockPos(
                        Math.clamp(centre.getX(), beside.getX() - HALF_WIDTH, beside.getX() + HALF_WIDTH),
                        BORE_ROW,
                        ringRow.getZ());
        for (int dy = -1; dy <= BORE_HEIGHT; dy++) {
            for (Direction around : Direction.Plane.HORIZONTAL) {
                set(level, bore.above(dy).relative(around), rock, was);
            }
            set(level, bore.above(dy), dy < 0 || dy == BORE_HEIGHT ? rock : Blocks.AIR.defaultBlockState(), was);
        }
        set(level, bore, LayerBlocks.CAVE_CRATE.in(1, Direction.NORTH), was);
        // The load: Conduit.place on every chunk the ring reaches, as a chunk's load runs it.
        for (int chunkX = (centre.getX() - ring) >> 4; chunkX <= (centre.getX() + ring) >> 4; chunkX++) {
            for (int chunkZ = (centre.getZ() - ring) >> 4; chunkZ <= (centre.getZ() + ring) >> 4; chunkZ++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
                if (chunk == null) {
                    throw failure(helper, "chunk %s, %s is not loaded", chunkX, chunkZ);
                }
                Conduit.place(level, chunk, colony, LayerChain.SURFACE);
            }
        }
        // Every cell the caves held in the casing or its ring: the casing's columns are casing, the ring is rock.
        List<String> faults = new ArrayList<>();
        for (BlockPos pos : hollow) {
            int dx = Math.abs(pos.getX() - centre.getX());
            int dz = Math.abs(pos.getZ() - centre.getZ());
            if (dx > ring || dz > ring) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            if ((dx <= radius && dz <= radius) ? !state.is(ColonyBlocks.CONDUIT) : state != rock) {
                faults.add(pos + " is " + state);
            }
        }
        if (!faults.isEmpty()) {
            throw failure(
                    helper,
                    "after the load the casing or its ring holds a cave at %d cells, first %s",
                    faults.size(),
                    faults.subList(0, Math.min(4, faults.size())));
        }
        BlockPos outside = beside.relative(side, HALF_WIDTH - 1);
        if (!level.getBlockState(outside).isAir() || !level.getBlockState(crate).is(LayerBlocks.CAVE_CRATE)) {
            throw failure(
                    helper,
                    "the beside cave's cells outside the ring were filled: %s is %s, its crate at %s is %s",
                    outside,
                    level.getBlockState(outside),
                    crate,
                    level.getBlockState(crate));
        }
        if (!level.getBlockState(bore).is(LayerBlocks.CAVE_CRATE)
                || !level.getBlockState(bore.above()).isAir()) {
            throw failure(
                    helper,
                    "the bore in the ring, taller than a crate cave, was filled: %s is %s",
                    bore,
                    level.getBlockState(bore));
        }
    }

    /** {@code at} moved in from {@code chunk}'s sides so a test cave's air and its shell stay inside it. */
    private static BlockPos inChunk(BlockPos at, ChunkPos chunk) {
        int margin = HALF_WIDTH + 2;
        return new BlockPos(
                Math.clamp(at.getX(), chunk.getMinBlockX() + margin, chunk.getMaxBlockX() - margin),
                at.getY(),
                Math.clamp(at.getZ(), chunk.getMinBlockZ() + margin, chunk.getMaxBlockZ() - margin));
    }

    /** Whether a cave centred on {@code at} fits in its chunk without moving along {@code side}. */
    private static boolean fitsAlong(BlockPos at, Direction side) {
        BlockPos moved = inChunk(at, ChunkPos.containing(at));
        return side.getAxis() == Direction.Axis.X ? moved.getX() == at.getX() : moved.getZ() == at.getZ();
    }

    /** A box of air round {@code at}, sealed in a shell of {@code rock} one block thick; its cells join {@code hollow}. */
    private static void carveCave(
            ServerLevel level, BlockPos at, BlockState rock, Map<BlockPos, BlockState> was, Set<BlockPos> hollow) {
        for (int dx = -HALF_WIDTH - 1; dx <= HALF_WIDTH + 1; dx++) {
            for (int dy = -HALF_HEIGHT - 1; dy <= HALF_HEIGHT + 1; dy++) {
                for (int dz = -HALF_WIDTH - 1; dz <= HALF_WIDTH + 1; dz++) {
                    boolean shell =
                            Math.abs(dx) > HALF_WIDTH || Math.abs(dy) > HALF_HEIGHT || Math.abs(dz) > HALF_WIDTH;
                    set(level, at.offset(dx, dy, dz), shell ? rock : Blocks.AIR.defaultBlockState(), was);
                    if (!shell) {
                        hollow.add(at.offset(dx, dy, dz));
                    }
                }
            }
        }
    }

    /** Sets {@code state} at {@code pos}, first keeping what was there for the test's end. */
    private static void set(ServerLevel level, BlockPos pos, BlockState state, Map<BlockPos, BlockState> was) {
        was.putIfAbsent(pos.immutable(), level.getBlockState(pos));
        level.setBlock(pos, state, Block.UPDATE_CLIENTS);
    }
}
