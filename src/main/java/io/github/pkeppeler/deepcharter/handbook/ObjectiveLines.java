package io.github.pkeppeler.deepcharter.handbook;

import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Sends each player their {@link ObjectiveLine} when it changes (ADR 0208). */
final class ObjectiveLines {
    /** What each player was last sent. */
    private static final Map<UUID, Optional<ObjectiveLine>> SENT = new HashMap<>();

    /** The layout's dig yard, read once a server run. */
    private static Optional<ColonyLayout.DigYard> digYard = Optional.empty();

    private static boolean digYardRead;

    private ObjectiveLines() {}

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(ObjectivePayload.TYPE, ObjectivePayload.CODEC);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % HandbookTuning.DEFAULT.triggerPollTicks() == 0) {
                server.getPlayerList().getPlayers().forEach(player -> send(server, player));
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register(
                (handler, server) -> SENT.remove(handler.getPlayer().getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            SENT.clear();
            digYardRead = false;
        });
    }

    static Optional<ColonyLayout.DigYard> digYard(MinecraftServer server) {
        if (!digYardRead) {
            digYard = ColonyLayout.read(server).digYard();
            digYardRead = true;
        }
        return digYard;
    }

    private static void send(MinecraftServer server, ServerPlayer player) {
        if (!ServerPlayNetworking.canSend(player, ObjectivePayload.TYPE)) {
            return;
        }
        Optional<ObjectiveLine> line = ObjectiveLine.of(server, player);
        if (!line.equals(SENT.put(player.getUUID(), line))) {
            ServerPlayNetworking.send(player, new ObjectivePayload(line));
        }
    }
}
