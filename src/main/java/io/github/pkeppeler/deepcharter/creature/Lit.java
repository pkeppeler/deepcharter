package io.github.pkeppeler.deepcharter.creature;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.layer.ReadsLight;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;

/**
 * Whether a place counts as lit to what comes to the dark. A crew's light keeps it away. The Lattice's crystal does not
 * (#2563): it is the deep's own light, so a hall that shows a crew everything protects nobody in it. In that layer a
 * place is lit only when it is brighter than the crystal alone can make it.
 */
public final class Lit {
    private static final int CRYSTAL_LAYER = CampaignBands.ALL.indexOf(CampaignBands.LAYER_5);

    private Lit() {}

    /** Whether {@code pos} counts as lit, by block light only: the server keeps sky light 15 in an open shaft. */
    @ReadsLight
    public static boolean at(Level level, BlockPos pos) {
        return level.getBrightness(LightLayer.BLOCK, pos) >= least(level, pos.getY());
    }

    /** The least block light at which a place at {@code y} counts as lit. */
    static int least(Level level, int y) {
        int lit = CreatureTuning.DEFAULT.litBlockLight();
        return LayerChain.layerAt(level, y)
                        .filter(band -> band.layer() == CRYSTAL_LAYER)
                        .isPresent()
                ? Math.max(lit, LayerTuning.DEFAULT.crystalLight() + 1)
                : lit;
    }
}
