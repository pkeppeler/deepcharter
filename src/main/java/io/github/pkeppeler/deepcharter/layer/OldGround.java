package io.github.pkeppeler.deepcharter.layer;

import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.biome.Biome;

/**
 * Tells a crew that comes down into a layer through a chunk made before that layer was built why there is only plain
 * rock there, and where the layer is (#2563, #2717, ADR 0285): such a chunk has no zone of the layer for a biome.
 */
final class OldGround {
    /** The first layer that chunks of a world still open may have been made without. */
    private static final int FIRST = CampaignBands.LAYERS.indexOf(CampaignBands.LAYER_5) + 1;

    private OldGround() {}

    static void init() {
        BreachEvents.CROSSED.register(OldGround::onCrossed);
    }

    private static void onCrossed(Entity entity, ServerLevel from, ServerLevel to, int fromLayer, int toLayer) {
        if (toLayer > fromLayer
                && toLayer >= FIRST
                && LayerChain.isCampaign(to)
                && entity instanceof ServerPlayer player
                && isOld(to, player, toLayer)) {
            player.sendSystemMessage(Component.translatable("deepcharter.layer.old_ground." + toLayer));
        }
    }

    /** Whether the layer's top row here lies in no zone of it. */
    private static boolean isOld(ServerLevel level, ServerPlayer player, int layer) {
        int top = CampaignBands.layer(layer).maxY();
        // The stored biome of the cell, with no blur across its sides: the layer above is the next cell up.
        Holder<Biome> biome = level.getNoiseBiome(
                QuartPos.fromBlock(player.getBlockX()),
                QuartPos.fromBlock(top),
                QuartPos.fromBlock(player.getBlockZ()));
        return Zones.of(level, top).filter(zone -> !biome.is(zone.id())).isPresent();
    }
}
