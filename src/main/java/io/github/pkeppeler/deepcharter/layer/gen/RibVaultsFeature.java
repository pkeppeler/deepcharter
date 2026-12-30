package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.MapCodec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * The Rib Vaults (#2813): in each square of ground lies one vault with the shape of a chest, 100 blocks long and 43
 * high in its middle. Ribs three blocks thick stand out of its walls every {@value #EVERY} blocks, lean back as they
 * rise and meet in a spine under its roof.
 */
public record RibVaultsFeature() implements Carving {
    public static final MapCodec<RibVaultsFeature> CODEC = MapCodec.unit(RibVaultsFeature::new);

    private static final long SALT = 2813_001L;
    private static final int PLOT = 112;
    private static final int HALF_LENGTH = 50;
    private static final int HALF_WIDTH = 23;
    private static final int HEIGHT = 43;
    /** Rows from the layer's top down to the lowest row of a vault's floor. */
    private static final int FLOOR_UNDER_TOP = 61;
    /** Blocks along the vault from one rib to the next. */
    private static final int EVERY = 11;
    /** Blocks along the vault that a rib leans back for each row it rises. */
    private static final double LEAN = 0.3;
    /** Blocks that a rib stands out of the wall, and blocks of it in the wall. */
    private static final int PROUD = 3;

    private static final int FLOOR = CampaignBands.LAYER_7.maxY() - FLOOR_UNDER_TOP;

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState UPRIGHT = LayerBlocks.VAULT_BONE.defaultBlockState();

    public static void register() {
        Registry.register(
                BuiltInRegistries.FEATURE_TYPE,
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "rib_vaults"),
                CODEC);
    }

    @Override
    public MapCodec<RibVaultsFeature> codec() {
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
        return FLOOR + HEIGHT + PROUD;
    }

    @Override
    public Columns columns(ServerLevel level) {
        long seed = level.getSeed();
        return (x, z) -> column(seed, x, z);
    }

    private static @Nullable Column column(long seed, int x, int z) {
        Plot plot = Plot.of(seed, SALT, PLOT, x, z);
        int along = plot.along(x, z);
        int across = plot.across(x, z);
        double way = Math.abs(along) / (double) HALF_LENGTH;
        if (way >= 1 || Math.abs(across) > HALF_WIDTH + 1) {
            return null;
        }
        // The vault draws in toward its two ends, its roof later than its walls.
        double swell = Math.sqrt(1 - Math.pow(way, 2.6));
        double width = HALF_WIDTH * swell;
        double height = HEIGHT * (0.35 + 0.65 * swell);
        double side = Math.abs(across) / width;
        double wall = Math.pow(side, 2.3);
        double inner = width <= PROUD ? 2 : Math.pow(Math.abs(across) / (width - PROUD), 2.3);
        double outer = Math.pow(Math.abs(across) / (width + 1), 2.3);
        int floor = (int) Math.round(3 * side * side);
        boolean spine = Math.abs(across) <= 2;
        BlockState over =
                UPRIGHT.setValue(RotatedPillarBlock.AXIS, plot.turned() ? Direction.Axis.X : Direction.Axis.Z);
        BlockState lengthwise =
                UPRIGHT.setValue(RotatedPillarBlock.AXIS, plot.turned() ? Direction.Axis.Z : Direction.Axis.X);
        return y -> {
            int h = y - FLOOR;
            if (h < 0) {
                return null;
            }
            boolean open = wall + sq(h / height) < 1;
            boolean shell = outer + sq(h / (height + 1)) < 1 && inner + sq(h / (height - PROUD)) >= 1;
            if (shell) {
                double place = along + LEAN * h;
                int rib = (int) Math.floor(place / EVERY);
                double off = place - rib * EVERY;
                if (off < PROUD && h < broken(plot, rib, across, height)) {
                    return h > height * 0.72 ? over : UPRIGHT;
                }
                if (spine && h > height * 0.8) {
                    return lengthwise;
                }
            }
            return open && h >= floor ? AIR : null;
        };
    }

    /** The row a rib ends at: one in eight has broken off and stands as a stump. */
    private static double broken(Plot plot, int rib, int across, double height) {
        long of = rib * 2L + (across < 0 ? 0 : 1);
        return plot.share(of) < 0.125 ? height * (0.25 + 0.4 * plot.share(of + 1000)) : height + PROUD;
    }

    private static double sq(double value) {
        return value * value;
    }
}
