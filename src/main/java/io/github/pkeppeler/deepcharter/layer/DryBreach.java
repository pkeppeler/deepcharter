package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * Tells each player once, the first time they come down out of the Basin, that the water over the breach means to stay
 * there (#2563, ADR 0286): it stands in the open over a dry hole, which looks like a fault.
 */
final class DryBreach {
    private static final Identifier TOLD_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_dry_breach");

    /** The layer under the Basin. */
    private static final int LAYER = CampaignBands.LAYERS.indexOf(CampaignBands.LAYER_5) + 1;

    private DryBreach() {}

    static void init() {
        BreachEvents.CROSSED.register(DryBreach::onCrossed);
    }

    private static void onCrossed(Entity entity, ServerLevel from, ServerLevel to, int fromLayer, int toLayer) {
        if (toLayer == LAYER
                && toLayer > fromLayer
                && LayerChain.isCampaign(to)
                && entity instanceof ServerPlayer player
                && ReadMarks.isReadable(player)
                && !ReadMarks.isRead(player, TOLD_MARK)) {
            ReadMarks.mark(player, TOLD_MARK);
            player.sendSystemMessage(Component.translatable("deepcharter.layer.dry_breach"));
        }
    }
}
