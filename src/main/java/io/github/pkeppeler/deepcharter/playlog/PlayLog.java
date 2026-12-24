package io.github.pkeppeler.deepcharter.playlog;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.Income;
import io.github.pkeppeler.deepcharter.economy.Payment;
import io.github.pkeppeler.deepcharter.economy.Price;
import io.github.pkeppeler.deepcharter.economy.Refund;
import io.github.pkeppeler.deepcharter.handbook.HandbookTriggers;
import io.github.pkeppeler.deepcharter.hangar.HangarEvents;
import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.market.MarketEvents;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodReason;
import io.github.pkeppeler.deepcharter.pod.Pods;
import io.github.pkeppeler.deepcharter.repair.RepairEvents;
import io.github.pkeppeler.deepcharter.terminal.TerminalEvents;
import io.github.pkeppeler.deepcharter.wreck.WreckEvents;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.storage.LevelResource;
import org.jspecify.annotations.Nullable;

/**
 * Writes the play log (#2317, ADR 0231). This class hears the events of the features that own each deed and hands each
 * to {@link Dives}, {@link Losses}, {@code CharterData} or {@link Sessions}, and once each {@link
 * PlayLogTuning#pollTicks} it has the dives, the losses and the sessions looked at again. Nothing runs for a block
 * or for an entity on a tick.
 *
 * <p>Every callback is on a gameplay path, so none of them throws.
 */
public final class PlayLog {
    static final String FILE_NAME = "deepcharter-playlog.jsonl";

    /** After every other end-of-tick listener, so that what one of them charges is written before anything else is. */
    private static final Identifier LAST = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "play_log");

    private static final Set<String> FAILED = new HashSet<>();

    private static @Nullable PlayLogFile file;
    private static @Nullable ServerPlayer actor;

    private PlayLog() {}

    static void init() {
        // Before the server has started, so that what is made as the world comes up is logged too.
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            FAILED.clear();
            file = new PlayLogFile(path(server), PlayLogTuning.DEFAULT.maxBytes());
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(PlayLog::stopping);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            file = null;
        });
        ServerPlayConnectionEvents.JOIN.register(
                (handler, sender, server) -> guard("join", () -> Sessions.join(server, handler.getPlayer())));
        // Fabric does not promise the server thread here.
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                server.execute(() -> guard("leave", () -> Sessions.leave(server, handler.getPlayer()))));
        ServerTickEvents.END_SERVER_TICK.addPhaseOrdering(Event.DEFAULT_PHASE, LAST);
        ServerTickEvents.END_SERVER_TICK.register(
                LAST,
                server -> guard("tick", () -> {
                    if (server.getTickCount() % PlayLogTuning.DEFAULT.pollTicks() == 0) {
                        poll(server);
                    }
                }));
        dives();
        losses();
        writeOffs();
    }

    /** The server is stopping: writes the line of each session still running. The server does this itself. */
    // test-seam: a test cannot stop the server it runs on
    public static void stopping(MinecraftServer server) {
        guard("stop", () -> {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                Sessions.leave(server, player);
            }
            state(server).ifPresent(state -> Holds.writeOutsideDives(server, state));
        });
    }

    private static void dives() {
        PodEvents.HULL_LOST.register((pod, cause, amount) -> guard("hull", () -> Dives.hullLost(pod, cause, amount)));
        MarketEvents.SELLING.register((server, pods) -> guard("sale", () -> Dives.selling(server, pods)));
        MarketEvents.TAKEN.register(
                (server, pods, why, paid) -> guard("taken", () -> Dives.taken(server, pods, why, paid)));
        RepairEvents.TELEPORTED.register((server, pod) -> guard("teleport", () -> Dives.teleported(server, pod)));
    }

    private static void losses() {
        PodEvents.HULL_DEPLETED.register(pod -> guard("tug", () -> {
            // A tug leaves no wreck: it is lost here.
            if (pod.chassis().isTug()) {
                Losses.lost(pod);
            }
        }));
        WreckEvents.WRECKED.register(pod -> guard("wreck", () -> Losses.lost(pod)));
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> guard("unload", () -> {
            if (!(entity instanceof PodEntity pod)) {
                return;
            }
            Entity.RemovalReason reason = pod.getRemovalReason();
            // A command or the void, not the pod door: a chunk that unloads destroys nothing.
            if (reason != null && reason.shouldDestroy() && !Pods.writes(pod)) {
                pod(PodReason.DESTROYED, pod.chassis());
                podGone(pod);
            }
            if (reason == Entity.RemovalReason.DISCARDED) {
                Losses.scrapped(level.getServer(), pod.getUUID());
            }
        }));
        HangarEvents.RESTORED.register((server, player, pod) -> guard(
                "restore",
                () -> Losses.recovered(
                        server, pod.getUUID(), PlayLogData.Outcome.RESTORED, HangarPrices.restoring(pod.chassis()))));
    }

    /** A write-off gives up the wreck, whose chunk may not be loaded to be seen go. */
    private static void writeOffs() {
        TerminalEvents.ACTED.register((server, type, player, action) -> guard("write-off", () -> {
            if (action.equals(HangarTerminal.WRITE_OFF) || action.equals(HangarTerminal.CONFIRM_WRITE_OFF)) {
                Losses.writtenOff(server, player.getUUID());
            }
        }));
    }

    /**
     * Runs {@code deed} as {@code player}'s: money that moves inside it is theirs in the log. Null for money that
     * nobody
     * moved, such as a message's bonus, even inside another player's action.
     */
    public static <T> T acting(@Nullable ServerPlayer player, Supplier<T> deed) {
        ServerPlayer before = actor;
        actor = player;
        try {
            return deed.get();
        } finally {
            actor = before;
        }
    }

    /** Money has moved: only {@code CharterData}, where it moves, says so. */
    public static void accountMoved(Payment payment, long account, long debt, long accountChange, long debtChange) {
        guard("money", () -> {
            List<Line.Item> parts = payment.parts().stream()
                    .map(part -> new Line.Item(
                            part.entry().id().getPath(),
                            part.units(),
                            part.dollars(),
                            part.entry().dollars()))
                    .toList();
            // A refund can come inside another player's purchase, which is not theirs to be given.
            String way = switch (payment) {
                case Income income -> "in";
                case Price price -> "out";
                case Refund refund -> "refund";
            };
            ServerPlayer payer = payment instanceof Refund ? null : actor;
            Optional<PlayLogData.State> state =
                    payer == null ? Optional.empty() : state(payer.level().getServer());
            if (payer == null || state.isEmpty()) {
                write(new Line.Money(
                        Optional.empty(), Optional.empty(), way, parts, accountChange, debtChange, account, debt));
                return;
            }
            MinecraftServer server = payer.level().getServer();
            write(new Line.Money(
                    Optional.of(number(server, state.get(), payer.getUUID())),
                    Optional.of(minutesOf(playTime(payer))),
                    way,
                    parts,
                    accountChange,
                    debtChange,
                    account,
                    debt));
            // Bought, when a price was paid: what a loss costs is told by the loss and the way back.
            boolean bought = payment instanceof Price
                    && payment.parts().stream()
                            .noneMatch(
                                    part -> part.entry() instanceof Cost cost && cost.kind() == Cost.Kind.AFTER_LOSS);
            if (bought && payer.gameMode.isSurvival()) {
                Sessions.did(server, state.get(), payer.getUUID(), PlayLogData.Thing.PURCHASE, playTime(payer));
            }
        });
    }

    /** Writes that this world was started late: see {@link Line.Start}. */
    public static void startedAt(String stage, int crew, int minutes) {
        guard("later start", () -> write(new Line.Start(stage, crew, minutes)));
    }

    /** The log of the running world. */
    public static Path path(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve(FILE_NAME);
    }

    /** One look at the losses, the dives still out and who is piloting. The server does this itself. */
    // test-seam: a test plays a dive on one tick, with its own saved data, and looks when it has moved the pod
    public static void poll(MinecraftServer server) {
        Optional<PlayLogData.State> read = state(server);
        if (read.isEmpty()) {
            return;
        }
        PlayLogData.State state = read.get();
        // One failure is logged and the others are still looked at.
        for (PlayLogData.Loss loss : List.copyOf(state.losses.values())) {
            guard("tow", () -> Losses.towedHome(server, state, loss));
        }
        for (PlayLogData.Dive dive : List.copyOf(state.dives.values())) {
            guard("dive", () -> Dives.look(server, state, dive));
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            guard("start", () -> Dives.start(server, state, player));
            guard("session", () -> Sessions.look(server, state, player));
        }
    }

    static Optional<PlayLogData.State> state(MinecraftServer server) {
        return PlayLogData.get(server).readable();
    }

    /** The player's number, from 1 in the order they joined. */
    static int number(MinecraftServer server, PlayLogData.State state, UUID player) {
        if (!state.players.contains(player)) {
            state.players.add(player);
            PlayLogData.get(server).changed();
        }
        return state.players.indexOf(player) + 1;
    }

    /** A pod was made, removed or changed: only {@code Pods}, the door for pods, says so. */
    public static void pod(PodReason why, Chassis chassis) {
        guard("pod", () -> write(new Line.Pod(PlayLogData.word(why), chassis.id())));
    }

    /** A hold has gained or lost ore or finds: only {@code PodCargo}, where it happens, says so. */
    public static void holdMoved(PodEntity pod, HoldReason why, Map<String, Integer> change) {
        guard("hold", () -> {
            if (pod.level() instanceof ServerLevel level) {
                state(level.getServer())
                        .ifPresent(state ->
                                Holds.count(level.getServer(), state, pod.getUUID(), PlayLogData.word(why), change));
            }
        });
    }

    /** The pod of {@code id} has left the world: what its hold counted is told now. */
    public static void podGone(PodEntity pod) {
        guard("hold", () -> {
            if (pod.level() instanceof ServerLevel level) {
                state(level.getServer()).ifPresent(state -> Holds.write(level.getServer(), state, pod.getUUID()));
            }
        });
    }

    static void write(Line line) {
        if (file != null) {
            file.append(Line.write(line));
        }
    }

    /** The pod of {@code id} where it is loaded. */
    static Optional<PodEntity> find(MinecraftServer server, UUID id) {
        for (ServerLevel level : server.getAllLevels()) {
            // entity-query: a miss is harmless: the dive or the loss stays in the saved data for the next look
            if (level.getEntity(id) instanceof PodEntity pod) {
                return Optional.of(pod);
            }
        }
        return Optional.empty();
    }

    /** In the colony, or in an outpost's hall. */
    static boolean home(MinecraftServer server, PodEntity pod) {
        if (Colony.placed(server)
                .filter(colony -> HandbookTriggers.inColony(pod, colony))
                .isPresent()) {
            return true;
        }
        OutpostData outposts = OutpostData.get(server);
        return outposts.isReadable()
                && outposts.all().stream()
                        .anyMatch(outpost -> outpost.dimension() == pod.level().dimension()
                                && outpost.contains(pod.blockPosition()));
    }

    /** The zone {@code entity} is in, empty outside every zone. */
    static String zone(Entity entity) {
        return Zones.of(entity.level(), entity.getBlockY())
                .map(found -> found.id().getPath())
                .orElse("");
    }

    static long playTime(ServerPlayer player) {
        return player.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME));
    }

    static double minutesOf(long ticks) {
        return Math.round(ticks / 120.0) / 10.0;
    }

    static double tenths(float value) {
        return Math.round(value * 10.0) / 10.0;
    }

    /** Runs {@code body}; a failure is logged once for each {@code what} and goes no further. */
    private static void guard(String what, Runnable body) {
        try {
            body.run();
        } catch (RuntimeException e) {
            if (FAILED.add(what)) {
                DeepCharter.LOGGER.error("Play log: {} failed; the game is unaffected", what, e);
            }
        }
    }
}
