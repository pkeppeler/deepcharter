package io.github.pkeppeler.deepcharter.pod;

import com.google.common.collect.MapMaker;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

/**
 * The server's seat assignment (#1088): who sits where in a pod, by UUID, in boarding order (the first is the pilot, see {@link PodSeat}). It is
 * synced to every client that tracks the pod, so a client reads a rider's role from it and not from the riders it has loaded: a rider whose chunk is
 * still queued is missing from the client's passenger list, but still holds its seat. UUIDs, not entity ids, so a rider the client has not
 * loaded can still be matched when it arrives. The server writes it at the end of a pod tick, only when it changed.
 *
 * <p>A listed rider the client saw aboard this pod, and now has loaded and off it, gave up its seat (#1927): it got
 * off, and the list is a pod tick behind, which a pod in a chunk that ticks no entities can be for seconds. The
 * client drops it at once, so the next rider takes the pilot's seat, its readout and its alarms when the passenger
 * change arrives. A rider the client has not loaded keeps its seat on the list's word, and so does one it has never
 * seen aboard: the list can arrive before the passengers, for a pod re-added in another level, whose new passengers
 * are sent a tracker tick after the copied list.
 *
 * <p>A rider the client sees but the list has not reached yet (a new pod entity before its first tick, or a boarding after the pod's tick) takes the
 * next seat after the listed ones, so nobody is without a role for a tick. The pilot's seat counts only when its rider is a player, as the
 * server's {@code getControllingPassenger} does; the list carries that flag for the riders the client has not loaded.
 *
 * <p>A rider may take the operator's seat of a chassis that has one while it is free, and give it up again ({@link
 * #swap}, ADR 0260): the others then hold the seats before it in their order, so a pilot who goes to the launcher hands
 * the controls to the navigator, or, alone in a pod at rest, leaves them free. Free controls last only while the pod
 * rests: once it falls with nobody at them, the operator is back at them on that tick.
 *
 * <p>Not saved: it is derived from the passengers, which the pod's own save restores, and rewritten on the first tick. Unreadable (a newer build's
 * version on the wire) reads as no listed seats, so every visible rider falls back to its place in the passenger list and nothing throws.
 */
public final class PodSeats {
    public static final int VERSION = 2;

    /**
     * The seat assignment.
     *
     * @param riders        the UUIDs of the pod's riders in seat order, but for {@code operator}: boarding order until
     *                      one swaps seats
     * @param pilotIsPlayer whether the pilot's seat is held by a player, who is the only kind that pilots
     * @param operator      the rider who took the operator's seat by choice, wherever they stand in {@code riders}
     * @param swapped       whether {@code riders} is no longer the order the pod's passengers are in
     */
    public record State(List<UUID> riders, boolean pilotIsPlayer, Optional<UUID> operator, boolean swapped) {
        public static final State EMPTY = new State(List.of(), false, Optional.empty(), false);
        public static final StreamCodec<ByteBuf, State> STREAM = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC.apply(ByteBufCodecs.list()),
                State::riders,
                ByteBufCodecs.BOOL,
                State::pilotIsPlayer,
                ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC),
                State::operator,
                ByteBufCodecs.BOOL,
                State::swapped,
                State::new);

        public State {
            riders = List.copyOf(riders);
        }
    }

    /** Synced, not persistent: see the class comment. */
    public static final AttachmentType<Versioned<State>> STATE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_seats"),
            builder -> builder.initializer(() -> Versioned.of(State.EMPTY))
                    .syncWith(Versioned.streamCodec(VERSION, State.STREAM), AttachmentSyncPredicate.all()));

    /**
     * The riders each pod object has shown aboard on this client: only those can be seen getting off. Client thread
     * only. Weak keys, so a pod that leaves does not leak, compared by identity: an entity's {@code equals} is its
     * id, which a copy left behind shares (#1941) and a pod not yet in a level has not got.
     */
    private static final Map<PodEntity, Set<UUID>> SHOWN_ABOARD =
            new MapMaker().weakKeys().makeMap();

    private PodSeats() {}

    public static void init() {
        PodEvents.AFTER_TICK.register(PodEvents.OBSERVE, PodSeats::afterTick);
    }

    /**
     * The riders' UUIDs in seat order, the operator by choice still among them. On a client this is the server's synced
     * assignment, less any listed rider it saw get off (#1927), then the visible riders it has not reached yet; on the
     * server it is the pod's passengers, which the assignment is written from, until a rider swaps seats: from then it
     * is the assignment's order, less who got off and then who boarded since.
     */
    static List<UUID> order(PodEntity pod) {
        List<UUID> seen = pod.getPassengers().stream().map(Entity::getUUID).toList();
        if (!pod.level().isClientSide()) {
            State state = synced(pod);
            return state.swapped() ? kept(state.riders(), seen) : seen;
        }
        Set<UUID> shown = SHOWN_ABOARD.computeIfAbsent(pod, _ -> new HashSet<>());
        shown.addAll(seen);
        List<UUID> order = new ArrayList<>();
        for (UUID rider : synced(pod).riders()) {
            if (!shown.contains(rider) || !gotOff(pod, rider)) {
                order.add(rider);
            }
        }
        for (UUID rider : seen) {
            if (!order.contains(rider)) {
                order.add(rider);
            }
        }
        return order;
    }

    /** The riders of {@code order} who are still among {@code aboard}, then those aboard it does not list. */
    private static List<UUID> kept(List<UUID> order, List<UUID> aboard) {
        List<UUID> kept = new ArrayList<>(order);
        kept.retainAll(aboard);
        for (UUID rider : aboard) {
            if (!kept.contains(rider)) {
                kept.add(rider);
            }
        }
        return kept;
    }

    /** The seat of {@code rider}, or empty when they hold none: not aboard, or past the last role. */
    static Optional<PodSeat> seat(PodEntity pod, UUID rider) {
        List<UUID> order = order(pod);
        Optional<UUID> operator = operator(pod, order);
        if (operator.filter(rider::equals).isPresent()) {
            return Optional.of(PodSeat.OPERATOR);
        }
        int index = crew(order, operator).indexOf(rider);
        // A rider past the last role, on a chassis with more seats than roles, holds none rather than the operator's.
        return index < 0 || index >= PodSeat.values().length ? Optional.empty() : Optional.of(PodSeat.values()[index]);
    }

    /** The rider of {@code order} who took the operator's seat by choice. */
    private static Optional<UUID> operator(PodEntity pod, List<UUID> order) {
        return synced(pod).operator().filter(order::contains);
    }

    /** {@code order} without {@code operator}: who holds the seats from the pilot's on. */
    private static List<UUID> crew(List<UUID> order, Optional<UUID> operator) {
        return order.stream()
                .filter(rider -> operator.filter(rider::equals).isEmpty())
                .toList();
    }

    /**
     * The passenger in the pilot's seat, of any kind, or null: no rider, one at the launcher alone, or, on a client, a
     * pilot it has not loaded.
     */
    static @Nullable Entity atTheControls(PodEntity pod) {
        // Asked many times a tick: only a swap parts the pilot's seat from the first passenger.
        if (!synced(pod).swapped()) {
            return pod.getFirstPassenger();
        }
        List<UUID> order = order(pod);
        List<UUID> crew = crew(order, operator(pod, order));
        return crew.isEmpty()
                ? null
                : pod.getPassengers().stream()
                        .filter(rider -> rider.getUUID().equals(crew.getFirst()))
                        .findFirst()
                        .orElse(null);
    }

    /**
     * The player who minds the pod: its pilot, or, with nobody at the controls, the operator alone aboard. The gauges,
     * the alarms and every line about the hull are theirs, so a lone operator is not blind to their own pod (#923).
     * Null with neither; on a client, null too for a pilot it has not loaded.
     */
    public static @Nullable Player onWatch(PodEntity pod) {
        List<UUID> order = order(pod);
        List<UUID> crew = crew(order, operator(pod, order));
        // By the seats and not the first passenger: a client may see the navigator before it has loaded the pilot.
        List<UUID> minding = crew.isEmpty() ? order : crew;
        return minding.isEmpty()
                ? null
                : pod.getPassengers().stream()
                        .filter(rider -> rider.getUUID().equals(minding.getFirst()))
                        .filter(Player.class::isInstance)
                        .map(Player.class::cast)
                        .findFirst()
                        .orElse(null);
    }

    /** What a rider's press of the seat button does now, or why it is refused. */
    public enum Swap {
        /** To the operator's seat, free. */
        TO_LAUNCHER,
        /** From the operator's seat to the controls, which nobody holds. */
        TO_CONTROLS,
        /** From the operator's seat to the navigator's, as someone pilots. */
        TO_NAVIGATOR,
        /** The rider pilots a pod that is not at rest, with no one to take the controls: it would fall. */
        NOT_AT_REST,
        /** Another rider holds the operator's seat. */
        TAKEN,
        /** The rider operates and every other seat is held. */
        FULL,
        /** The chassis has no operator's seat, or the player rides elsewhere. */
        NONE;

        /** Whether a press moves the rider. */
        public boolean moves() {
            return this == TO_LAUNCHER || this == TO_CONTROLS || this == TO_NAVIGATOR;
        }

        /** Why the rider may not move, for a button's tooltip and the action bar; empty when they may, or for none. */
        public Optional<Component> line() {
            return switch (this) {
                case NOT_AT_REST -> Optional.of(Component.translatable("deepcharter.pod.seat.not_at_rest"));
                case TAKEN -> Optional.of(Component.translatable("deepcharter.pod.seat.taken"));
                case FULL -> Optional.of(Component.translatable("deepcharter.pod.seat.full"));
                case TO_LAUNCHER, TO_CONTROLS, TO_NAVIGATOR, NONE -> Optional.empty();
            };
        }
    }

    /** What {@code rider} would do by swapping seats in {@code pod} now. The same on both sides. */
    public static Swap offer(PodEntity pod, Entity rider) {
        Optional<PodSeat> held = PodSeat.find(pod, rider);
        if (held.isEmpty() || pod.chassis().seats() <= PodSeat.OPERATOR.ordinal()) {
            return Swap.NONE;
        }
        List<UUID> order = order(pod);
        if (held.get() == PodSeat.OPERATOR) {
            return switch (order.size()) {
                case 1 -> Swap.TO_CONTROLS;
                case 2 -> Swap.TO_NAVIGATOR;
                default -> Swap.FULL;
            };
        }
        if (order.stream().anyMatch(other -> seat(pod, other).equals(Optional.of(PodSeat.OPERATOR)))) {
            return Swap.TAKEN;
        }
        return held.get() == PodSeat.PILOT && !pod.onGround() && !hasRelief(pod, rider)
                ? Swap.NOT_AT_REST
                : Swap.TO_LAUNCHER;
    }

    /** Whether someone aboard flies the pod once {@code pilot} leaves the controls: the next in order, if a player. */
    private static boolean hasRelief(PodEntity pod, Entity pilot) {
        Optional<UUID> next = order(pod).stream()
                .filter(rider -> !rider.equals(pilot.getUUID()))
                .findFirst();
        // A client may not have loaded them yet; the server decides.
        return next.isPresent()
                && pod.getPassengers().stream()
                        .filter(rider -> rider.getUUID().equals(next.get()))
                        .allMatch(Player.class::isInstance);
    }

    /** Server only: moves {@code rider} as {@link #offer} says, and returns it: a refusal moves nobody. */
    public static Swap swap(PodEntity pod, ServerPlayer rider) {
        // Unreadable (never on a server's own unsaved value): nothing is written over it, and nobody moves.
        Swap offer = Versioned.readable(pod, STATE).isPresent() ? offer(pod, rider) : Swap.NONE;
        if (!offer.moves()) {
            return offer;
        }
        // Last in the order: who comes back from the launcher takes no one's seat.
        List<UUID> order = new ArrayList<>(order(pod));
        order.remove(rider.getUUID());
        order.add(rider.getUUID());
        Optional<UUID> operator = offer == Swap.TO_LAUNCHER ? Optional.of(rider.getUUID()) : Optional.empty();
        Optional<UUID> before = pilot(pod);
        pod.setAttached(STATE, Versioned.of(new State(order, false, operator, true)));
        write(pod);
        tellNewPilot(pod, before, Optional.of(rider.getUUID()));
        return offer;
    }

    /**
     * The UUID of the pilot's seat holder, loaded on this side or not; empty when the first rider is not a player.
     * On a client a loaded first rider answers by its own class. One the client has not loaded answers by the
     * synced flag when it is the listed pilot, and is no pilot otherwise: the listed pilot got off, and the flag
     * says nothing of who follows it until the server's next tick rewrites the list.
     */
    public static Optional<UUID> pilot(PodEntity pod) {
        if (!pod.level().isClientSide()) {
            return Optional.ofNullable(pod.getControllingPassenger()).map(Entity::getUUID);
        }
        List<UUID> order = order(pod);
        List<UUID> crew = crew(order, operator(pod, order));
        if (crew.isEmpty()) {
            return Optional.empty();
        }
        UUID first = crew.getFirst();
        // entity-query: client only; a miss falls to the synced flag below, so a queued pilot keeps its seat (#1088)
        Entity loaded = pod.level().getEntity(first);
        if (loaded != null) {
            return loaded instanceof Player ? Optional.of(first) : Optional.empty();
        }
        State synced = synced(pod);
        List<UUID> listed = crew(synced.riders(), synced.operator());
        boolean listedPilot = !listed.isEmpty() && listed.getFirst().equals(first);
        return listedPilot && synced.pilotIsPlayer() ? Optional.of(first) : Optional.empty();
    }

    /** Whether the client has {@code rider} loaded and riding something other than {@code pod}. */
    private static boolean gotOff(PodEntity pod, UUID rider) {
        // entity-query: client only; a miss keeps the seat, since its chunk may be queued (#1088)
        Entity loaded = pod.level().getEntity(rider);
        return loaded != null && loaded.getVehicle() != pod;
    }

    private static State synced(PodEntity pod) {
        return Versioned.readable(pod, STATE).orElse(State.EMPTY);
    }

    private static void afterTick(PodEntity pod) {
        State state = synced(pod);
        Optional<UUID> before = crew(state.riders(), state.operator()).stream().findFirst();
        Optional<UUID> mover = Optional.empty();
        if (state.operator().isPresent()
                && !pod.onGround()
                && atTheControls(pod) == null
                && pod.getFirstPassenger() instanceof ServerPlayer alone) {
            pod.setAttached(STATE, Versioned.of(new State(state.riders(), false, Optional.empty(), state.swapped())));
            alone.sendOverlayMessage(Component.translatable("deepcharter.pod.seat.back_at_controls"));
            SoundPackets.playTo(alone, DeepSound.UI_CONFIRM);
            mover = Optional.of(alone.getUUID());
        }
        write(pod);
        // A pod's first rider boarded as its pilot and needs no word of it.
        if (!state.riders().isEmpty()) {
            tellNewPilot(pod, before, mover);
        }
    }

    /**
     * Tells a player who has become the pilot since {@code before} held the controls, but for {@code mover}, who did it
     * by their own press, and tells the operator who flies now.
     */
    private static void tellNewPilot(PodEntity pod, Optional<UUID> before, Optional<UUID> mover) {
        if (!(pod.getControllingPassenger() instanceof ServerPlayer pilot)
                || Optional.of(pilot.getUUID()).equals(before)
                || Optional.of(pilot.getUUID()).equals(mover)) {
            return;
        }
        pilot.sendOverlayMessage(Component.translatable("deepcharter.pod.seat.yours"));
        SoundPackets.playTo(pilot, DeepSound.UI_CONFIRM);
        for (Entity rider : pod.getPassengers()) {
            if (rider instanceof ServerPlayer operator && PodSeat.isOperator(pod, operator)) {
                operator.sendOverlayMessage(Component.translatable("deepcharter.pod.seat.theirs", pilot.getName()));
            }
        }
    }

    /** Writes who sits where now, when it changed. */
    private static void write(PodEntity pod) {
        Optional<State> read = Versioned.readable(pod, STATE);
        if (read.isEmpty()) {
            return;
        }
        List<UUID> order = order(pod);
        Optional<UUID> operator = operator(pod, order);
        List<UUID> aboard = pod.getPassengers().stream().map(Entity::getUUID).toList();
        boolean swapped = operator.isPresent() || (read.get().swapped() && !order.equals(aboard));
        State now = new State(order, atTheControls(pod) instanceof Player, operator, swapped);
        if (!read.get().equals(now)) {
            pod.setAttached(STATE, Versioned.of(now));
        }
    }
}
