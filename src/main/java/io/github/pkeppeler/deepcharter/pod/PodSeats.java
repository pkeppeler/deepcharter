package io.github.pkeppeler.deepcharter.pod;

import com.google.common.collect.MapMaker;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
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
 * The server's seat assignment (#1088): who sits where in a pod, by UUID, in seat order (the first is the pilot, see
 * {@link PodSeat}). It is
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
 * <p>A rider may take a work seat (the operator's seat, or the fitter's) of a chassis that has one while it is free,
 * and give it up again ({@link #swap}, ADR 0260): the others then hold the seats left in their order, so a pilot who
 * goes to the launcher hands the controls to the navigator, or, alone in a pod at rest, leaves them free. Free controls
 * last only while the pod rests: once it falls with nobody at them, the first in order is back at them on that tick.
 *
 * <p>Not saved: it is derived from the passengers, which the pod's own save restores, and rewritten on the first tick. Unreadable (a newer build's
 * version on the wire) reads as no listed seats, so every visible rider falls back to its place in the passenger list and nothing throws.
 */
public final class PodSeats {
    public static final int VERSION = 3;

    /**
     * The seat assignment.
     *
     * @param riders        the UUIDs of the pod's riders in seat order, but for those in {@code chosen}: boarding order
     *                      until one swaps seats
     * @param pilotIsPlayer whether the pilot's seat is held by a player, who is the only kind that pilots
     * @param chosen        who took a work seat by choice, by the work seat, wherever they stand in {@code riders}
     * @param swapped       whether {@code riders} is no longer the order the pod's passengers are in
     */
    public record State(List<UUID> riders, boolean pilotIsPlayer, Map<PodSeat, UUID> chosen, boolean swapped) {
        public static final State EMPTY = new State(List.of(), false, Map.of(), false);
        public static final StreamCodec<ByteBuf, State> STREAM = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC.apply(ByteBufCodecs.list()),
                State::riders,
                ByteBufCodecs.BOOL,
                State::pilotIsPlayer,
                ByteBufCodecs.map(HashMap::new, PodSeat.STREAM, UUIDUtil.STREAM_CODEC),
                State::chosen,
                ByteBufCodecs.BOOL,
                State::swapped,
                State::new);

        public State {
            riders = List.copyOf(riders);
            chosen = Map.copyOf(chosen);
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

    /** One for each time a player is told that nobody flies the pod: three in a world. */
    private static final List<Identifier> NOBODY_FLIES_MARKS = Stream.of("first", "second", "third")
            .map(time -> Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/nobody_flies_" + time))
            .toList();

    /** The read mark of the line that says what the fitter does, for one who came by the seat with no press. */
    private static final Identifier FITTER_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/fitter_seat");

    /** Ticks each player has sat as the fitter by boarding order, untold. Server thread only. */
    private static final Map<ServerPlayer, Integer> SAT_AS_FITTER =
            new MapMaker().weakKeys().makeMap();

    private PodSeats() {}

    public static void init() {
        PodEvents.AFTER_TICK.register(PodEvents.OBSERVE, PodSeats::afterTick);
    }

    /**
     * The riders' UUIDs in seat order, who chose a work seat still among them. On a client this is the server's synced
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
        Map<PodSeat, UUID> chosen = chosen(pod, order);
        for (Map.Entry<PodSeat, UUID> workSeat : chosen.entrySet()) {
            if (workSeat.getValue().equals(rider)) {
                return Optional.of(workSeat.getKey());
            }
        }
        // A rider past the last role, on a chassis with more seats than roles, holds none rather than the last one's.
        int index = crew(order, chosen).indexOf(rider);
        return index < 0
                ? Optional.empty()
                : Stream.of(PodSeat.values())
                        // A client may list more riders than a pod has seats for a tick: the fitter's is not among
                        // what they fall to on a chassis without it.
                        .filter(seat -> seat != PodSeat.FITTER || seat.isOn(pod.chassis()))
                        .filter(seat -> !chosen.containsKey(seat))
                        .skip(index)
                        .findFirst();
    }

    /** The riders of {@code order} who took a work seat by choice. */
    private static Map<PodSeat, UUID> chosen(PodEntity pod, List<UUID> order) {
        Map<PodSeat, UUID> chosen = new EnumMap<>(PodSeat.class);
        synced(pod).chosen().forEach((workSeat, rider) -> {
            if (order.contains(rider)) {
                chosen.put(workSeat, rider);
            }
        });
        return chosen;
    }

    /** {@code order} without those in {@code chosen}: who holds the seats from the pilot's on. */
    private static List<UUID> crew(List<UUID> order, Map<PodSeat, UUID> chosen) {
        return order.stream().filter(rider -> !chosen.containsValue(rider)).toList();
    }

    /**
     * The passenger in the pilot's seat, of any kind, or null: no rider, none but at the work seats, or, on a client, a
     * pilot it has not loaded.
     */
    static @Nullable Entity atTheControls(PodEntity pod) {
        // Asked many times a tick: only a swap parts the pilot's seat from the first passenger.
        if (!synced(pod).swapped()) {
            return pod.getFirstPassenger();
        }
        List<UUID> order = order(pod);
        List<UUID> crew = crew(order, chosen(pod, order));
        return crew.isEmpty() ? null : passenger(pod, crew.getFirst()).orElse(null);
    }

    /** The passenger of {@code pod} with {@code uuid}, or empty: not aboard, or, on a client, not loaded. */
    private static Optional<Entity> passenger(PodEntity pod, UUID uuid) {
        return pod.getPassengers().stream()
                .filter(rider -> rider.getUUID().equals(uuid))
                .findFirst();
    }

    /**
     * The player who minds the pod: its pilot, or, with nobody at the controls, the first in order, who sits at a
     * work seat. The gauges, the alarms and every line about the hull are theirs, so a lone operator is not blind to
     * their own pod (#923). Null with neither; on a client, null too for a pilot it has not loaded.
     */
    public static @Nullable Player onWatch(PodEntity pod) {
        List<UUID> order = order(pod);
        List<UUID> crew = crew(order, chosen(pod, order));
        // By the seats and not the first passenger: a client may see the navigator before it has loaded the pilot.
        List<UUID> minding = crew.isEmpty() ? order : crew;
        return minding.isEmpty()
                ? null
                : passenger(pod, minding.getFirst())
                        .filter(Player.class::isInstance)
                        .map(Player.class::cast)
                        .orElse(null);
    }

    /** What a rider's press of a work seat's button does now, or why it is refused. */
    public enum Swap {
        /** To the operator's seat, free. */
        TO_LAUNCHER,
        /** To the fitter's seat, free. */
        TO_FITTER,
        /** From a work seat to the controls, which nobody holds. */
        TO_CONTROLS,
        /** From a work seat to the navigator's seat, as someone pilots. */
        TO_NAVIGATOR,
        /** The rider pilots a pod that is not at rest, with no one to take the controls: it would fall. */
        NOT_AT_REST,
        /** Another rider holds the operator's seat. */
        TAKEN,
        /** Another rider holds the fitter's seat. */
        FITTER_TAKEN,
        /** The rider is at a work seat and every other seat is held. */
        FULL,
        /**
         * The rider is at a work seat and the pilot's and the navigator's seats are held, but not the other work seat.
         */
        FRONT_TAKEN,
        /** The chassis has no such work seat, or the player rides elsewhere. */
        NONE;

        /** Whether a press moves the rider. */
        public boolean moves() {
            return this == TO_LAUNCHER || this == TO_FITTER || this == TO_CONTROLS || this == TO_NAVIGATOR;
        }

        /** Why the rider may not move, for a button's tooltip and the action bar; empty when they may, or for none. */
        public Optional<Component> line() {
            return switch (this) {
                case NOT_AT_REST -> Optional.of(Component.translatable("deepcharter.pod.seat.not_at_rest"));
                case TAKEN -> Optional.of(Component.translatable("deepcharter.pod.seat.taken"));
                case FITTER_TAKEN -> Optional.of(Component.translatable("deepcharter.pod.seat.fitter_taken"));
                case FULL -> Optional.of(Component.translatable("deepcharter.pod.seat.full"));
                case FRONT_TAKEN -> Optional.of(Component.translatable("deepcharter.pod.seat.front_taken"));
                case TO_LAUNCHER, TO_FITTER, TO_CONTROLS, TO_NAVIGATOR, NONE -> Optional.empty();
            };
        }
    }

    /**
     * {@link #offer(PodEntity, Entity, PodSeat)} of the operator's seat, which most pods with a work seat have alone.
     */
    public static Swap offer(PodEntity pod, Entity rider) {
        return offer(pod, rider, PodSeat.OPERATOR);
    }

    /**
     * What {@code rider} would do by a press for {@code workSeat} in {@code pod} now: go to it, or, sitting there,
     * leave it. The same on both sides.
     */
    public static Swap offer(PodEntity pod, Entity rider, PodSeat workSeat) {
        Optional<PodSeat> held = PodSeat.find(pod, rider);
        if (held.isEmpty() || !workSeat.isOn(pod.chassis())) {
            return Swap.NONE;
        }
        List<UUID> others = order(pod).stream()
                .filter(other -> !other.equals(rider.getUUID()))
                .toList();
        if (held.get() == workSeat) {
            return switch (inFront(pod, others).size()) {
                case 0 -> Swap.TO_CONTROLS;
                case 1 -> Swap.TO_NAVIGATOR;
                default -> others.size() + 1 < pod.chassis().seats() ? Swap.FRONT_TAKEN : Swap.FULL;
            };
        }
        boolean launcher = workSeat == PodSeat.OPERATOR;
        if (others.stream().anyMatch(other -> seat(pod, other).equals(Optional.of(workSeat)))) {
            return launcher ? Swap.TAKEN : Swap.FITTER_TAKEN;
        }
        if (held.get() == PodSeat.PILOT && !pod.onGround() && !hasRelief(pod, others)) {
            return Swap.NOT_AT_REST;
        }
        return launcher ? Swap.TO_LAUNCHER : Swap.TO_FITTER;
    }

    /** The riders of {@code order} who sit at no work seat, by choice or by their place in the order. */
    private static List<UUID> inFront(PodEntity pod, List<UUID> order) {
        return order.stream()
                .filter(rider -> seat(pod, rider).filter(PodSeat::isWorkSeat).isEmpty())
                .toList();
    }

    /**
     * Whether one of {@code others} flies the pod once its pilot leaves the controls: the next in front, if a player.
     */
    private static boolean hasRelief(PodEntity pod, List<UUID> others) {
        Optional<UUID> next = inFront(pod, others).stream().findFirst();
        // A client may not have loaded them yet; the server decides.
        return next.isPresent()
                && passenger(pod, next.get()).map(Player.class::isInstance).orElse(true);
    }

    /**
     * Server only: moves {@code rider} as {@link #offer} says, and returns it: a refusal moves nobody. Who holds a
     * work seat keeps it, by choice from now on: a swap moves the rider, and whoever takes the controls from them,
     * alone.
     */
    public static Swap swap(PodEntity pod, ServerPlayer rider, PodSeat workSeat) {
        // Unreadable (never on a server's own unsaved value): nothing is written over it, and nobody moves.
        Swap offer = Versioned.readable(pod, STATE).isPresent() ? offer(pod, rider, workSeat) : Swap.NONE;
        if (!offer.moves()) {
            return offer;
        }
        // Last in the order: who comes back from a work seat takes no one's seat.
        List<UUID> order = new ArrayList<>(order(pod));
        order.remove(rider.getUUID());
        Map<PodSeat, UUID> chosen = new EnumMap<>(PodSeat.class);
        for (UUID other : order) {
            seat(pod, other).filter(PodSeat::isWorkSeat).ifPresent(held -> chosen.put(held, other));
        }
        order.add(rider.getUUID());
        if (offer == Swap.TO_LAUNCHER || offer == Swap.TO_FITTER) {
            chosen.put(workSeat, rider.getUUID());
        }
        Optional<UUID> before = pilot(pod);
        pod.setAttached(STATE, Versioned.of(new State(order, false, chosen, true)));
        write(pod);
        tellNewPilot(pod, before, Optional.of(rider.getUUID()));
        return offer;
    }

    /**
     * Server only: {@code fitter}, who starts work in the fitter's seat, holds it by choice from now on, so a rider
     * ahead of them who gets off does not move them out of it.
     */
    static void keepFitter(PodEntity pod, ServerPlayer fitter) {
        Versioned.readable(pod, STATE).ifPresent(state -> {
            List<UUID> order = order(pod);
            Map<PodSeat, UUID> chosen = chosen(pod, order);
            chosen.put(PodSeat.FITTER, fitter.getUUID());
            pod.setAttached(STATE, Versioned.of(new State(order, state.pilotIsPlayer(), chosen, true)));
        });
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
        List<UUID> crew = crew(order, chosen(pod, order));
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
        List<UUID> listed = crew(synced.riders(), synced.chosen());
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
        Optional<UUID> before = crew(state.riders(), state.chosen()).stream().findFirst();
        Optional<UUID> mover = Optional.empty();
        // With nobody at the controls, who minds the pod sits at a work seat.
        if (!state.chosen().isEmpty()
                && !pod.onGround()
                && atTheControls(pod) == null
                && onWatch(pod) instanceof ServerPlayer minding) {
            Map<PodSeat, UUID> chosen = new HashMap<>(state.chosen());
            chosen.values().remove(minding.getUUID());
            pod.setAttached(STATE, Versioned.of(new State(state.riders(), false, chosen, state.swapped())));
            minding.sendOverlayMessage(Component.translatable("deepcharter.pod.seat.back_at_controls"));
            SoundPackets.playTo(minding, DeepSound.UI_CONFIRM);
            mover = Optional.of(minding.getUUID());
        }
        write(pod);
        // A pod's first rider boarded as its pilot and needs no word of it.
        if (!state.riders().isEmpty()) {
            tellNewPilot(pod, before, mover);
        }
        if (PodSeat.FITTER.isOn(pod.chassis())) {
            tellNewFitter(pod);
        }
        // A pilot who left for a work seat by their own press wrote that at once, and is in no earlier list as one.
        if (before.isPresent() && atTheControls(pod) == null) {
            tellNobodyFlies(pod);
        }
    }

    /**
     * The pilot got off, and everyone left sits at a work seat: each is told how to take the controls, the first few
     * times it happens to them. A pilot hops out at nearly every stop, so after that the seat button says it alone.
     */
    private static void tellNobodyFlies(PodEntity pod) {
        for (Entity rider : pod.getPassengers()) {
            if (rider instanceof ServerPlayer player && ReadMarks.isReadable(player)) {
                Optional<Identifier> unsaid = NOBODY_FLIES_MARKS.stream()
                        .filter(mark -> !ReadMarks.isRead(player, mark))
                        .findFirst();
                if (unsaid.isEmpty()) {
                    continue;
                }
                ReadMarks.mark(player, unsaid.get());
                player.sendOverlayMessage(
                        Component.translatable("deepcharter.pod.seat.nobody", Component.keybind("key.inventory")));
                SoundPackets.playTo(player, DeepSound.UI_CONFIRM);
            }
        }
    }

    /**
     * Tells the fitter by boarding order what the seat does, once in a world: one who chose it was told at the press.
     */
    private static void tellNewFitter(PodEntity pod) {
        if (synced(pod).chosen().containsKey(PodSeat.FITTER)) {
            return;
        }
        for (Entity rider : pod.getPassengers()) {
            if (rider instanceof ServerPlayer player
                    && PodSeat.isFitter(pod, player)
                    && ReadMarks.isReadable(player)
                    && !ReadMarks.isRead(player, FITTER_MARK)
                    // Vanilla's dismount hint takes the bar as they board, and would hide the line.
                    && SAT_AS_FITTER.merge(player, 1, Integer::sum) >= PodCuesTuning.DEFAULT.noBrakeDelayTicks()) {
                ReadMarks.mark(player, FITTER_MARK);
                // action-bar: deepcharter.pod.seat.at_fitter
                player.sendOverlayMessage(fitterLine());
            }
        }
    }

    /** What the fitter's seat does, and the keys for it. */
    static Component fitterLine() {
        return Component.translatable(
                "deepcharter.pod.seat.at_fitter",
                Component.keybind("key.deepcharter.line_slab"),
                Component.keybind("key.inventory"));
    }

    /**
     * Tells a player who has become the pilot since {@code before} held the controls, but for {@code mover}, who did it
     * by their own press, and tells those at the work seats who flies now.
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
            if (rider instanceof ServerPlayer other
                    && PodSeat.find(pod, other).filter(PodSeat::isWorkSeat).isPresent()) {
                other.sendOverlayMessage(Component.translatable("deepcharter.pod.seat.theirs", pilot.getName()));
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
        Map<PodSeat, UUID> chosen = chosen(pod, order);
        List<UUID> aboard = pod.getPassengers().stream().map(Entity::getUUID).toList();
        boolean swapped = !chosen.isEmpty() || (read.get().swapped() && !order.equals(aboard));
        State now = new State(order, atTheControls(pod) instanceof Player, chosen, swapped);
        if (!read.get().equals(now)) {
            pod.setAttached(STATE, Versioned.of(now));
        }
    }
}
