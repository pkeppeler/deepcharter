package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.MapCodec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.layer.Checkpoint;
import io.github.pkeppeler.deepcharter.layer.FixedPlace;
import io.github.pkeppeler.deepcharter.layer.FixedSites;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;

/**
 * Checkpoint's hall (#2717), where {@link FixedSites} puts it: a clear floor west of the gate, the gate with its
 * booths and its sign, and an empty bay east of it. A closed channel of lava runs under part of the floor. Each chunk
 * draws the part of the hall that lies in it and reads only its own blocks, so the hall is whole in any order of
 * generation (ADR 0088).
 */
public record CheckpointFeature() implements DrawsAfterLining {
    public static final MapCodec<CheckpointFeature> CODEC = MapCodec.unit(CheckpointFeature::new);

    /** Rows under the hall's floor that it draws: the lava channel and the rock round it. */
    private static final int UNDER = 8;

    /** Blocks from the hall's middle to the outside of its rock, east and west, and north and south. */
    private static final int LENGTH = Checkpoint.HALF_LENGTH + Checkpoint.SHELL;

    private static final int WIDTH = Checkpoint.HALF_WIDTH + Checkpoint.SHELL;

    private static final int GATE = 4;
    private static final int GATE_HALF = 4;
    private static final int GATE_HEIGHT = 8;
    private static final int WALL_HEIGHT = 14;

    /** The first tile of each row of the sign, HAVE YOU BEEN and AUTHORISED?, as tools/colony/signs.py cuts them. */
    private static final int SIGN_TOP = 81;

    private static final int SIGN_TOP_TILES = 6;
    private static final int SIGN_BOTTOM = 87;
    private static final int SIGN_BOTTOM_TILES = 5;

    public static void register() {
        Registry.register(
                BuiltInRegistries.FEATURE_TYPE,
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "checkpoint"),
                CODEC);
    }

    @Override
    public MapCodec<CheckpointFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource unused, BlockPos origin) {
        ChunkAccess chunk = level.getChunk(origin);
        Optional<BlockPos> settled = FixedSites.middle(level.getLevel(), FixedPlace.CHECKPOINT);
        if (settled.isEmpty()) {
            return false;
        }
        BlockPos middle = settled.get();
        if (!isHeldBy(level, middle)) {
            return false;
        }
        int low = low(middle);
        int high = high(middle);
        boolean placed = false;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = 0; x < 16; x++) {
            int u = chunk.getPos().getBlockX(x) - middle.getX();
            if (Math.abs(u) > LENGTH) {
                continue;
            }
            for (int z = 0; z < 16; z++) {
                int v = chunk.getPos().getBlockZ(z) - middle.getZ();
                if (Math.abs(v) > WIDTH) {
                    continue;
                }
                for (int y = low; y <= high; y++) {
                    pos.set(chunk.getPos().getBlockX(x), y, chunk.getPos().getBlockZ(z));
                    chunk.setBlockState(pos, cell(u, y - middle.getY(), v), Block.UPDATE_CLIENTS);
                }
                placed = true;
            }
        }
        return placed;
    }

    private static int low(BlockPos middle) {
        return middle.getY() - UNDER;
    }

    private static int high(BlockPos middle) {
        return middle.getY() + Checkpoint.HEIGHT + Checkpoint.SHELL;
    }

    /** A level cut to part of the band (the cost test's floors, ADR 0086) may not hold the hall's rows. */
    private static boolean isHeldBy(WorldGenLevel level, BlockPos middle) {
        return low(middle) >= level.getMinY() && high(middle) < level.getMinY() + level.getHeight();
    }

    /** Each cell of the box the hall lies in, its rock included, ends as {@link #cell} says. */
    @Override
    public Optional<Drawn> around(WorldGenLevel level, ChunkPos home) {
        return FixedSites.middle(level.getLevel(), FixedPlace.CHECKPOINT)
                .filter(middle -> isHeldBy(level, middle))
                .filter(middle -> middle.getX() + LENGTH >= home.getMinBlockX() - 16
                        && middle.getX() - LENGTH <= home.getMaxBlockX() + 16
                        && middle.getZ() + WIDTH >= home.getMinBlockZ() - 16
                        && middle.getZ() - WIDTH <= home.getMaxBlockZ() + 16)
                .map(middle -> new Drawn() {
                    @Override
                    public boolean hasRow(int y) {
                        return y >= low(middle) && y <= high(middle);
                    }

                    @Override
                    public Cell at(int x, int y, int z) {
                        int u = x - middle.getX();
                        int v = z - middle.getZ();
                        if (Math.abs(u) > LENGTH || Math.abs(v) > WIDTH) {
                            return Cell.LEFT;
                        }
                        return AirFaceLiningFeature.isOpen(cell(u, y - middle.getY(), v)) ? Cell.OPEN : Cell.CLOSED;
                    }
                });
    }

    /** What stands {@code u} east, {@code v} south and {@code h} rows over the floor from the hall's middle. */
    private static BlockState cell(int u, int h, int v) {
        BlockState rock = LayerBlocks.SCORIA.defaultBlockState();
        int side = Math.abs(v);
        if (h < 0) {
            boolean channel = h <= -4 && h >= -6 && u >= -20 && u <= -4 && v >= 5 && v <= 12;
            if (channel) {
                return Blocks.LAVA.defaultBlockState();
            }
            boolean road = h == -1 && side <= GATE_HALF + 1 && Math.abs(u) <= Checkpoint.HALF_LENGTH;
            return road
                    ? (side > GATE_HALF ? ColonyKit.HAZARD_BAND : ColonyKit.CONCRETE_FOOTING).defaultBlockState()
                    : rock;
        }
        // The roof comes down toward the sides and the ends, so the hall reads as cut and not as a box.
        int in = Math.min(Checkpoint.HALF_LENGTH - Math.abs(u), Checkpoint.HALF_WIDTH - side);
        if (in < 0 || h >= Math.min(Checkpoint.HEIGHT, 12 + 2 * in)) {
            return rock;
        }
        BlockState air = Blocks.AIR.defaultBlockState();
        if (u == GATE || u == GATE + 1) {
            return gate(h, side, rock, air);
        }
        // A booth to each side before the gate, a window all round.
        if (u >= GATE - 5 && u < GATE && side >= 7 && side <= 11 && h <= 4) {
            boolean wall = u == GATE - 5 || side == 7 || side == 11;
            if (h == 4 || (h == 0 && wall)) {
                return ColonyKit.RIVETED_PLATE.defaultBlockState();
            }
            if (h == 3 && u == GATE - 3 && side == 9) {
                return ColonyKit.WALL_LAMP.defaultBlockState();
            }
            return wall ? ColonyKit.WINDOW_GLASS.defaultBlockState() : air;
        }
        // The sign over the gate, on the side a crew comes from: two rows of letters on a red board.
        if (u == GATE - 2 && h == GATE_HEIGHT + 4 && v >= -3 && v < SIGN_TOP_TILES - 3) {
            return ColonyKit.westSign(SIGN_TOP + v + 3);
        }
        if (u == GATE - 2 && h == GATE_HEIGHT + 3 && v >= -2 && v < SIGN_BOTTOM_TILES - 2) {
            return ColonyKit.westSign(SIGN_BOTTOM + v + 2);
        }
        if (u == GATE - 1 && side <= 7 && h >= GATE_HEIGHT + 2 && h <= GATE_HEIGHT + 4) {
            return ColonyKit.RIVETED_PLATE_RED.defaultBlockState();
        }
        if (u == GATE - 1 && side == GATE_HALF + 2 && h == 6) {
            return ColonyKit.FLOODLIGHT.defaultBlockState();
        }
        return air;
    }

    private static BlockState gate(int h, int side, BlockState rock, BlockState air) {
        if (side <= GATE_HALF && h < GATE_HEIGHT) {
            return air;
        }
        if (h >= WALL_HEIGHT) {
            return rock;
        }
        boolean frame = (side == GATE_HALF + 1 && h <= GATE_HEIGHT) || (h == GATE_HEIGHT && side <= GATE_HALF + 1);
        return (frame ? ColonyKit.HAZARD_BAND : ColonyKit.RIVETED_PLATE).defaultBlockState();
    }
}
