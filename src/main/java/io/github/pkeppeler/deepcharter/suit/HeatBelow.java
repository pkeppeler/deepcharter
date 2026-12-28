package io.github.pkeppeler.deepcharter.suit;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.outpost.DepthRatings;
import io.github.pkeppeler.deepcharter.outpost.RatingAxis;
import java.util.Optional;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Tells each player once, in the floor zone of layer 5, how hot it is under the breach (#2717, ADR 0311): what the
 * rock and the lava there do to a hull, and how much heat the ground asks of a suit. They stand over the last crust
 * then, and can still turn round.
 */
public final class HeatBelow {
    // test-seam: a test clears the mark to be told again
    public static final Identifier TOLD_MARK = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/heat_below");

    /** The layer that is hot. */
    private static final int LAYER = CampaignBands.LAYERS.indexOf(CampaignBands.LAYER_6) + 1;

    private static final int EVERY_TICKS = 20;

    private HeatBelow() {}

    static void init() {
        ServerTickEvents.END_LEVEL_TICK.register(HeatBelow::tick);
    }

    private static void tick(ServerLevel level) {
        if (level.getGameTime() % EVERY_TICKS != 0 || LayerChain.layerCount(level) < LAYER) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            if (isOverIt(level, player) && ReadMarks.isReadable(player) && !ReadMarks.isRead(player, TOLD_MARK)) {
                ReadMarks.mark(player, TOLD_MARK);
                player.sendSystemMessage(Component.translatable(
                        "deepcharter.suit.heat_below.pod",
                        Math.round(LayerTuning.DEFAULT.lavaTimes(LAYER, Float.MAX_VALUE))));
                player.sendSystemMessage(Component.translatable("deepcharter.suit.heat_below.suit", heat()));
            }
        }
    }

    /** What the ground of the hot layer asks of a suit. */
    private static int heat() {
        return DepthRatings.forLayer(LAYER)
                .map(row -> row.of(RatingAxis.HEAT))
                .orElseThrow(() -> new IllegalStateException("layer " + LAYER + " is built and asks nothing"));
    }

    private static boolean isOverIt(ServerLevel level, ServerPlayer player) {
        Optional<Zones.Zone> zone = Zones.of(level, player.getBlockY());
        return zone.isPresent() && zone.get().layer() == LAYER - 1 && zone.get().index() == Zones.count(LAYER - 1) - 1;
    }
}
