package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractActions;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminal;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractView;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonySpawns;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.terminal.TerminalAction;
import io.github.pkeppeler.deepcharter.terminal.TerminalActions;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeatures;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.wreck.WreckEvents;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/**
 * What the Haul Road's arrival needs besides its Moles (#2201, ADR 0213): the road head's way straight to town, and the
 * words for what goes wrong before the town has power. A player who skips the road is put by the hangar, where
 * {@link MoleIssue} issues them a full Mole as it does in a world with no road.
 */
public final class RoadArrival {
    /** Where a player who skips the road is put, from the hangar anchor: outside the bay's door, on its east side. */
    private static final BlockPos BY_THE_BAY = new BlockPos(11, 0, -1);

    /** West: into the bay. */
    private static final float FACING_THE_BAY = 90f;

    private RoadArrival() {}

    static void register() {
        TerminalFeatures.register(ContractTerminal.TYPE, ContractView.STREAM_CODEC, RoadArrival::view);
        TerminalActions.register(ContractTerminal.TYPE, ContractActions.REPORT_STRAIGHT, RoadArrival::reportStraight);
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, player, alive) -> {
            if (!alive) {
                respawnedInTheDark(player);
            }
        });
        WreckEvents.WRECKED.register(RoadArrival::wreckedInTheDark);
    }

    /**
     * The charter is read now, not taken from the request: the view after the press that signs a player on must already
     * offer the way.
     */
    private static ContractView view(
            MinecraftServer server, ServerPlayer player, Optional<Charter> before, BlockPos pos) {
        return new ContractView(offers(server, player, Charters.readableCharterOf(server, player.getUUID()), pos));
    }

    /** Whether the terminal at {@code pos} offers {@code player} the way to town. Never throws. */
    private static boolean offers(
            MinecraftServer server, ServerPlayer player, Optional<Charter> charter, BlockPos pos) {
        return charter.isPresent()
                && HaulRoad.of(server)
                        .filter(road -> road.terminal().pos().equals(pos))
                        .isPresent()
                && HangarData.readable(server)
                        .map(data -> data.isDue(player.getUUID()))
                        .orElse(false);
    }

    private static Optional<Component> reportStraight(TerminalAction.Context context) {
        MinecraftServer server = context.server();
        ServerPlayer player = context.player();
        Optional<BlockPos> hangar = Colony.anchor(server, ColonyAnchor.HANGAR);
        if (context.charter().isEmpty()) {
            return Optional.of(Component.translatable("deepcharter.hangar.refusal.report_unsigned"));
        }
        if (hangar.isEmpty() || !offers(server, player, context.charter(), context.pos())) {
            boolean has = HangarData.readable(server)
                    .map(data -> !data.isDue(player.getUUID()))
                    .orElse(false);
            return Optional.of(Component.translatable(
                    has
                            ? "deepcharter.hangar.refusal.report_has_mole"
                            : "deepcharter.hangar.refusal.report_elsewhere"));
        }
        toTown(
                server,
                player,
                () -> player.sendSystemMessage(Component.translatable(
                        dark(server) ? "deepcharter.hangar.reported_dark" : "deepcharter.hangar.reported")));
        return Optional.empty();
    }

    /**
     * Puts {@code player} by the hangar's bay and runs {@code then}, some ticks later. The town may be out of sight of
     * them: its chunk is loaded first, off the server thread, with a ticket that lapses. Neither happens if they are
     * dead or gone by then.
     */
    public static void toTown(MinecraftServer server, ServerPlayer player, Runnable then) {
        Optional<BlockPos> hangar = Colony.anchor(server, ColonyAnchor.HANGAR);
        if (hangar.isEmpty()) {
            return;
        }
        ServerLevel level = server.overworld();
        BlockPos wanted = hangar.get().offset(BY_THE_BAY);
        UUID id = player.getUUID();
        var _ = level.getChunkSource()
                .addTicketAndLoadWithRadius(TicketType.SPAWN_SEARCH, ChunkPos.containing(wanted), 2)
                .thenAcceptAsync(
                        loaded -> {
                            if (server.getPlayerList().getPlayer(id) == player
                                    && player.isAlive()
                                    && stand(server, level, player, wanted)) {
                                then.run();
                            }
                        },
                        server);
    }

    /** Stands {@code player} by {@code wanted}, whose chunk is loaded; false where there is no room. */
    private static boolean stand(MinecraftServer server, ServerLevel level, ServerPlayer player, BlockPos wanted) {
        Optional<Vec3> spot = ColonySpawns.spotBy(level, wanted)
                .or(() -> Colony.anchor(server, ColonyAnchor.CONTINUITY_OFFICE)
                        .flatMap(office -> ColonySpawns.spotBy(level, office)));
        if (spot.isEmpty()) {
            return false;
        }
        player.closeContainer();
        player.stopRiding();
        Vec3 at = spot.get();
        player.teleportTo(level, at.x, at.y, at.z, Set.of(), FACING_THE_BAY, 0f, false);
        return true;
    }

    /**
     * A death on the road or in the dark town: the way on is told, since nothing in the dark shows it. It follows the
     * Mole: down the road for one from the pool, else the hangar, where a Mole still to be issued is put too.
     */
    private static void respawnedInTheDark(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        if (HaulRoad.of(server).isEmpty() || !Charters.isReadable(server)) {
            return;
        }
        boolean signed = Charters.readableCharterOf(server, player.getUUID()).isPresent();
        if (signed && SpareFuel.onTheRoad(player)) {
            player.sendSystemMessage(Component.translatable("deepcharter.hangar.road_way_back"));
        } else if (dark(server)) {
            String way = !signed
                    ? "deepcharter.hangar.road_way_back_unsigned"
                    : moleInTheHangar(server, player)
                            ? "deepcharter.hangar.mole_in_hangar"
                            : "deepcharter.hangar.town_dark";
            player.sendSystemMessage(Component.translatable(way));
        }
    }

    /** Whether the Mole of {@code player} is, or will be put, in the hangar; an unloaded one is not said to be. */
    private static boolean moleInTheHangar(MinecraftServer server, ServerPlayer player) {
        Optional<HangarData> data = HangarData.readable(server);
        if (data.isEmpty()) {
            return false;
        }
        if (data.get().isDue(player.getUUID())) {
            return true;
        }
        Optional<BlockPos> hangar = Colony.anchor(server, ColonyAnchor.HANGAR);
        return data.get()
                .slotOf(player.getUUID())
                .flatMap(slot -> Hangar.podOf(server, slot.pod()))
                .filter(mole -> hangar.filter(
                                anchor -> mole.blockPosition().closerThan(anchor, HangarTuning.DEFAULT.bayRadius() + 4))
                        .isPresent())
                .isPresent();
    }

    /** The hangar is dead until the town has power, so its pilot is told what starts it. */
    private static void wreckedInTheDark(PodEntity pod) {
        if (!(pod.level() instanceof ServerLevel level) || !dark(level.getServer())) {
            return;
        }
        MinecraftServer server = level.getServer();
        HangarData.readable(server)
                .flatMap(data -> data.slotHolding(pod.getUUID()))
                .map(slot -> server.getPlayerList().getPlayer(slot.player()))
                .ifPresent(owner ->
                        owner.sendSystemMessage(Component.translatable("deepcharter.hangar.wreck_in_the_dark")));
    }

    /** True in a world with a Haul Road whose town has no power yet. */
    private static boolean dark(MinecraftServer server) {
        TownPower power = TownPower.get(server);
        return HaulRoad.of(server).isPresent() && power.isReadable() && !power.powered();
    }
}
