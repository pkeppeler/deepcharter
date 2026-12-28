package io.github.pkeppeler.deepcharter.rampup;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.start.LaterStart;
import io.github.pkeppeler.deepcharter.terminal.TerminalEvents;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeEvents;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.LongStream;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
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
        ServerPlayerEvents.LEAVE.register(RampUp::seen);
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

    /** Takes everyone seen so far out of the figures: this world was started late, so its opening is not one. */
    public static void leaveOut(MinecraftServer server) {
        RampUpData data = RampUpData.get(server);
        if (data.isReadable()) {
            data.entries().forEach(entry -> data.put(entry.unmeasured()));
        }
    }

    /** Whether anybody in this world has reached a mark. True when it cannot be told. */
    public static boolean anyMark(MinecraftServer server) {
        RampUpData data = RampUpData.get(server);
        return !data.isReadable()
                || data.entries().stream().anyMatch(entry -> !entry.marks().isEmpty());
    }

    /** The longest anybody has played in this world, who has left included, in ticks. 0 when it cannot be told. */
    public static long longestPlayed(MinecraftServer server) {
        RampUpData data = RampUpData.get(server);
        // A row is written as its player joins, leaves or reaches a mark, so who is here now is asked.
        return LongStream.concat(
                        data.isReadable()
                                ? data.entries().stream().mapToLong(RampUpData.Entry::played)
                                : LongStream.empty(),
                        server.getPlayerList().getPlayers().stream().mapToLong(RampUp::playTime))
                .max()
                .orElse(0);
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
        data.put(entry.withMark(mark));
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
        boolean late = LaterStart.began(player.level().getServer());
        return data.entry(player.getUUID())
                .map(entry -> entry.seenAs(player.getScoreboardName(), played))
                .orElseGet(() -> new RampUpData.Entry(
                        player.getUUID(), player.getScoreboardName(), played == 0 && !late, played, Map.of()));
    }
}
