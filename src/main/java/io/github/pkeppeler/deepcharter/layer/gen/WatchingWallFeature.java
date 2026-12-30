package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.MapCodec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.WatchingEyeBlock;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * The Watching Wall (#2813): in each square of ground a cleft 116 blocks long and 54 high, narrow for its height. One
 * side of it is a flat wall of bone with eyes in it ({@link WatchingEyeBlock}), the other broken rock.
 */
public record WatchingWallFeature() implements Carving {
    public static final MapCodec<WatchingWallFeature> CODEC = MapCodec.unit(WatchingWallFeature::new);

    private static final long SALT = 2813_003L;
    private static final int PLOT = 128;
    private static final int HALF_LENGTH = 58;
    private static final int GAP = 17;
    private static final int HEIGHT = 54;
    /** Rows from the layer's top down to the cleft's floor. */
    private static final int FLOOR_UNDER_TOP = 187;

    private static final int FLOOR = CampaignBands.LAYER_7.maxY() - FLOOR_UNDER_TOP;

    /** Blocks each way of the squares of the wall that hold a great eye, some small ones or nothing. */
    private static final int SQUARE = 5;

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    public static void register() {
        Registry.register(
                BuiltInRegistries.FEATURE_TYPE,
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "watching_wall"),
                CODEC);
    }

    @Override
    public MapCodec<WatchingWallFeature> codec() {
        return CODEC;
    }

    /** The one of the square of ground that {@code x}, {@code z} lies in. */
    // test-seam: the pictures and the tests go to a place that the world's seed chose
    public static CarvedPlace at(long seed, int x, int z) {
        return Plot.of(seed, SALT, PLOT, x, z).place(FLOOR);
    }

    @Override
    public int low() {
        return FLOOR;
    }

    @Override
    public int high() {
        return FLOOR + HEIGHT;
    }

    @Override
    public Columns columns(ServerLevel level) {
        long seed = level.getSeed();
        return (x, z) -> column(seed, x, z);
    }

    private static @Nullable Column column(long seed, int x, int z) {
        Plot plot = Plot.of(seed, SALT, PLOT, x, z);
        int along = plot.along(x, z);
        // The wall stands off the plot's middle, so that the cleft lies in it.
        int across = plot.across(x, z) + GAP / 2;
        double way = Math.abs(along) / (double) HALF_LENGTH;
        if (way >= 1 || across < -1 || across > GAP + 3) {
            return null;
        }
        double swell = Math.sqrt(1 - Math.pow(way, 5));
        double roof = HEIGHT * swell;
        if (across == -1) {
            return y -> eye(plot, along, y - FLOOR, roof);
        }
        double rough = 2.2 * Math.sin(along * 0.31 + plot.share(1) * 6) + 1.3 * Math.sin(along * 0.83);
        return y -> {
            int h = y - FLOOR;
            double far = GAP * swell - 1 + rough * swell + 1.5 * Math.sin(h * 0.37 + along * 0.2);
            // The roof comes down away from the wall, and rubble lies against its foot.
            boolean open = across <= far && h < roof - 0.05 * across * across && h >= 0.012 * across * across;
            return open ? AIR : null;
        };
    }

    /** The eye in the wall's face at a place, if there is one. */
    private static @Nullable BlockState eye(Plot plot, int along, int h, double roof) {
        int square = Math.floorDiv(along, SQUARE);
        int row = Math.floorDiv(h, SQUARE);
        int u = Math.floorMod(along, SQUARE);
        int v = Math.floorMod(h, SQUARE);
        // None at the foot of the wall, and none that the roof would cut.
        if (row < 1 || (row + 1) * SQUARE > roof - 2) {
            return null;
        }
        long of = square * 64L + row;
        double kind = plot.share(of);
        Direction to = plot.turned() ? Direction.EAST : Direction.SOUTH;
        BlockState eye = LayerBlocks.WATCHING_EYE.defaultBlockState().setValue(WatchingEyeBlock.FACING, to);
        if (kind < 0.28) {
            int left = plot.share(of + 5000) < 0.5 ? 0 : 1;
            int foot = plot.share(of + 6000) < 0.5 ? 0 : 1;
            int column = u - left;
            int line = v - foot;
            if (column < 0 || column >= WatchingEyeBlock.ACROSS || line < 0 || line >= WatchingEyeBlock.ACROSS) {
                return null;
            }
            // As one sees it: a wall that looks south has west on its left, one that looks east has south there.
            int fromLeft = plot.turned() ? WatchingEyeBlock.ACROSS - 1 - column : column;
            int fromTop = WatchingEyeBlock.ACROSS - 1 - line;
            return eye.setValue(WatchingEyeBlock.PART, 1 + fromTop * WatchingEyeBlock.ACROSS + fromLeft);
        }
        if (kind < 0.8) {
            long cell = (of * 8 + v) * 8 + u;
            return plot.share(cell + 90_000) < 0.17 ? eye : null;
        }
        return null;
    }
}
