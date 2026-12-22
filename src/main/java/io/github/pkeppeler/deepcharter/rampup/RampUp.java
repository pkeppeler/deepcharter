package io.github.pkeppeler.deepcharter.rampup;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.terminal.TerminalEvents;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeEvents;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.Entity;

/**
 * Records each {@link RampUpMark} once for each player, at their own play time, and writes it to the server log. The
 * time is vanilla's play-time statistic of this world: it stops while they are offline and survives death, relogging
 * and restarts. It listens to the events of the features that own each deed, so no feature calls this one. Nothing
 * here is sent to a client.
 *
 * <p>Every callback is on a gameplay path, so none of them throws: unreadable saved data is logged once and skipped.
 */
public final class RampUp {
    private RampUp() {}

    static void init() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> seen(handler.getPlayer()));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> seen(handler.getPlayer()));
        ServerLifecycleEvents.SERVER_STOPPING.register(
                server -> server.getPlayerList().getPlayers().forEach(RampUp::seen));
        PodEvents.AFTER_TICK.register(PodEvents.OBSERVE, RampUp::onPodTick);
        PodEvents.BORED.register(pod -> {
            if (pod.getControllingPassenger() instanceof ServerPlayer pilot) {
                reached(pilot, RampUpMark.DIG);
            }
        });
        TerminalEvents.ACTED.register((server, type, player, action) -> {
            // Not a work order's delivery: it succeeds for any part of a round and pays only when the round completes.
            if (type == TerminalTypes.ORE_PROCESSOR
                    && (action.equals(OreProcessor.SELL_CARGO) || action.equals(OreProcessor.SELL_INVENTORY))) {
                reached(player, RampUpMark.SALE);
            }
        });
        UpgradeEvents.BOUGHT.register((server, player, pod, track, tier) -> reached(player, RampUpMark.UPGRADE));
    }

    /** The player's play time in this world, in ticks. */
    static long playTime(ServerPlayer player) {
        return player.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME));
    }

    /** {@code ticks} as minutes and seconds, such as {@code 12:05}. */
    static String clock(long ticks) {
        long seconds = ticks / 20;
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    private static void onPodTick(PodEntity pod) {
        if (pod.tickCount % RampUpTuning.DEFAULT.pollTicks() != 0) {
            return;
        }
        boolean inLayer = LayerChain.layerAt(pod.level(), pod.getBlockY()).isPresent();
        for (Entity passenger : pod.getPassengers()) {
            if (passenger instanceof ServerPlayer player) {
                if (player == pod.getControllingPassenger()) {
                    reached(player, RampUpMark.POD);
                }
                if (inLayer) {
                    reached(player, RampUpMark.DIVE);
                }
            }
        }
    }

    /** Keeps the player's row current: their name and play time, and a new row for a player never seen. */
    private static void seen(ServerPlayer player) {
        RampUpData data = RampUpData.get(player.level().getServer());
        if (data.isReadable()) {
            data.put(current(data, player));
        }
    }

    private static void reached(ServerPlayer player, RampUpMark mark) {
        // A creative or spectator player is testing, not playing (m2-rules), and must not spoil their own row.
        if (!player.gameMode.isSurvival()) {
            return;
        }
        RampUpData data = RampUpData.get(player.level().getServer());
        if (!data.isReadable()) {
            return;
        }
        // Asked every poll of everyone aboard a pod, so the usual answer, nothing new, costs one lookup.
        Optional<RampUpData.Entry> saved = data.entry(player.getUUID());
        if (saved.isPresent() && (!saved.get().measured() || saved.get().marks().containsKey(mark))) {
            return;
        }
        RampUpData.Entry entry = current(data, player);
        if (!entry.measured()) {
            data.put(entry);
            return;
        }
        Map<RampUpMark, Long> marks = new EnumMap<>(RampUpMark.class);
        marks.putAll(entry.marks());
        marks.put(mark, entry.played());
        data.put(new RampUpData.Entry(entry.player(), entry.name(), true, entry.played(), marks));
        DeepCharter.LOGGER.info(
                "Ramp-up: {} reached first {} at {} of play time",
                entry.name(),
                mark.getSerializedName(),
                clock(entry.played()));
    }

    /**
     * The player's row with their name and play time of now, not yet saved. A player with no row who has already
     * played here did so before anything timed them, so their new row is not measured.
     */
    private static RampUpData.Entry current(RampUpData data, ServerPlayer player) {
        long played = playTime(player);
        return data.entry(player.getUUID())
                .map(entry -> new RampUpData.Entry(
                        entry.player(), player.getScoreboardName(), entry.measured(), played, entry.marks()))
                .orElseGet(() -> new RampUpData.Entry(
                        player.getUUID(), player.getScoreboardName(), played == 0, played, Map.of()));
    }
}
