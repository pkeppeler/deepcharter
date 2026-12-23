package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;

/**
 * Pilots sent down through real terrain ({@link CaveWalk}) in every zone of every built layer, and what they met as the
 * lines of {@code balance/cave-ore.txt}. The terrain comes from a fixed seed and every sum is of whole numbers, so two
 * machines write the same lines.
 */
public final class CaveSurvey {
    /** Places far apart, each the start of a world of its own as far as a cave can tell. */
    public static final int PATCHES = 5;
    /** The first patch's first chunk on both axes, and the chunks from one patch to the next along x. */
    public static final int FIRST_CHUNK = 2800;

    public static final int PATCH_STEP = 40;
    /** Chunks along a side of a patch. */
    public static final int PATCH_CHUNKS = 4;

    private static final int SIDE = PATCH_CHUNKS * 16;
    /** Blocks between two pilots' columns, and from the patch's side to the first: room to fly before the edge. */
    private static final int COLUMN_STEP = 8;

    private static final int COLUMN_MARGIN = 16;

    private final ServerLevel level;
    private final int minY = CampaignBands.layer(CampaignBands.lastLayer()).minY();
    private final int height = CampaignBands.layer(1).topExclusive() - minY;
    private final byte[][] patches = new byte[PATCHES][SIDE * SIDE * height];
    private final IdentityHashMap<BlockState, Byte> kinds = new IdentityHashMap<>();
    private final Map<String, CaveWalk.Tally> tallies = new LinkedHashMap<>();

    public CaveSurvey(ServerLevel level) {
        this.level = level;
    }

    public List<FarChunks.At> chunks() {
        List<FarChunks.At> chunks = new ArrayList<>();
        for (int patch = 0; patch < PATCHES; patch++) {
            int first = FIRST_CHUNK + patch * PATCH_STEP;
            chunks.addAll(FarChunks.rect(
                    level, first, FIRST_CHUNK, first + PATCH_CHUNKS - 1, FIRST_CHUNK + PATCH_CHUNKS - 1));
        }
        return chunks;
    }

    /** Copies one loaded chunk into its patch. */
    public void read(FarChunks.At at) {
        int patch = (at.chunkX() - FIRST_CHUNK) / PATCH_STEP;
        int x0 = (at.chunkX() - FIRST_CHUNK - patch * PATCH_STEP) * 16;
        int z0 = (at.chunkZ() - FIRST_CHUNK) * 16;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = 0; y < height; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    BlockState state =
                            level.getBlockState(pos.set((at.chunkX() << 4) + x, minY + y, (at.chunkZ() << 4) + z));
                    patches[patch][(y * SIDE + z0 + z) * SIDE + x0 + x] =
                            kinds.computeIfAbsent(state, CaveSurvey::kind);
                }
            }
        }
    }

    private static byte kind(BlockState state) {
        return OreRegistry.typeOf(state.getBlock())
                .map(type -> (byte) (CaveWalk.ORE + type.ordinal()))
                .orElseGet(() -> state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)
                                        .isEmpty()
                                && (state.getFluidState().isEmpty()
                                        || state.getFluidState().is(Fluids.WATER)
                                        || state.getFluidState().is(Fluids.FLOWING_WATER))
                        ? CaveWalk.OPEN
                        : CaveWalk.ROCK);
    }

    /** The chassis a crew works a layer in: the smallest that SPEC section 7 builds for it. */
    public static Chassis podOf(int layer) {
        return switch (layer) {
            case 1, 2 -> Chassis.MOLE;
            case 3 -> Chassis.PROSPECTOR;
            default -> Chassis.BADGER;
        };
    }

    /** The walks there are, one a patch of a layer: few enough seconds each that the server ticks between two. */
    public int walks() {
        return PATCHES * CampaignBands.lastLayer();
    }

    /** Walks one patch of one layer. Call once every chunk is read, for each of {@link #walks}. */
    public void walk(int number) {
        int layer = number / PATCHES + 1;
        CampaignBands.Band band = CampaignBands.layer(layer);
        List<String> names = EarlyRunModel.zoneNames(layer);
        CaveWalk walk = new CaveWalk(
                patches[number % PATCHES], SIDE, height, podOf(layer).boreWidth());
        for (int zone = 0; zone < names.size(); zone++) {
            CaveWalk.Tally tally = tallies.computeIfAbsent(names.get(zone), name -> new CaveWalk.Tally());
            int top = -1;
            int bottom = height;
            for (int y = band.minY() + CampaignBands.crustRows(); y <= band.maxY(); y++) {
                if (Zones.index(names.size(), band.minY(), band.height(), y) == zone) {
                    top = Math.max(top, y - minY);
                    bottom = Math.min(bottom, y - minY);
                }
            }
            for (int x = COLUMN_MARGIN; x < SIDE - COLUMN_MARGIN; x += COLUMN_STEP) {
                for (int z = COLUMN_MARGIN; z < SIDE - COLUMN_MARGIN; z += COLUMN_STEP) {
                    walk.descend(x, z, top, bottom, tally);
                }
            }
        }
    }

    /** What the pilots met, zone by zone from the top. Call once every walk is done. */
    public List<String> lines() {
        List<String> lines = new ArrayList<>();
        tallies.forEach((zone, tally) -> lines.addAll(CaveOre.lines(zone, tally)));
        return lines;
    }
}
