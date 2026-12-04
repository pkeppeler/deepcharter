package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.OreBlock;
import net.minecraft.core.registries.BuiltInRegistries;

/**
 * The find block of a {@link FindKind} and the layer it is found in, each looked up the way the game has them: the
 * block by its id in the block registry, the layer from the zone fills that place it.
 */
public final class FindBlocks {
    private FindBlocks() {}

    /**
     * Looks up the kind's block.
     *
     * @throws IllegalStateException if the registry has no find block with the kind's id
     */
    public static OreBlock of(FindKind kind) {
        if (!(BuiltInRegistries.BLOCK.getValue(kind.blockId()) instanceof OreBlock block)) {
            throw new IllegalStateException("no find block " + kind.blockId() + " is registered for " + kind);
        }
        return block;
    }

    /**
     * The layer, counted from 1, whose zone fills place the kind's block: the layer a player finds it in.
     *
     * @throws IllegalStateException if no built layer's fill places it
     */
    public static int layerOf(FindKind kind) {
        String id = kind.blockId().toString();
        for (int layer = 1; layer <= CampaignBands.lastLayer(); layer++) {
            for (String zone : EarlyRunModel.zoneNames(layer)) {
                if (EarlyRunModel.placedOres(zone).contains(id)) {
                    return layer;
                }
            }
        }
        throw new IllegalStateException("no zone fill places " + id);
    }
}
