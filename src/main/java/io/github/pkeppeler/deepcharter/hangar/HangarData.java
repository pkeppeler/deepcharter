package io.github.pkeppeler.deepcharter.hangar;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * What the hangar remembers, saved with the world: the founding Mole (the derelict placed once when the colony was built),
 * the charter that got it, the pods each charter got from the hangar, and which players have had their free Mole
 * (#2196).
 *
 * <p>The saved form has a {@link #VERSION}. Data of another version loads as unreadable and is written back unchanged, and
 * every use of it throws, as for {@code ColonySite}. Callbacks go through {@link #readable}, which never throws.
 */
public final class HangarData extends SavedData {
    public static final int VERSION = 5;
    private static final int FIRST_VERSION = 1;
    /** The version before the rescue tugs were recorded (#1627): it reads as no tug out. */
    private static final int SECOND_VERSION = 2;
    /** The version before a write-off could be held back (#2118): it reads as none held back. */
    private static final int THIRD_VERSION = 3;
    /** The version before the free Moles were recorded (#2196): every player with a place reads as issued. */
    private static final int FOURTH_VERSION = 4;

    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hangar");

    /** The pods of one charter that the hangar knows. */
    public record Held(CharterId charter, List<UUID> pods) {
        private static final Codec<Held> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        CharterId.CODEC.fieldOf("charter").forGetter(Held::charter),
                        UUIDUtil.CODEC.listOf().fieldOf("pods").forGetter(Held::pods))
                .apply(instance, Held::new));

        public Held {
            pods = List.copyOf(pods);
        }
    }

    /**
     * A filed write-off.
     *
     * @param due   the game time at which it takes effect
     * @param payer the charter that paid for it, to be refunded if the wreck is restored first; empty for a filing read
     *              from the earlier shape (a bare due time), which has nobody to refund
     * @param paid  what it cost, in dollars
     * @param heldBack the wreck was found, when the write-off was due, to hold data of a version this build cannot
     *              read (#2118): the write-off waits, with the place held, until the wreck is found readable, also
     *              while it is not loaded
     */
    public record WriteOff(long due, Optional<CharterId> payer, long paid, boolean heldBack) {
        private static final Codec<WriteOff> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Codec.LONG.fieldOf("due").forGetter(WriteOff::due),
                        CharterId.CODEC.optionalFieldOf("payer").forGetter(WriteOff::payer),
                        Codec.LONG.fieldOf("paid").forGetter(WriteOff::paid),
                        Codec.BOOL.optionalFieldOf("held_back", false).forGetter(WriteOff::heldBack))
                .apply(instance, WriteOff::new));

        /** A write-off filed now, not held back. */
        public WriteOff(long due, Optional<CharterId> payer, long paid) {
            this(due, payer, paid, false);
        }
    }

    /**
     * One player's Mole: the one place a charter member has (ADR 0117). It stays until the pod is scrapped or
     * written off, wrecked or working.
     *
     * @param player   the member who holds the place
     * @param pod      the Mole that holds it
     * @param wrecked  the Mole is a wreck now, recorded from the wreck events, so a write-off can be checked without
     * loading the pod
     * @param writeOff the filed write-off, if there is one
     */
    public record Slot(UUID player, UUID pod, boolean wrecked, Optional<WriteOff> writeOff) {
        private static final Codec<Slot> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.CODEC.fieldOf("player").forGetter(Slot::player),
                        UUIDUtil.CODEC.fieldOf("pod").forGetter(Slot::pod),
                        Codec.BOOL.fieldOf("wrecked").forGetter(Slot::wrecked),
                        WriteOff.CODEC.optionalFieldOf("write_off").forGetter(Slot::writeOff),
                        // The shape of the first build of this rule: a bare due time. Read, never written.
                        Codec.LONG.optionalFieldOf("write_off_due").forGetter(slot -> Optional.empty()))
                .apply(
                        instance,
                        (player, pod, wrecked, writeOff, legacyDue) -> new Slot(
                                player,
                                pod,
                                wrecked,
                                writeOff.or(() -> legacyDue.map(due -> new WriteOff(due, Optional.empty(), 0))))));

        /** The game time at which the filed write-off takes effect, if one is filed. */
        public Optional<Long> writeOffDue() {
            return writeOff.map(WriteOff::due);
        }

        Slot withWrecked(boolean now) {
            return new Slot(player, pod, now, writeOff);
        }

        Slot withWriteOff(Optional<WriteOff> now) {
            return new Slot(player, pod, wrecked, now);
        }
    }

    /**
     * A Mole the Company owes a player for a written-off wreck (#2196). It is issued on the charter that paid for the
     * write-off and on no other, so leaving a charter never carries what it bought on credit to another.
     *
     * @param player  the member who is owed
     * @param charter the charter that paid for the write-off
     */
    public record Owed(UUID player, CharterId charter) {
        private static final Codec<Owed> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.CODEC.fieldOf("player").forGetter(Owed::player),
                        CharterId.CODEC.fieldOf("charter").forGetter(Owed::charter))
                .apply(instance, Owed::new));
    }

    /**
     * A rescue tug a member bought that has not docked or been lost yet (#1627): one each, so tugs cannot fill the bay.
     *
     * @param player the member who bought it
     * @param pod    the tug
     */
    public record Tug(UUID player, UUID pod) {
        private static final Codec<Tug> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.CODEC.fieldOf("player").forGetter(Tug::player),
                        UUIDUtil.CODEC.fieldOf("pod").forGetter(Tug::pod))
                .apply(instance, Tug::new));
    }

    /**
     * The hangar's saved state.
     *
     * @param derelict the founding Mole's pod, once placed: the hangar places it once, so a world that has one never gets a second
     * @param founder  the charter that was issued the founding Mole
     * @param founded  the founding Mole belongs to {@code founder}: it is registered and restored
     * @param held     every pod registered to each charter, recorded when it is registered ({@code PodEvents.REGISTERED}) or, for a pod registered earlier, when it first loads
     * @param issued   every player who has had their free Mole, none twice; a player with a place is always one.
     *                 Absent before version 5 (the players with a place).
     * @param owed     the replacements owed for written-off wrecks, one at most for each player. Absent before
     *                 version 5 (none).
     * @param moles    the Mole of each player who has one. Absent from data saved before the one-Mole rule (it
     * reads as
     *                 none): a Mole of an older world holds no place, except the founding Mole ({@code
     * legacyFoundingPlace}).
     * @param legacyFoundingPlace true for data saved before version 2, whose founding Mole has no place on record yet:
     * it is given to
     *                 the founding charter's Director when it loads, once (see {@code Hangar})
     * @param condemned the pods of written-off wrecks that were not loaded when the write-off took effect: each is
     * destroyed when it
     *                 loads. Absent from older data (none).
     * @param tugs     the rescue tugs out, one at most for each member. Absent before version 3 (none).
     */
    public record State(
            Optional<UUID> derelict,
            Optional<CharterId> founder,
            boolean founded,
            List<Held> held,
            List<Slot> moles,
            List<UUID> condemned,
            boolean legacyFoundingPlace,
            List<Tug> tugs,
            List<UUID> issued,
            List<Owed> owed) {
        private static final MapCodec<State> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        UUIDUtil.CODEC.optionalFieldOf("derelict").forGetter(State::derelict),
                        CharterId.CODEC.optionalFieldOf("founder").forGetter(State::founder),
                        Codec.BOOL.fieldOf("founded").forGetter(State::founded),
                        Held.CODEC.listOf().fieldOf("held").forGetter(State::held),
                        // Older data's "advanced" list (the retired Company advance, #1679) is not read.
                        Slot.CODEC.listOf().optionalFieldOf("moles", List.of()).forGetter(State::moles),
                        UUIDUtil.CODEC
                                .listOf()
                                .optionalFieldOf("condemned", List.of())
                                .forGetter(State::condemned),
                        // Absent in version 1, which gave the founding Mole no place: true there.
                        Codec.BOOL
                                .optionalFieldOf("legacy_founding_place", true)
                                .forGetter(State::legacyFoundingPlace),
                        Tug.CODEC.listOf().optionalFieldOf("tugs", List.of()).forGetter(State::tugs),
                        UUIDUtil.CODEC
                                .listOf()
                                .optionalFieldOf("issued", List.of())
                                .forGetter(State::issued),
                        Owed.CODEC.listOf().optionalFieldOf("owed", List.of()).forGetter(State::owed))
                .apply(instance, State::new));
        static final State EMPTY = new State(
                Optional.empty(),
                Optional.empty(),
                false,
                List.of(),
                List.of(),
                List.of(),
                false,
                List.of(),
                List.of(),
                List.of());

        public State {
            held = List.copyOf(held);
            moles = List.copyOf(moles);
            condemned = List.copyOf(condemned);
            tugs = List.copyOf(tugs);
            issued = List.copyOf(issued);
            owed = List.copyOf(owed);
        }

        private State withDerelict(UUID pod) {
            return new State(
                    Optional.of(pod),
                    founder,
                    founded,
                    held,
                    moles,
                    condemned,
                    legacyFoundingPlace,
                    tugs,
                    issued,
                    owed);
        }

        private State withFounder(CharterId charter) {
            return new State(
                    derelict,
                    Optional.of(charter),
                    founded,
                    held,
                    moles,
                    condemned,
                    legacyFoundingPlace,
                    tugs,
                    issued,
                    owed);
        }

        private State withFounded() {
            return new State(derelict, founder, true, held, moles, condemned, legacyFoundingPlace, tugs, issued, owed);
        }

        private State withHeld(List<Held> now) {
            return new State(
                    derelict, founder, founded, now, moles, condemned, legacyFoundingPlace, tugs, issued, owed);
        }

        private State withMoles(List<Slot> now) {
            return new State(derelict, founder, founded, held, now, condemned, legacyFoundingPlace, tugs, issued, owed);
        }

        private State withFoundingPlaceSettled() {
            return new State(derelict, founder, founded, held, moles, condemned, false, tugs, issued, owed);
        }

        private State withCondemned(List<UUID> now) {
            return new State(derelict, founder, founded, held, moles, now, legacyFoundingPlace, tugs, issued, owed);
        }

        private State withTugs(List<Tug> now) {
            return new State(
                    derelict, founder, founded, held, moles, condemned, legacyFoundingPlace, now, issued, owed);
        }

        private State withIssued(List<UUID> nowIssued, List<Owed> nowOwed) {
            return new State(
                    derelict, founder, founded, held, moles, condemned, legacyFoundingPlace, tugs, nowIssued, nowOwed);
        }

        /** With {@code player} recorded as issued, and owed nothing. */
        private State issuedTo(UUID player) {
            Set<UUID> all = new LinkedHashSet<>(issued);
            all.add(player);
            return withIssued(
                    List.copyOf(all),
                    owed.stream()
                            .filter(entry -> !entry.player().equals(player))
                            .toList());
        }

        /** Data from before version 5 recorded no issues: a player with a place has had their Mole. */
        private State withPlacesIssued() {
            State state = this;
            for (Slot slot : moles) {
                if (!state.issued.contains(slot.player())) {
                    state = state.issuedTo(slot.player());
                }
            }
            return state;
        }
    }

    private static final Codec<Versioned<State>> VERSIONED_CODEC = Versioned.codec(
            VERSION,
            State.BODY,
            Map.of(
                    FIRST_VERSION,
                    State.BODY,
                    SECOND_VERSION,
                    State.BODY,
                    THIRD_VERSION,
                    State.BODY,
                    FOURTH_VERSION,
                    State.BODY));
    /** The codec of the saved data, which never fails to decode. */
    public static final Codec<HangarData> CODEC = VERSIONED_CODEC.xmap(HangarData::new, HangarData::versioned);
    // Datafixer type: as for CharterData (ADR 0007), vanilla's fixers find nothing of theirs in a file that carries our
    // own version.
    public static final SavedDataType<HangarData> TYPE =
            new SavedDataType<>(ID, HangarData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<State> saved;

    public HangarData() {
        this.saved = SavedState.fresh(ID, VERSION, State.EMPTY);
    }

    private HangarData(Versioned<State> loaded) {
        this.saved = SavedState.load(ID, VERSION, loaded, State::withPlacesIssued);
    }

    /** The world's hangar data. Call on the server thread. */
    public static HangarData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    /** The world's hangar data if it is readable; otherwise empty, after logging that once per data. Never throws. */
    public static Optional<HangarData> readable(MinecraftServer server) {
        return Optional.of(get(server)).filter(HangarData::isReadable);
    }

    private Versioned<State> versioned() {
        return saved.versioned(state -> state);
    }

    /** False (logged once) when the saved data is of a version this build cannot read: every other method then throws. */
    public boolean isReadable() {
        return saved.isReadable();
    }

    public State state() {
        return saved.orThrow();
    }

    private void change(UnaryOperator<State> change) {
        saved.set(change.apply(state()));
        setDirty();
    }

    /** Records the founding Mole. It is placed once: a second call throws. */
    void placeDerelict(UUID pod) {
        if (state().derelict().isPresent()) {
            throw new IllegalStateException("the founding Mole is placed already");
        }
        change(old -> old.withDerelict(pod));
    }

    /** Records the charter that got the founding Mole. It is the first one: a second call throws. */
    void setFounder(CharterId charter) {
        if (state().founder().isPresent()) {
            throw new IllegalStateException("the founding Mole has a founder already");
        }
        change(old -> old.withFounder(charter));
    }

    /** Records that the founding Mole is registered to its founder and works. */
    void markFounded() {
        change(old -> old.withFounded());
    }

    /** Records a pod as the charter's. Recording it twice changes nothing. */
    void hold(CharterId charter, UUID pod) {
        if (held(charter).contains(pod)) {
            return;
        }
        change(old -> {
            List<Held> held = new ArrayList<>(old.held());
            Set<UUID> pods = new LinkedHashSet<>(held(old, charter));
            pods.add(pod);
            held.removeIf(entry -> entry.charter().equals(charter));
            held.add(new Held(charter, List.copyOf(pods)));
            return old.withHeld(held);
        });
    }

    /** The Mole of {@code player}, if they have one. */
    public Optional<Slot> slotOf(UUID player) {
        return state().moles().stream()
                .filter(slot -> slot.player().equals(player))
                .findFirst();
    }

    /** The place that {@code pod} holds, if it holds one. */
    public Optional<Slot> slotHolding(UUID pod) {
        return state().moles().stream().filter(slot -> slot.pod().equals(pod)).findFirst();
    }

    /** Every place with a filed write-off, so the tick can settle the ones that are due. */
    List<Slot> writeOffs() {
        return state().moles().stream()
                .filter(slot -> slot.writeOff().isPresent())
                .toList();
    }

    /**
     * Gives {@code player} their one place, held by {@code pod}. A player with a place already, or a pod that holds
     * one, throws.
     */
    void claim(UUID player, UUID pod, boolean wrecked) {
        if (slotOf(player).isPresent() || slotHolding(pod).isPresent()) {
            throw new IllegalStateException("player " + player + " or pod " + pod + " holds a Mole place already");
        }
        change(old -> {
            List<Slot> moles = new ArrayList<>(old.moles());
            moles.add(new Slot(player, pod, wrecked, Optional.empty()));
            return old.withMoles(moles).issuedTo(player);
        });
    }

    /** Whether {@code player}, on {@code charter}, is due a Mole for free: their first, or one owed for a write-off. */
    public boolean isDue(UUID player, CharterId charter) {
        return slotOf(player).isEmpty()
                && (!state().issued().contains(player) || owedAt(player).equals(Optional.of(charter)));
    }

    /** The charter that {@code player}'s replacement Mole waits on, if one is owed. */
    public Optional<CharterId> owedAt(UUID player) {
        return state().owed().stream()
                .filter(entry -> entry.player().equals(player))
                .map(Owed::charter)
                .findFirst();
    }

    /** Records that {@code player} is owed a replacement Mole on {@code charter}. */
    void owe(UUID player, CharterId charter) {
        change(old -> {
            List<Owed> owed = new ArrayList<>(old.owed());
            owed.removeIf(entry -> entry.player().equals(player));
            owed.add(new Owed(player, charter));
            return old.withIssued(old.issued(), owed);
        });
    }

    /** Forgets that {@code player} had a Mole: the next one, on whatever charter, is free. */
    void forgetIssue(UUID player) {
        change(old -> old.withIssued(
                old.issued().stream().filter(id -> !id.equals(player)).toList(),
                old.owed().stream()
                        .filter(entry -> !entry.player().equals(player))
                        .toList()));
    }

    /**
     * Records that the pod holding a place is a wreck, or is not any more. A pod that holds no place changes nothing.
     */
    void markWrecked(UUID pod, boolean wrecked) {
        changeSlot(pod, slot -> slot.withWrecked(wrecked));
    }

    /** Files a write-off. A pod that holds no place throws. */
    void fileWriteOff(UUID pod, WriteOff writeOff) {
        if (slotHolding(pod).isEmpty()) {
            throw new IllegalStateException("pod " + pod + " holds no Mole place to write off");
        }
        changeSlot(pod, slot -> slot.withWriteOff(Optional.of(writeOff)));
    }

    /**
     * Records that the write-off filed for {@code pod} waits on data this build cannot read; returns false when it was
     * held back already, or none is filed.
     */
    boolean holdBackWriteOff(UUID pod) {
        Optional<WriteOff> filed = slotHolding(pod).flatMap(Slot::writeOff);
        if (filed.isEmpty() || filed.get().heldBack()) {
            return false;
        }
        WriteOff held = filed.get();
        changeSlot(
                pod, slot -> slot.withWriteOff(Optional.of(new WriteOff(held.due(), held.payer(), held.paid(), true))));
        return true;
    }

    /** Takes back a filed write-off: it never takes effect. A pod with none changes nothing. */
    void cancelWriteOff(UUID pod) {
        changeSlot(pod, slot -> slot.withWriteOff(Optional.empty()));
    }

    /** Records that the founding Mole's place is settled, so the migration of an older world runs once. */
    void settleFoundingPlace() {
        if (state().legacyFoundingPlace()) {
            change(State::withFoundingPlaceSettled);
        }
    }

    /** Frees the place that {@code pod} holds. A pod that holds none changes nothing. */
    void release(UUID pod) {
        if (slotHolding(pod).isEmpty()) {
            return;
        }
        change(old -> old.withMoles(
                old.moles().stream().filter(slot -> !slot.pod().equals(pod)).toList()));
    }

    private void changeSlot(UUID pod, UnaryOperator<Slot> change) {
        if (slotHolding(pod).isEmpty()) {
            return;
        }
        change(old -> old.withMoles(old.moles().stream()
                .map(slot -> slot.pod().equals(pod) ? change.apply(slot) : slot)
                .toList()));
    }

    /** Marks a written-off pod that was not loaded: it is destroyed when it loads. */
    void condemn(UUID pod) {
        if (isCondemned(pod)) {
            return;
        }
        change(old -> {
            List<UUID> condemned = new ArrayList<>(old.condemned());
            condemned.add(pod);
            return old.withCondemned(condemned);
        });
    }

    boolean isCondemned(UUID pod) {
        return state().condemned().contains(pod);
    }

    /** Forgets a condemned pod once it is destroyed. */
    void forgetCondemned(UUID pod) {
        if (isCondemned(pod)) {
            change(old -> old.withCondemned(
                    old.condemned().stream().filter(id -> !id.equals(pod)).toList()));
        }
    }

    /** The rescue tug {@code player} has out, if they have one. */
    public Optional<Tug> tugOf(UUID player) {
        return state().tugs().stream()
                .filter(tug -> tug.player().equals(player))
                .findFirst();
    }

    /** Records that {@code player} has the tug {@code pod} out. A player with one out already throws. */
    void holdTug(UUID player, UUID pod) {
        if (tugOf(player).isPresent()) {
            throw new IllegalStateException("player " + player + " has a tug out already");
        }
        change(old -> {
            List<Tug> tugs = new ArrayList<>(old.tugs());
            tugs.add(new Tug(player, pod));
            return old.withTugs(tugs);
        });
    }

    /** Forgets the tug {@code pod}: it docked, was lost or was removed. One not on record changes nothing. */
    void releaseTug(UUID pod) {
        if (state().tugs().stream().anyMatch(tug -> tug.pod().equals(pod))) {
            change(old -> old.withTugs(
                    old.tugs().stream().filter(tug -> !tug.pod().equals(pod)).toList()));
        }
    }

    /** The pods recorded as the charter's. */
    public Set<UUID> held(CharterId charter) {
        return held(state(), charter);
    }

    private static Set<UUID> held(State from, CharterId charter) {
        return from.held().stream()
                .filter(entry -> entry.charter().equals(charter))
                .flatMap(entry -> entry.pods().stream())
                .collect(Collectors.toUnmodifiableSet());
    }
}
