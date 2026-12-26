package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/**
 * The floor of the last layer built, which nothing opens: there is nothing charted under it (#2563, ADR 0285). The one
 * rule for everything that takes rock away, a drill, a charge, a stick and a gas pocket's blast.
 *
 * <p>It goes by the row and not by the block. A chunk generated before that layer was built holds plain rock in the
 * floor's rows, and no crust, and rock that a blast had opened there would let a pod out into the unbuilt depth. So in
 * the campaign every row from the floor's top down is floor, the unbuilt depth included. In a layer that is a level of
 * its own it is the rows of the crust.
 */
public final class LastFloor {
    private LastFloor() {}

    /** Whether {@code pos} lies in the last layer's floor, or under it. */
    public static boolean holds(Level level, BlockPos pos) {
        int crust = LayerTuning.DEFAULT.crustThickness();
        if (LayerChain.isCampaign(level)) {
            return pos.getY() < CampaignBands.layer(CampaignBands.lastLayer()).minY() + crust;
        }
        Optional<Band> band = LayerChain.layerAt(level, pos.getY());
        return band.isPresent()
                && band.get().layer() >= LayerChain.layerCount(level)
                && pos.getY() < band.get().minY() + crust;
    }
}
