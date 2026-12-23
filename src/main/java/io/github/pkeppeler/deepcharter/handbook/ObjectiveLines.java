package io.github.pkeppeler.deepcharter.handbook;

import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Sends each player their {@link ObjectiveLine} when it changes (ADR 0208). */
public final class ObjectiveLines {
    /** What each player was last sent. */
    private static final Map<UUID, Optional<ObjectiveLine>> SENT = new HashMap<>();

    /** The layout's dig yard, read once a server run. */
    private static Optional<ColonyLayout.DigYard> digYard = Optional.empty();

    private static boolean digYardRead;

    private ObjectiveLines() {}

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(ObjectivePayload.TYPE, ObjectivePayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ObjectiveTogglePayload.TYPE, ObjectiveTogglePayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(ObjectiveTogglePayload.TYPE, (payload, context) -> {
            toggle(context.server(), context.player());
            send(context.server(), context.player());
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (ObjectiveMemory.of(handler.getPlayer()).hidden()) {
                sayHidden(handler.getPlayer());
            }
        });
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

    /**
     * Hides the line, or shows it again. It stays hidden over what it would say next, and over a relog. A player with
     * no line has nothing to hide.
     */
    // test-seam: the server test presses the key's path for a mock player
    public static void toggle(MinecraftServer server, ServerPlayer player) {
        boolean hidden = ObjectiveMemory.of(player).hidden();
        if (!hidden && ObjectiveLine.of(server, player).isEmpty()) {
            return;
        }
        ObjectiveMemory.change(player, memory -> memory.withHidden(!hidden));
        if (!hidden) {
            sayHidden(player);
        }
    }

    private static void sayHidden(ServerPlayer player) {
        player.sendOverlayMessage(Component.translatable(
                "deepcharter.objective_hidden", Component.keybind("key.deepcharter.transmission_dismiss")));
    }

    /** The line to show {@code player}: none while they have hidden it. */
    // test-seam: the server test reads what a mock player would be sent
    public static Optional<ObjectiveLine> shownTo(MinecraftServer server, ServerPlayer player) {
        return ObjectiveMemory.of(player).hidden() ? Optional.empty() : ObjectiveLine.of(server, player);
    }

    /**
     * Keeps what the line needs to remember of {@code player}: what they have done with a pod, and where their Mole
     * is.
     */
    // test-seam: the server test observes a mock player within one tick
    public static void observe(MinecraftServer server, ServerPlayer player) {
        ObjectiveMemory.change(player, memory -> {
            ObjectiveMemory next = memory;
            if (player.getVehicle() instanceof PodEntity pod && pod.getControllingPassenger() == player) {
                next = pod.flying() ? next.withFlown() : next;
                next = pod.drilling() ? next.withDrilled() : next;
            }
            Optional<PodEntity> mole = HangarData.readable(server)
                    .flatMap(data -> data.slotOf(player.getUUID()))
                    .flatMap(slot -> Hangar.podOf(server, slot.pod()));
            if (mole.isPresent()) {
                next = next.withMoleAt(
                        GlobalPos.of(mole.get().level().dimension(), mole.get().blockPosition()));
            }
            return next;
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
        observe(server, player);
        Optional<ObjectiveLine> line = shownTo(server, player);
        if (!line.equals(SENT.put(player.getUUID(), line))) {
            ServerPlayNetworking.send(player, new ObjectivePayload(line));
        }
    }
}
