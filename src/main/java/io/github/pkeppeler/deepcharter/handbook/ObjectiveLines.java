package io.github.pkeppeler.deepcharter.handbook;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Sends each player their {@link ObjectiveLine} when it changes (ADR 0208). */
public final class ObjectiveLines {
    /** This far from where they were first seen, in blocks on the level, a player has walked. */
    private static final double WALKED = 4;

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
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, player, alive) -> {
            if (!alive) {
                respawned(player.level().getServer(), player);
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
     * Tells a player who respawns with their Mole wrecked, once for that wreck, that the hangar console sells a tug
     * (#2269): only when the line says so too ({@link ObjectiveLine#tugOffer}).
     */
    private static void respawned(MinecraftServer server, ServerPlayer player) {
        if (ObjectiveMemory.readable(player)
                        .filter(memory -> !memory.toldOfTug())
                        .isEmpty()
                || !Charters.isReadable(server)) {
            return;
        }
        ObjectiveLine.tugOffer(server, player).ifPresent(line -> {
            player.sendSystemMessage(line);
            ObjectiveMemory.change(player, memory -> memory.withToldOfTug(true));
        });
    }

    /**
     * Keeps what the line needs to remember of {@code player}: what they have done with a pod, whether they have
     * walked, where their Mole is, and whether the wreck they were told about is still one.
     */
    // test-seam: the server test observes a mock player within one tick
    public static void observe(MinecraftServer server, ServerPlayer player) {
        ObjectiveMemory.change(player, memory -> {
            ObjectiveMemory next = memory;
            if (player.getVehicle() instanceof PodEntity pod && pod.getControllingPassenger() == player) {
                next = pod.flying() ? next.withFlown() : next;
                next = pod.drilling() ? next.withDrilled() : next;
            }
            Optional<PodEntity> mole = Hangar.moleOf(server, player.getUUID());
            if (mole.isPresent()) {
                next = next.withMoleAt(
                        GlobalPos.of(mole.get().level().dimension(), mole.get().blockPosition()));
                next = scanner(server, mole.get(), next);
            }
            next = walking(player, next);
            // Restored or gone: a later wreck is told of again.
            Optional<HangarData> hangar = HangarData.readable(server);
            if (next.toldOfTug()
                    && hangar.isPresent()
                    && hangar.get()
                            .slotOf(player.getUUID())
                            .filter(HangarData.Slot::wrecked)
                            .isEmpty()) {
                next = next.withToldOfTug(false);
            }
            return next;
        });
    }

    /**
     * Which Mole has had a scanner. A part bought for another charter does nothing, so it does not count. A bare Mole
     * in a charter with a scanner on a bigger pod counts too: that is where its scanner went, in a world whose memory
     * was saved before this was kept. A scanner on another Mole does not (#2284: each pilot buys their own).
     */
    private static ObjectiveMemory scanner(MinecraftServer server, PodEntity mole, ObjectiveMemory memory) {
        Optional<UUID> pod = Optional.of(mole.getUUID());
        if (PodComponents.effectiveTier(mole, ComponentTrack.SCANNER) > 0) {
            return memory.withScannedMole(pod);
        }
        if (PodComponents.partOf(mole, ComponentTrack.SCANNER).isPresent()) {
            return memory.scannedMole().equals(pod) ? memory.withScannedMole(Optional.empty()) : memory;
        }
        return biggerPodHasScanner(server, mole) ? memory.withScannedMole(pod) : memory;
    }

    private static boolean biggerPodHasScanner(MinecraftServer server, PodEntity mole) {
        Optional<HangarData> hangar = HangarData.readable(server);
        return PodComponents.ownerCharter(mole)
                .flatMap(charter -> hangar.map(data -> data.held(charter.id())))
                .orElse(Set.of())
                .stream()
                .flatMap(id -> Hangar.podOf(server, id).stream())
                .anyMatch(pod -> !pod.chassis().isTug()
                        && !pod.chassis().equals(Chassis.MOLE)
                        && PodComponents.effectiveTier(pod, ComponentTrack.SCANNER) > 0);
    }

    private static ObjectiveMemory walking(ServerPlayer player, ObjectiveMemory memory) {
        if (memory.walked()) {
            return memory;
        }
        if (player.getVehicle() != null) {
            return memory.withWalked();
        }
        GlobalPos here = GlobalPos.of(player.level().dimension(), player.blockPosition());
        Optional<GlobalPos> from = memory.walkFrom().filter(start -> start.dimension() == here.dimension());
        if (from.isEmpty()) {
            return memory.withWalkFrom(here);
        }
        BlockPos start = from.get().pos();
        return Math.hypot(here.pos().getX() - start.getX(), here.pos().getZ() - start.getZ()) >= WALKED
                ? memory.withWalked()
                : memory;
    }

    /** The middle of the striped dig yard, a ground block; empty before the colony is built, or where it has none. */
    public static Optional<BlockPos> digGround(MinecraftServer server) {
        return Colony.placed(server).flatMap(colony -> digYard(server).map(yard -> yard.middle(colony.center())));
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
