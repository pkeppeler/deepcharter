package io.github.pkeppeler.deepcharter.terminal;

import com.mojang.serialization.MapCodec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.pod.PodCoat;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;

/**
 * Which parked pod a pod terminal serves a player (#1657): the fuel pump fills it, the repair station mends and fits
 * it and the upgrade terminal sells it parts. Every action of such a terminal, and the pod its screen names
 * ({@link PodChoice}), goes through {@link #served}, so the two always agree.
 *
 * <p>Of the pods parked at the terminal that the player's charter may use ({@link Terminals#parkedPods(
 * net.minecraft.server.level.ServerLevel, BlockPos, Optional)}), the terminal serves, in order: the player's active
 * pod, picked with {@link #SELECT} at any pod terminal; else the pod the player last piloted ({@link #LAST_PILOTED});
 * else the first of that list (the charter's own pods, then unowned ones, nearest first). A pick is checked against
 * that list when made and again on every use, so a client can only pick a pod the server would serve anyway.
 *
 * <p>The active pod is the player's ("I'm working on the spare now"), not one terminal's: picked at the pump, the
 * repair station and the upgrade terminal serve it too. It holds until the player picks another, pilots a pod, or
 * leaves, or until a pod terminal they use finds it no longer parked there, which drops it. It lives in memory only:
 * a choice on a screen, not state. The last piloted pod is a persistent player attachment kept on death; when it is
 * unreadable the terminal falls back to the list order, which is what it served before this rule.
 */
public final class PodPick {
    /** The action: make the pod named by {@link #POD_KEY} the player's active pod at every pod terminal. */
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

    /** Each player's active pod, by player UUID. Server thread only. */
    private static final Map<UUID, UUID> ACTIVE = new HashMap<>();

    /**
     * A terminal type that serves other pods than those parked round it: of those {@code standing} finds for it, and
     * never one that does not pass {@code only}.
     */
    private record Bay(
            BiFunction<ServerLevel, BlockPos, List<PodEntity>> standing,
            BiPredicate<PodEntity, Optional<Charter>> only) {}

    private static final Map<Identifier, Bay> BAYS = new HashMap<>();
    private static final Set<Identifier> TYPES = new HashSet<>();
    private static final Map<Identifier, BiPredicate<PodEntity, Optional<Charter>>> WORKS_ON = new HashMap<>();

    /** The action running that did not register on a pod, so may not ask for one. Server thread only. */
    private static @Nullable Identifier offPod;

    private PodPick() {}

    /** Runs {@code run}, the handler of {@code action}, which no pod is served to. */
    static <T> T withoutPod(Identifier action, Supplier<T> run) {
        offPod = action;
        try {
            return run.get();
        } finally {
            offPod = null;
        }
    }

    static void init() {
        PodEvents.AFTER_TICK.register(PodEvents.OBSERVE, PodPick::notePilot);
        ServerPlayConnectionEvents.DISCONNECT.register(
                (handler, server) -> ACTIVE.remove(handler.getPlayer().getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> ACTIVE.clear());
    }

    /** Makes {@code type} a pod terminal: its view carries a {@link PodChoice} and it takes {@link #SELECT}. */
    public static void register(TerminalType type) {
        TYPES.add(type.id());
        TerminalActions.register(type, SELECT, PodPick::select);
    }

    /**
     * As {@link #register(TerminalType)}, for a terminal that cannot work on every pod a player may use: while a parked
     * pod passes {@code worksOn}, it serves and offers only those that do, so one it can do nothing for never stands in
     * for one it can.
     */
    public static void register(TerminalType type, BiPredicate<PodEntity, Optional<Charter>> worksOn) {
        WORKS_ON.put(type.id(), worksOn);
        register(type);
    }

    /**
     * As {@link #register(TerminalType)}, for a terminal that serves the pods {@code standing} finds, in place of
     * those round it, and never serves or offers one that does not pass {@code only}.
     */
    public static void registerWithBay(
            TerminalType type,
            BiFunction<ServerLevel, BlockPos, List<PodEntity>> standing,
            BiPredicate<PodEntity, Optional<Charter>> only) {
        BAYS.put(type.id(), new Bay(standing, only));
        register(type);
    }

    /** Whether {@code type} acts on a parked pod, by {@link #register}. */
    static boolean serves(TerminalType type) {
        return TYPES.contains(type.id());
    }

    /**
     * The pod the terminal at {@code pos} serves {@code player}, on {@code charter} if any; empty when none is parked
     * that they may use.
     */
    public static Optional<PodEntity> served(ServerPlayer player, BlockPos pos, Optional<Charter> charter) {
        if (offPod != null) {
            // It would act on a pod the page may not have shown (#2518).
            throw new IllegalStateException(
                    offPod + " acts on a pod, so it registers with TerminalActions.registerOnPod");
        }
        List<PodEntity> parked = parked(player, pos, charter);
        return pick(player, parked, offered(player, pos, parked, charter));
    }

    /** What the screen of the terminal at {@code pos} offers {@code player}. */
    static PodChoice choice(ServerPlayer player, BlockPos pos, Optional<Charter> charter) {
        List<PodEntity> parked = parked(player, pos, charter);
        List<PodEntity> pods = offered(player, pos, parked, charter);
        return new PodChoice(
                pods.stream()
                        .map(pod -> new PodChoice.Option(
                                pod.getUUID(),
                                PodComponents.registration(pod)
                                        .map(PodComponents.Registration::serial)
                                        .orElse(""),
                                // A wreck's weathered texture wears no paint, so its switch shows none.
                                Wrecks.isWreck(pod) ? Optional.empty() : PodCoat.paintOf(pod)))
                        .toList(),
                pick(player, parked, pods).map(Entity::getUUID));
    }

    /** The pods parked for the terminal at {@code pos} that {@code charter} may use. */
    private static List<PodEntity> parked(ServerPlayer player, BlockPos pos, Optional<Charter> charter) {
        return forType(BAYS, player, pos)
                .map(bay -> Terminals.parkedAmong(bay.standing().apply(player.level(), pos), pos, charter))
                .orElseGet(() -> Terminals.parkedPods(player.level(), pos, charter));
    }

    /** The pods of {@code parked} the terminal at {@code pos} may serve at all. */
    private static List<PodEntity> allowed(
            ServerPlayer player, BlockPos pos, List<PodEntity> parked, Optional<Charter> charter) {
        return forType(BAYS, player, pos)
                .map(bay -> parked.stream()
                        .filter(pod -> bay.only().test(pod, charter))
                        .toList())
                .orElse(parked);
    }

    /** The pods of {@code parked} the terminal at {@code pos} can work on, or all of them when it can on none. */
    private static List<PodEntity> offered(
            ServerPlayer player, BlockPos pos, List<PodEntity> parked, Optional<Charter> charter) {
        List<PodEntity> allowed = allowed(player, pos, parked, charter);
        return forType(WORKS_ON, player, pos)
                .map(worksOn -> allowed.stream()
                        .filter(pod -> worksOn.test(pod, charter))
                        .toList())
                .filter(fit -> !fit.isEmpty())
                .orElse(allowed);
    }

    /** What {@code byType} holds for the type of the terminal at {@code pos}. */
    private static <T> Optional<T> forType(Map<Identifier, T> byType, ServerPlayer player, BlockPos pos) {
        return player.level().getBlockEntity(pos) instanceof TerminalBlockEntity terminal
                ? Optional.ofNullable(byType.get(terminal.type().id()))
                : Optional.empty();
    }

    /** The pod of {@code pods} to serve {@code player}. Drops their active pod once it is not {@code parked}. */
    private static Optional<PodEntity> pick(ServerPlayer player, List<PodEntity> parked, List<PodEntity> pods) {
        UUID active = ACTIVE.get(player.getUUID());
        if (active != null) {
            Optional<PodEntity> found = named(pods, active);
            if (found.isPresent()) {
                return found;
            }
            if (named(parked, active).isEmpty()) {
                ACTIVE.remove(player.getUUID());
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
        ServerPlayer player = context.player();
        if (wanted.isEmpty()
                || named(
                                allowed(
                                        player,
                                        context.pos(),
                                        parked(player, context.pos(), context.charter()),
                                        context.charter()),
                                wanted.get())
                        .isEmpty()) {
            return Optional.of(Component.translatable("deepcharter.terminal.refusal.pod_not_parked"));
        }
        ACTIVE.put(player.getUUID(), wanted.get());
        return Optional.empty();
    }

    private static Optional<UUID> parse(String text) {
        try {
            return Optional.of(UUID.fromString(text));
        } catch (IllegalArgumentException malformed) {
            return Optional.empty();
        }
    }

    /**
     * Notes each piloting player's pod, once per change: the pod a terminal serves them by default. Piloting ends
     * their pick: the pod they fly is the one they work on.
     */
    private static void notePilot(PodEntity pod) {
        if (!(pod.getControllingPassenger() instanceof ServerPlayer pilot)) {
            return;
        }
        ACTIVE.remove(pilot.getUUID());
        // An unreadable entry is kept as it is: the terminal then serves by list order.
        Optional<LastPiloted> last = Versioned.readable(pilot, LAST_PILOTED);
        if (last.isPresent() && !last.get().pod().equals(Optional.of(pod.getUUID()))) {
            pilot.setAttached(LAST_PILOTED, Versioned.of(new LastPiloted(Optional.of(pod.getUUID()))));
        }
    }
}
