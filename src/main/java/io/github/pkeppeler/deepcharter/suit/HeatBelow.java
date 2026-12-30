package io.github.pkeppeler.deepcharter.suit;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.outpost.DepthRatings;
import io.github.pkeppeler.deepcharter.outpost.RatingAxis;
import io.github.pkeppeler.deepcharter.pod.HardRockTuning;
import io.github.pkeppeler.deepcharter.pod.HotRock;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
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

    private static final int EVERY_TICKS = 20;

    private HeatBelow() {}

    static void init() {
        ServerTickEvents.END_LEVEL_TICK.register(HeatBelow::tick);
    }

    private static void tick(ServerLevel level) {
        if (level.getGameTime() % EVERY_TICKS != 0 || LayerChain.layerCount(level) < HotRock.LAYER) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            if (isOverIt(level, player) && ReadMarks.isReadable(player) && !ReadMarks.isRead(player, TOLD_MARK)) {
                ReadMarks.mark(player, TOLD_MARK);
                player.sendSystemMessage(Component.translatable(
                        "deepcharter.suit.heat_below.pod",
                        lavaTimes(),
                        podLine(player.getVehicle() instanceof PodEntity pod ? Optional.of(pod) : Optional.empty())));
                player.sendSystemMessage(suitLine(player));
            }
        }
    }

    /**
     * What {@code pod} lacks for the hot rock below, in the words of the upgrade terminal, or that it lacks
     * nothing.
     */
    private static Component podLine(Optional<PodEntity> pod) {
        int radiator = ComponentTrack.RADIATOR.maxTier();
        int drill = HardRockTuning.DEFAULT.scoriaTier();
        if (pod.isEmpty()) {
            return line("no_pod", radiator, drill);
        }
        int cap = pod.get().chassis().cap(ComponentTrack.RADIATOR);
        boolean cool = PodComponents.effectiveTier(pod.get(), ComponentTrack.RADIATOR) >= radiator;
        boolean sharp = PodComponents.effectiveTier(pod.get(), ComponentTrack.DRILL) >= drill;
        if (cap < radiator) {
            Component roomier = HotRock.roomierPod();
            return sharp ? line("too_small", radiator, roomier) : line("too_small_drill", radiator, roomier, drill);
        }
        if (cool && sharp) {
            return line("fitted");
        }
        if (!cool && !sharp) {
            return line("needs_both", radiator, drill);
        }
        return cool ? line("needs", drill, line("drill")) : line("needs", radiator, line("radiator"));
    }

    /** What the ground asks of the player's suit and what theirs has: a rating is a tier of the suit's heat track. */
    private static Component suitLine(ServerPlayer player) {
        int held = Versioned.readable(player, SuitRegistry.TRACKS)
                .orElse(SuitTracks.STOCK)
                .tier(SuitTrack.HEAT);
        int asked = heat();
        return held >= asked
                ? line("suit_fitted", asked)
                : line("suit", asked, held, Component.translatable("hud.deepcharter.suit.track.heat"));
    }

    private static Component line(String name, Object... with) {
        return Component.translatable("deepcharter.suit.heat_below." + name, with);
    }

    /** How many times as fast as here lava burns a hull below, as the line says it. */
    // test-seam: the client test lays out the lines with the figures a player reads
    public static int lavaTimes() {
        return Math.round(LayerTuning.DEFAULT.lavaTimes(HotRock.LAYER, Float.MAX_VALUE));
    }

    /** What the ground of the hot layer asks of a suit. */
    // test-seam: the client test lays out the suit's line with the heat a player is told
    public static int heat() {
        return DepthRatings.forLayer(HotRock.LAYER)
                .map(row -> row.of(RatingAxis.HEAT))
                .orElseThrow(() -> new IllegalStateException("layer " + HotRock.LAYER + " is built and asks nothing"));
    }

    private static boolean isOverIt(ServerLevel level, ServerPlayer player) {
        Optional<Zones.Zone> zone = Zones.of(level, player.getBlockY());
        return zone.isPresent()
                && zone.get().layer() == HotRock.LAYER - 1
                && zone.get().index() == Zones.count(HotRock.LAYER - 1) - 1;
    }
}
