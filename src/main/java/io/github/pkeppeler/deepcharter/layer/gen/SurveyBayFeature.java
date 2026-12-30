package io.github.pkeppeler.deepcharter.layer.gen;

import com.mojang.serialization.MapCodec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.FixedPlace;
import io.github.pkeppeler.deepcharter.layer.FixedSites;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * The bay on the Floor of Bones where Survey One's Behemoth came to rest (#2813, LORE layer 7): one in each world,
 * where {@link FixedSites} puts it. A long hollow under low ribs with a flat floor, kept clear for the wreck, which a
 * later issue builds.
 */
public record SurveyBayFeature() implements Carving {
    public static final MapCodec<SurveyBayFeature> CODEC = MapCodec.unit(SurveyBayFeature::new);

    /** Blocks from its middle to its ends, and to its sides: room round a machine the size of a building. */
    // test-seam: the test of the bay asks that all of it is open
    public static final int HALF_LENGTH = 24;

    public static final int HALF_WIDTH = 14;
    public static final int HEIGHT = 18;

    /** Rows of rock under its floor that it lays, so that no cave opens there. */
    private static final int UNDER = 3;

    /** Blocks from one rib to the next. */
    private static final int RIBS = 8;

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState ROCK = LayerBlocks.PHOSPHORITE.defaultBlockState();
    private static final BlockState BONE = LayerBlocks.VAULT_BONE.defaultBlockState();

    public static void register() {
        Registry.register(
                BuiltInRegistries.FEATURE_TYPE,
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "survey_bay"),
                CODEC);
    }

    @Override
    public MapCodec<SurveyBayFeature> codec() {
        return CODEC;
    }

    private static int floor() {
        return CampaignBands.LAYER_7.minY() + FLOOR;
    }

    /** Rows from the zone's lowest, the layer's own, to the bay's lowest open row: {@link FixedPlace#SURVEY_BAY}'s. */
    private static final int FLOOR = 14;

    @Override
    public int low() {
        return floor() - UNDER;
    }

    @Override
    public int high() {
        return floor() + HEIGHT + 2;
    }

    @Override
    public Columns columns(ServerLevel level) {
        return FixedSites.middle(level, FixedPlace.SURVEY_BAY)
                .<Columns>map(middle -> (x, z) -> column(middle, x - middle.getX(), z - middle.getZ()))
                .orElse((x, z) -> null);
    }

    private static @Nullable Column column(BlockPos middle, int u, int v) {
        if (Math.abs(u) > HALF_LENGTH + 2 || Math.abs(v) > HALF_WIDTH + 2) {
            return null;
        }
        return y -> cell(u, y - middle.getY(), v);
    }

    /** What stands {@code u} east, {@code v} south and {@code h} rows over the floor; null for the rock as it is. */
    private static @Nullable BlockState cell(int u, int h, int v) {
        if (h < 0) {
            return ROCK;
        }
        // A barrel of a roof: how far out from its axis the cell lies, 1 at the wall.
        double out = Math.hypot(v / (HALF_WIDTH + 0.5), h / (HEIGHT + 0.5));
        double end = Math.abs(u) / (HALF_LENGTH + 0.5);
        if (out >= 1 || end >= 1) {
            return null;
        }
        boolean rib = Math.floorMod(u, RIBS) < 2 && out > 0.88;
        return rib ? BONE : AIR;
    }
}
