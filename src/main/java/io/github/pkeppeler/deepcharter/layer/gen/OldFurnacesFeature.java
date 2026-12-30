package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.MapCodec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.ColdBronzeBlock;
import io.github.pkeppeler.deepcharter.layer.FixedPlace;
import io.github.pkeppeler.deepcharter.layer.FixedSites;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * The Old Furnaces (#2813): Moloch's cold feeding sites. In each square of ground a round hearth between two open hands
 * of bronze, with a flue over it up through the zone; and one great furnace in the world, a figure half sunk in the
 * bone with its hands held out, a mouth in its chest and a heap of bronze masks before it.
 */
public record OldFurnacesFeature() implements Carving {
    public static final MapCodec<OldFurnacesFeature> CODEC = MapCodec.unit(OldFurnacesFeature::new);

    private static final long SALT = 2813_002L;
    private static final int PLOT = 72;
    /** Rows from the layer's top down to the floor of the great furnace, and of the lower hearths. */
    private static final int FLOOR_UNDER_TOP = 122;

    private static final int FLOOR = CampaignBands.LAYER_7.maxY() - FLOOR_UNDER_TOP;
    private static final int TOP = FLOOR + 54;

    private static final int GREAT_RADIUS = 27;
    private static final int GREAT_HEIGHT = 30;
    private static final int RADIUS = 11;
    private static final int HEIGHT = 13;
    /** Half the width of a flue: five blocks, for every pod's bore. */
    private static final int FLUE = 2;

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState BRONZE = LayerBlocks.COLD_BRONZE.defaultBlockState();
    /** The arms, the hands and the rim of the mouth. */
    private static final BlockState WORN = BRONZE.setValue(ColdBronzeBlock.WORN, true);

    private static final BlockState SOOT = LayerBlocks.HEARTH_SOOT.defaultBlockState();
    private static final BlockState MASKS = LayerBlocks.MASK_HEAP.defaultBlockState();

    public static void register() {
        Registry.register(
                BuiltInRegistries.FEATURE_TYPE,
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "old_furnaces"),
                CODEC);
    }

    @Override
    public MapCodec<OldFurnacesFeature> codec() {
        return CODEC;
    }

    @Override
    public int low() {
        return FLOOR - 2;
    }

    @Override
    public int high() {
        return TOP;
    }

    /** A small hearth near {@code x}, {@code z}: its middle, and the way from its hands' heels to their fingers. */
    // test-seam: the pictures and the tests go to a place that the world's seed chose
    public static CarvedPlace hearth(long seed, int x, int z) {
        Plot plot = Plot.of(seed, SALT, PLOT, x, z);
        return plot.place(foot(plot));
    }

    /** Half of the hearths lie high in the zone and half low, so their flues are short or long. */
    private static int foot(Plot plot) {
        return FLOOR + (plot.share(3) < 0.5 ? 0 : 24);
    }

    @Override
    public Columns columns(ServerLevel level) {
        long seed = level.getSeed();
        Optional<BlockPos> great = FixedSites.middle(level, FixedPlace.GREAT_FURNACE);
        return (x, z) -> column(seed, great, x, z);
    }

    /**
     * @param great the middle of the great furnace's floor, its lowest open row; empty in a world with none. The figure
     *              stands west of it and looks east
     */
    private static @Nullable Column column(long seed, Optional<BlockPos> great, int x, int z) {
        int clear = GREAT_RADIUS + 2;
        if (great.isPresent()) {
            int u = x - great.get().getX();
            int v = z - great.get().getZ();
            if (u * u + v * v <= clear * clear) {
                return y -> great(u, y - FLOOR, v);
            }
        }
        Plot plot = Plot.of(seed, SALT, PLOT, x, z);
        int apart = clear + RADIUS + 4;
        if (great.isPresent()
                && sq(plot.middleX() - great.get().getX())
                                + sq(plot.middleZ() - great.get().getZ())
                        < apart * apart) {
            return null;
        }
        int along = plot.along(x, z);
        int across = plot.across(x, z);
        if (along * along + across * across > (RADIUS + 1) * (RADIUS + 1)) {
            return null;
        }
        int foot = foot(plot);
        return y -> hearth(along, y - foot, across, TOP - foot);
    }

    private static @Nullable BlockState hearth(int u, int h, int v, int top) {
        if (h < -2) {
            return null;
        }
        double out = Math.sqrt(u * u + v * v);
        // The pit of the fire, between the hands.
        if (h < 0) {
            return out <= 2.5 && h == -1 ? AIR : out <= RADIUS ? SOOT : null;
        }
        if (Math.abs(u) <= FLUE && Math.abs(v) <= FLUE && h >= HEIGHT - 2) {
            return h <= top ? AIR : null;
        }
        double dome = RADIUS * Math.sqrt(Math.max(0, 1 - sq((double) h / HEIGHT)));
        if (out > dome) {
            return out <= dome + 1.2 && h < 7 ? SOOT : null;
        }
        // Two hands, palms up, one to each side of the fire.
        BlockState hand = hand(u, h, Math.abs(v) - 6, 3, 1);
        return hand == null ? AIR : hand;
    }

    /**
     * A hand held out flat, palm up, its fingers toward greater {@code u}: {@code u} along it, {@code v} from its
     * middle, {@code h} over its palm's underside at {@code rise}.
     */
    private static @Nullable BlockState hand(int u, int h, int v, int half, int rise) {
        int palm = rise + (half > 3 ? 1 : 0);
        boolean plate = Math.abs(v) <= half && u >= -half && u <= half;
        if (plate && h >= rise && h <= palm) {
            return WORN;
        }
        // The heel and wrist sink away into the floor behind it.
        if (Math.abs(v) <= half - 1 && u < -half && u >= -half - 3 && h <= palm + (u + half + 1)) {
            return WORN;
        }
        // Four fingers, a gap between each, curled up at their ends.
        int length = half + 1 + (Math.abs(v) < half - 1 ? 1 : 0);
        boolean finger = Math.floorMod(v + half, half > 3 ? 3 : 2) != (half > 3 ? 2 : 1) && Math.abs(v) <= half;
        if (finger && u > half && u <= half + length) {
            int curl = Math.max(0, u - half - length / 2);
            return h >= rise + curl && h <= palm + curl ? WORN : null;
        }
        // The thumb stands up at the side.
        return v == half + 1 && u >= -1 && u <= 1 && h >= rise && h <= palm + 1 + u ? WORN : null;
    }

    private static @Nullable BlockState great(int u, int h, int v) {
        double out = Math.sqrt(u * u + v * v);
        if (h < 0) {
            return out <= GREAT_RADIUS && h >= -2 ? SOOT : null;
        }
        BlockState figure = figure(u, h, v);
        if (figure != null) {
            return figure;
        }
        double dome = GREAT_RADIUS * Math.sqrt(Math.max(0, 1 - Math.pow((double) h / GREAT_HEIGHT, 3)));
        if (out <= 3.5 && h >= GREAT_HEIGHT - 4 && h <= TOP - FLOOR) {
            return AIR;
        }
        if (out > dome) {
            return out <= dome + 1.5 && h < 16 ? SOOT : null;
        }
        // The heap of masks, before the mouth.
        double heap = Math.sqrt(sq(u + 4) + v * v);
        return h < 6 - heap * 0.72 ? MASKS : AIR;
    }

    /** The great figure: a trunk against the west wall, a head, arms held wide and low, and a hand at each end. */
    private static @Nullable BlockState figure(int u, int h, int v) {
        int side = Math.abs(v);
        if (u <= -11 && u >= -24) {
            // The mouth in the chest, dark inside, with a lip round it.
            if (u >= -18 && side <= 3 && h >= 2 && h <= 8 - side / 2) {
                return u == -18 ? SOOT : AIR;
            }
            double broad = h < 13 ? 8 + h * 0.12 : 9.6 - sq(h - 13) * 0.45;
            if (h <= 17 && side <= broad && u <= -11 - (int) (side * side * 0.05)) {
                // The rim of the mouth, a block wide, on the chest's face.
                boolean rim = u >= -13 && side <= 5 && h >= 1 && h <= 10 - side / 2;
                return rim ? WORN : BRONZE;
            }
        }
        if (sq((u + 16) / 4.2) + sq((h - 21) / 5.4) + sq(v / 4.2) < 1) {
            return BRONZE;
        }
        // The arm: from the shoulder out and down to the wrist.
        double way = Math.clamp((u + 14) / 14.0, 0, 1);
        double armSide = 10 + 5 * Math.sin(way * Math.PI / 2);
        double armHeight = 12.5 - 9 * way;
        if (u >= -15 && u <= 1 && sq(side - armSide) + sq(h - armHeight) < sq(2.9 - 0.6 * way)) {
            return WORN;
        }
        return hand(u - 5, h, side - 15, 5, 3);
    }

    private static double sq(double value) {
        return value * value;
    }
}
