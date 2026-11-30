package io.github.pkeppeler.deepcharter.terminal;

import com.mojang.serialization.MapCodec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/**
 * Which parked pod a pod terminal serves a player (#1657): the fuel pump fills it, the repair station mends and fits
 * it, the upgrade terminal sells it parts and the ore processor works its hold. Every action of such a terminal, and
 * the pod its screen names ({@link PodChoice}), goes through {@link #served}, so the two always agree.
 *
 * <p>Of the pods parked at the terminal that the player's charter may use ({@link Terminals#parkedPods(
 * net.minecraft.server.level.ServerLevel, BlockPos, Optional)}), the terminal serves, in order: the one the player
 * picked at this terminal with {@link #SELECT}; else the pod the player last piloted ({@link #LAST_PILOTED}); else the
 * first of that list (the charter's own pods, then unowned ones, nearest first). A pick is checked against that list
 * when made and again on every use, so a client can only pick a pod the server would serve anyway.
 *
 * <p>A pick lives in memory only, per player and terminal, until the player leaves: it is a choice on a screen, not
 * state. The last piloted pod is a persistent player attachment kept on death; when it is unreadable the terminal
 * falls back to the list order, which is what it served before this rule.
 */
public final class PodPick {
    /** The action: serve the pod named by {@link #POD_KEY} at this terminal from now on. */
    public static final Identifier SELECT = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "select_pod");
    /** The pod's UUID, as a string. */
    public static final String POD_KEY = "pod";

    private static final int VERSION = 1;

    /**
     * The pod a player last piloted.
     *
     * @param pod the UUID of the pod the player last sat in as pilot, or empty if they never have
     */
    public record LastPiloted(Optional<UUID> pod) {
        static final LastPiloted NONE = new LastPiloted(Optional.empty());
        static final MapCodec<LastPiloted> BODY =
                UUIDUtil.CODEC.optionalFieldOf("pod").xmap(LastPiloted::new, LastPiloted::pod);
    }

    /** Per player, persistent and kept on death. Never sent to a client: the server picks. */
    public static final AttachmentType<Versioned<LastPiloted>> LAST_PILOTED = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "last_piloted"),
            builder -> builder.persistent(Versioned.codec(VERSION, LastPiloted.BODY))
                    .copyOnDeath()
                    .initializer(() -> Versioned.of(LastPiloted.NONE)));

    private record Pick(ResourceKey<Level> level, BlockPos terminal, UUID pod) {}

    /** Each player's last pick, by player UUID. Server thread only. */
    private static final Map<UUID, Pick> PICKS = new HashMap<>();

    private static final Set<Identifier> TYPES = new HashSet<>();
    private static final Set<Identifier> SHARED = new HashSet<>();

    private PodPick() {}

    static void init() {
        PodEvents.AFTER_TICK.register(PodEvents.OBSERVE, PodPick::notePilot);
        ServerPlayConnectionEvents.DISCONNECT.register(
                (handler, server) -> PICKS.remove(handler.getPlayer().getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> PICKS.clear());
    }

    /** Makes {@code type} a pod terminal: its view carries a {@link PodChoice} and it takes {@link #SELECT}. */
    public static void register(TerminalType type) {
        TYPES.add(type.id());
        TerminalActions.register(type, SELECT, PodPick::select);
    }

    /**
     * Makes {@code type} a terminal that uses every pod parked at it that the player may use, as the ore processor
     * works every hold: its view lists them with none selected, so the screen says which pods it takes from.
     */
    public static void registerShared(TerminalType type) {
        SHARED.add(type.id());
    }

    /** Whether {@code type} acts on parked pods, by {@link #register} or {@link #registerShared}. */
    static boolean serves(TerminalType type) {
        return TYPES.contains(type.id()) || SHARED.contains(type.id());
    }

    /**
     * The pod the terminal at {@code pos} serves {@code player}, on {@code charter} if any; empty when none is parked
     * that they may use.
     */
    public static Optional<PodEntity> served(ServerPlayer player, BlockPos pos, Optional<Charter> charter) {
        return pick(player, pos, Terminals.parkedPods(player.level(), pos, charter));
    }

    /** What the screen of the {@code type} terminal at {@code pos} offers {@code player}. */
    static PodChoice choice(ServerPlayer player, TerminalType type, BlockPos pos, Optional<Charter> charter) {
        List<PodEntity> pods = Terminals.parkedPods(player.level(), pos, charter);
        return new PodChoice(
                pods.stream()
                        .map(pod -> new PodChoice.Option(
                                pod.getUUID(),
                                PodComponents.registration(pod)
                                        .map(PodComponents.Registration::serial)
                                        .orElse("")))
                        .toList(),
                SHARED.contains(type.id())
                        ? Optional.empty()
                        : pick(player, pos, pods).map(Entity::getUUID));
    }

    private static Optional<PodEntity> pick(ServerPlayer player, BlockPos pos, List<PodEntity> pods) {
        Pick picked = PICKS.get(player.getUUID());
        if (picked != null
                && picked.level().equals(player.level().dimension())
                && picked.terminal().equals(pos)) {
            Optional<PodEntity> found = named(pods, picked.pod());
            if (found.isPresent()) {
                return found;
            }
        }
        Optional<PodEntity> last = Versioned.readable(player, LAST_PILOTED)
                .flatMap(LastPiloted::pod)
                .flatMap(id -> named(pods, id));
        return last.isPresent() ? last : pods.stream().findFirst();
    }

    private static Optional<PodEntity> named(List<PodEntity> pods, UUID id) {
        return pods.stream().filter(pod -> pod.getUUID().equals(id)).findFirst();
    }

    private static Optional<Component> select(TerminalAction.Context context) {
        Optional<UUID> wanted = context.args().getString(POD_KEY).flatMap(PodPick::parse);
        if (wanted.isEmpty()) {
            return Optional.of(Component.translatable("deepcharter.terminal.refusal.pod_not_parked"));
        }
        ServerPlayer player = context.player();
        Optional<PodEntity> pod =
                named(Terminals.parkedPods(player.level(), context.pos(), context.charter()), wanted.get());
        if (pod.isEmpty()) {
            return Optional.of(Component.translatable("deepcharter.terminal.refusal.pod_not_parked"));
        }
        PICKS.put(player.getUUID(), new Pick(player.level().dimension(), context.pos(), wanted.get()));
        return Optional.empty();
    }

    private static Optional<UUID> parse(String text) {
        try {
            return Optional.of(UUID.fromString(text));
        } catch (IllegalArgumentException malformed) {
            return Optional.empty();
        }
    }

    /** Notes each piloting player's pod, once per change: the pod a terminal serves them by default. */
    private static void notePilot(PodEntity pod) {
        if (!(pod.getControllingPassenger() instanceof ServerPlayer pilot)) {
            return;
        }
        // An unreadable entry is kept as it is: the terminal then serves by list order.
        Optional<LastPiloted> last = Versioned.readable(pilot, LAST_PILOTED);
        if (last.isPresent() && !last.get().pod().equals(Optional.of(pod.getUUID()))) {
            pilot.setAttached(LAST_PILOTED, Versioned.of(new LastPiloted(Optional.of(pod.getUUID()))));
        }
    }
}
