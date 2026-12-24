package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.waypoint.Waypoints;
import io.github.pkeppeler.deepcharter.wreck.WreckEvents;
import io.github.pkeppeler.deepcharter.wreck.WreckSightings;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Tells each player where their own wrecked Mole lies (#2262), and nobody else: the Mole whose place they hold ({@link
 * HangarData.Slot}), from the moment it is a wreck until it is restored, scrapped, written off or home in the console's
 * reach. A pod that is not their Mole (a Prospector, a Badger, a tug) is the crew's and is never marked.
 *
 * <p>The place is the live pod's while it is loaded and the last sighting otherwise ({@link WreckSightings}), so no
 * chunk is loaded to look. It is checked every {@link #CHECK_TICKS} and at once after a wreck or a restore, and sent
 * only when it differs from what the player holds. Never throws: unreadable records mark nothing.
 */
public final class WreckMarkers {
    private static final int CHECK_TICKS = 10;

    /** What each online player's client holds, server thread only. A player with no entry holds nothing. */
    private static final Map<UUID, WreckMarkerPayload> SENT = new HashMap<>();

    private static final WreckMarkerPayload NONE = new WreckMarkerPayload(Optional.empty(), true);

    private static boolean changed;

    private WreckMarkers() {}

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(WreckMarkerPayload.TYPE, WreckMarkerPayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(WreckMarkerTogglePayload.TYPE, WreckMarkerTogglePayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(
                WreckMarkerTogglePayload.TYPE, (payload, context) -> toggle(context.server(), context.player()));
        WreckEvents.WRECKED.register(pod -> changed = true);
        WreckEvents.RESTORED.register(pod -> changed = true);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            SENT.remove(handler.getPlayer().getUUID());
            changed = true;
        });
        ServerPlayConnectionEvents.DISCONNECT.register(
                (handler, server) -> SENT.remove(handler.getPlayer().getUUID()));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (changed || server.getTickCount() % CHECK_TICKS == 0) {
                changed = false;
                check(server);
            }
        });
        // A wreck towed while loaded and still loaded at the stop has had no unload to note its new place.
        ServerLifecycleEvents.SERVER_STOPPING.register(WreckMarkers::noteLoaded);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> SENT.clear());
    }

    /** Sends every online player what differs from what they hold. Server thread. */
    // test-seam: tests check a swapped-in record within its tick
    public static void check(MinecraftServer server) {
        server.getPlayerList().getPlayers().forEach(player -> tell(server, player));
    }

    private static void tell(MinecraftServer server, ServerPlayer player) {
        // A client that has not announced the channel yet is asked again at the next check.
        if (!ServerPlayNetworking.canSend(player, WreckMarkerPayload.TYPE)) {
            return;
        }
        Optional<UUID> wreck = wreckOf(server, player.getUUID());
        WreckMarkerPayload now = wreck.flatMap(pod -> spotFor(server, pod)
                        .map(spot -> new WreckMarkerPayload(Optional.of(spot), !isHidden(server, pod))))
                .orElse(NONE);
        // One the player has hidden, or that is home, is nothing to be led to.
        Waypoints.seeWreck(
                player,
                wreck.flatMap(pod -> WreckSightings.find(server, pod)).map(WreckSightings.Sighting::wreck),
                now.spot().isPresent() && now.shown());
        if (!now.equals(SENT.getOrDefault(player.getUUID(), NONE))) {
            ServerPlayNetworking.send(player, now);
            SENT.put(player.getUUID(), now);
        }
    }

    /** Hides the marker of {@code player}'s wrecked Mole, or shows it again. It holds for that wreck. */
    // test-seam: the server test flips the switch for a mock player
    public static void toggle(MinecraftServer server, ServerPlayer player) {
        wreckOf(server, player.getUUID())
                // Looked up first, which notes a loaded wreck that has no sighting yet to hold the choice.
                .filter(pod -> spotFor(server, pod).isPresent())
                .ifPresent(pod -> {
                    WreckSightings.toggleHidden(server, pod);
                    check(server);
                });
    }

    private static boolean isHidden(MinecraftServer server, UUID pod) {
        return WreckSightings.find(server, pod)
                .map(WreckSightings.Sighting::hidden)
                .orElse(false);
    }

    /** The pod of {@code player}'s Mole while it is a wreck. */
    private static Optional<UUID> wreckOf(MinecraftServer server, UUID player) {
        return HangarData.readable(server)
                .flatMap(data -> data.slotOf(player))
                .filter(HangarData.Slot::wrecked)
                .map(HangarData.Slot::pod);
    }

    /** Where to mark the wreck {@code wreck}; empty when it is home, or nowhere on record. */
    private static Optional<WreckMarkerPayload.Spot> spotFor(MinecraftServer server, UUID wreck) {
        // A loaded wreck's place is noted as it is now, for when it unloads.
        Hangar.podOf(server, wreck).ifPresent(pod -> {
            if (pod.level() instanceof ServerLevel level) {
                WreckSightings.note(level, pod);
            }
        });
        return Hangar.wreckPosition(server, wreck).flatMap(where -> {
            ServerLevel level = server.getLevel(where.dimension());
            return level == null ? Optional.empty() : spot(server, level, where.pos());
        });
    }

    /** The spot of a wreck at {@code pos}; empty when it is home. */
    private static Optional<WreckMarkerPayload.Spot> spot(MinecraftServer server, ServerLevel level, BlockPos pos) {
        boolean home = level == server.overworld()
                && Hangar.consolePos(server)
                        .filter(console -> Hangar.isHome(console, Vec3.atBottomCenterOf(pos)))
                        .isPresent();
        return home
                ? Optional.empty()
                : Optional.of(new WreckMarkerPayload.Spot(pos.getX(), Depth.of(level, pos.getY()), pos.getZ()));
    }

    /** Notes where every loaded wreck of a player lies now, for after the server stops. */
    // test-seam: the server test stops nothing, so it calls what the stop does
    public static void noteLoaded(MinecraftServer server) {
        HangarData.readable(server)
                .ifPresent(data -> data.state().moles().stream()
                        .filter(HangarData.Slot::wrecked)
                        .forEach(slot -> Hangar.podOf(server, slot.pod()).ifPresent(pod -> {
                            if (pod.level() instanceof ServerLevel level) {
                                WreckSightings.note(level, pod);
                            }
                        })));
    }
}
