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
    public static final int VERSION = 9;
    private static final int FIRST_VERSION = 1;
    /** The version before the rescue tugs were recorded (#1627): it reads as no tug out. */
    private static final int SECOND_VERSION = 2;
    /** The version before a write-off could be held back (#2118): it reads as none held back. */
    private static final int THIRD_VERSION = 3;
    /** The version before the free Moles were recorded (#2196): every player with a place reads as issued. */
    private static final int FOURTH_VERSION = 4;
    /** The version before the players whose issue was taken back were recorded (#2230): it reads as none. */
    private static final int FIFTH_VERSION = 5;
    /** The version before a move told to nobody was kept for the next login (#2217): it reads as none owed. */
    private static final int SIXTH_VERSION = 6;
    /** The version before a tow home of an owner who was away was kept (#2276): it reads as none owed. */
    private static final int SEVENTH_VERSION = 7;
    /** The version before whoever paid for a wreck was kept until its packs went home (#2736): it reads as none. */
    private static final int EIGHTH_VERSION = 8;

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
     * A write-off an older build filed and had not yet taken: it waited a day. Read, and settled on load ({@link
     * State#withFiledWriteOffsTaken}); never written.
     *
     * @param payer the charter that paid for it; empty for the earliest shape, a bare due time
     */
    private record Filed(Optional<CharterId> payer) {
        static final Codec<Filed> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        CharterId.CODEC.optionalFieldOf("payer").forGetter(Filed::payer))
                .apply(instance, Filed::new));
    }

    /**
     * One player's Mole: the one place a charter member has (ADR 0117). It stays until the pod is scrapped or written
     * off, wrecked or working.
     *
     * @param player  the member who holds the place
     * @param pod     the Mole that holds it
     * @param wrecked the Mole is a wreck now, recorded from the wreck events, so a write-off can be checked without
     *                loading the pod
     * @param filed   the write-off an older build filed for it; empty in all data of this build
     * @param serial  the pod's serial, so a line can name a pod that is not loaded; empty in older data
     */
    public record Slot(UUID player, UUID pod, boolean wrecked, Optional<Filed> filed, Optional<String> serial) {
        private static final Codec<Slot> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.CODEC.fieldOf("player").forGetter(Slot::player),
                        UUIDUtil.CODEC.fieldOf("pod").forGetter(Slot::pod),
                        Codec.BOOL.fieldOf("wrecked").forGetter(Slot::wrecked),
                        Filed.CODEC.optionalFieldOf("write_off").forGetter(slot -> Optional.empty()),
                        Codec.LONG.optionalFieldOf("write_off_due").forGetter(slot -> Optional.empty()),
                        Codec.STRING.optionalFieldOf("serial").forGetter(Slot::serial))
                .apply(
                        instance,
                        (player, pod, wrecked, filed, due, serial) -> new Slot(
                                player,
                                pod,
                                wrecked,
                                filed.or(() -> due.map(at -> new Filed(Optional.empty()))),
                                serial)));

        Slot withWrecked(boolean now) {
            return new Slot(player, pod, now, filed, serial);
        }
    }

    /**
     * A wreck that was given up and is still to be destroyed.
     *
     * @param pod    the wreck
     * @param writer who wrote their own Mole off, and is handed a pack whose pilot is away; empty for a crew's pod, and
     *               for one an older build condemned without saying
     * @param payer  who paid to give it up, told when a pilot's pack goes home from it; empty before version 9
     */
    public record Condemned(UUID pod, Optional<UUID> writer, Optional<UUID> payer) {
        private static final Codec<Condemned> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.CODEC.fieldOf("pod").forGetter(Condemned::pod),
                        UUIDUtil.CODEC.optionalFieldOf("writer").forGetter(Condemned::writer),
                        UUIDUtil.CODEC.optionalFieldOf("payer").forGetter(Condemned::payer))
                .apply(instance, Condemned::new));
    }

    /**
     * Who wrote off a wreck, as versions 5 to 8 saved it, beside the list of the condemned pods. Read and folded into
     * {@link Condemned} on load; never written.
     */
    private record OldWriter(UUID pod, UUID player) {
        private static final Codec<OldWriter> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.CODEC.fieldOf("pod").forGetter(OldWriter::pod),
                        UUIDUtil.CODEC.fieldOf("player").forGetter(OldWriter::player))
                .apply(instance, OldWriter::new));
    }

    /**
     * A pack that went home while the player who paid for its wreck was away, to be told at their next login.
     *
     * @param player who paid
     * @param pilot  the name of the pilot whose pack it is
     * @param serial the wreck's, empty if it has none on record
     */
    public record PackNotice(UUID player, String pilot, Optional<String> serial) {
        private static final Codec<PackNotice> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.CODEC.fieldOf("player").forGetter(PackNotice::player),
                        Codec.STRING.fieldOf("pilot").forGetter(PackNotice::pilot),
                        Codec.STRING.optionalFieldOf("serial").forGetter(PackNotice::serial))
                .apply(instance, PackNotice::new));
    }

    /**
     * A rescue tug a member bought that has not docked or been lost yet (#1627). A member may have any number (#2271).
     *
     * @param player the member who bought it
     * @param pod    the tug
     * @param free   the job gave it for nothing, so nothing is paid back if the hangar takes it back
     */
    public record Tug(UUID player, UUID pod, boolean free) {
        private static final Codec<Tug> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.CODEC.fieldOf("player").forGetter(Tug::player),
                        UUIDUtil.CODEC.fieldOf("pod").forGetter(Tug::pod),
                        // Absent before version 8: every tug reads as paid for.
                        Codec.BOOL.optionalFieldOf("free", false).forGetter(Tug::free))
                .apply(instance, Tug::new));
    }

    /**
     * The hangar's saved state.
     *
     * @param derelict the founding Mole's pod, once placed: the hangar places it once, so a world that has one never gets a second
     * @param founder  the charter that was issued the derelict Mole
     * @param founded  the founding Mole belongs to {@code founder}: it is registered and restored
     * @param held     every pod registered to each charter, recorded when it is registered ({@code PodEvents.REGISTERED}) or, for a pod registered earlier, when it first loads
     * @param issued   every player who has had their free Mole and is due no other, none twice; a player with a place
     * is always one. An operator's release takes the player off it. Absent before version 5 (the players with a place).
     * @param reissued every player whose free Mole was taken back, by an operator or an older build's write-off, so
     *                 that a later one is not their first. Absent before version 6 (none).
     * @param owedMoveNotices the players whose Mole moved to another charter while they were away, to be told at their
     *                 next login. Absent before version 7 (none).
     * @param moles    the Mole of each player who has one. Absent from data saved before the one-Mole rule (it
     * reads as
     *                 none): a Mole of an older world holds no place, except the founding Mole ({@code
     * legacyFoundingPlace}).
     * @param legacyFoundingPlace true for data saved before version 2, whose founding Mole has no place on record yet:
     * it is given to
     *                 the founding charter's Director when it loads, once (see {@code Hangar})
     * @param wrecks   the written-off wrecks that were not destroyed when the write-off took effect: each is destroyed
     *                 when it loads. Absent from older data (none; before version 9 as {@code condemned} and {@code
     *                 writers}, which are folded in).
     * @param tugs     the rescue tugs out, in the order they were bought. Absent before version 3 (none).
     * @param owedTowNotices the players whose Mole a tug brought to the bay while they were away, to be told at their
     *                 next login. Absent before version 8 (none).
     * @param owedPackNotices what the players who paid are still to be told of those packs. Absent before version 9
     *                 (none).
     */
    public record State(
            Optional<UUID> derelict,
            Optional<CharterId> founder,
            boolean founded,
            List<Held> held,
            List<Slot> moles,
            List<Condemned> wrecks,
            boolean legacyFoundingPlace,
            List<Tug> tugs,
            List<UUID> issued,
            List<UUID> reissued,
            List<UUID> owedMoveNotices,
            List<UUID> owedTowNotices,
            List<PackNotice> owedPackNotices) {
        private static final MapCodec<State> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        UUIDUtil.CODEC.optionalFieldOf("derelict").forGetter(State::derelict),
                        CharterId.CODEC.optionalFieldOf("founder").forGetter(State::founder),
                        Codec.BOOL.fieldOf("founded").forGetter(State::founded),
                        Held.CODEC.listOf().fieldOf("held").forGetter(State::held),
                        // Older data's "advanced" list (the retired Company advance, #1679) is not read.
                        Slot.CODEC.listOf().optionalFieldOf("moles", List.of()).forGetter(State::moles),
                        // Versions up to 8. Never written: the wrecks below hold them.
                        UUIDUtil.CODEC
                                .listOf()
                                .optionalFieldOf("condemned", List.of())
                                .forGetter(state -> List.of()),
                        // Absent in version 1, which gave the founding Mole no place: true there.
                        Codec.BOOL
                                .optionalFieldOf("legacy_founding_place", true)
                                .forGetter(State::legacyFoundingPlace),
                        Tug.CODEC.listOf().optionalFieldOf("tugs", List.of()).forGetter(State::tugs),
                        UUIDUtil.CODEC
                                .listOf()
                                .optionalFieldOf("issued", List.of())
                                .forGetter(State::issued),
                        OldWriter.CODEC
                                .listOf()
                                .optionalFieldOf("writers", List.of())
                                .forGetter(state -> List.of()),
                        UUIDUtil.CODEC
                                .listOf()
                                .optionalFieldOf("reissued", List.of())
                                .forGetter(State::reissued),
                        UUIDUtil.CODEC
                                .listOf()
                                .optionalFieldOf("owed_move_notices", List.of())
                                .forGetter(State::owedMoveNotices),
                        UUIDUtil.CODEC
                                .listOf()
                                .optionalFieldOf("owed_tow_notices", List.of())
                                .forGetter(State::owedTowNotices),
                        Condemned.CODEC
                                .listOf()
                                .optionalFieldOf("condemned_wrecks", List.of())
                                .forGetter(State::wrecks),
                        PackNotice.CODEC
                                .listOf()
                                .optionalFieldOf("owed_pack_notices", List.of())
                                .forGetter(State::owedPackNotices))
                .apply(
                        instance,
                        (derelict,
                                founder,
                                founded,
                                held,
                                moles,
                                condemned,
                                legacyPlace,
                                tugs,
                                issued,
                                writers,
                                reissued,
                                owedMoves,
                                owedTows,
                                wrecks,
                                owedPacks) -> new State(
                                derelict,
                                founder,
                                founded,
                                held,
                                moles,
                                folded(condemned, writers, wrecks),
                                legacyPlace,
                                tugs,
                                issued,
                                reissued,
                                owedMoves,
                                owedTows,
                                owedPacks)));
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
                List.of(),
                List.of(),
                List.of(),
                List.of());

        /** {@code wrecks}, and the pods an older version listed as condemned, each with its writer. */
        private static List<Condemned> folded(List<UUID> pods, List<OldWriter> writers, List<Condemned> wrecks) {
            List<Condemned> all = new ArrayList<>(wrecks);
            for (UUID pod : pods) {
                Optional<UUID> writer = writers.stream()
                        .filter(old -> old.pod().equals(pod))
                        .map(OldWriter::player)
                        .findFirst();
                all.add(new Condemned(pod, writer, Optional.empty()));
            }
            return all;
        }

        /** The pods of the condemned wrecks. */
        public List<UUID> condemned() {
            return wrecks.stream().map(Condemned::pod).toList();
        }

        public State {
            held = List.copyOf(held);
            moles = List.copyOf(moles);
            wrecks = List.copyOf(wrecks);
            tugs = List.copyOf(tugs);
            issued = List.copyOf(issued);
            reissued = List.copyOf(reissued);
            owedMoveNotices = List.copyOf(owedMoveNotices);
            owedTowNotices = List.copyOf(owedTowNotices);
            owedPackNotices = List.copyOf(owedPackNotices);
        }

        private State withOwedMoveNotices(List<UUID> now) {
            return new State(
                    derelict,
                    founder,
                    founded,
                    held,
                    moles,
                    wrecks,
                    legacyFoundingPlace,
                    tugs,
                    issued,
                    reissued,
                    now,
                    owedTowNotices,
                    owedPackNotices);
        }

        private State withDerelict(UUID pod) {
            return new State(
                    Optional.of(pod),
                    founder,
                    founded,
                    held,
                    moles,
                    wrecks,
                    legacyFoundingPlace,
                    tugs,
                    issued,
                    reissued,
                    owedMoveNotices,
                    owedTowNotices,
                    owedPackNotices);
        }

        private State withFounder(CharterId charter) {
            return new State(
                    derelict,
                    Optional.of(charter),
                    founded,
                    held,
                    moles,
                    wrecks,
                    legacyFoundingPlace,
                    tugs,
                    issued,
                    reissued,
                    owedMoveNotices,
                    owedTowNotices,
                    owedPackNotices);
        }

        private State withFounded() {
            return new State(
                    derelict,
                    founder,
                    true,
                    held,
                    moles,
                    wrecks,
                    legacyFoundingPlace,
                    tugs,
                    issued,
                    reissued,
                    owedMoveNotices,
                    owedTowNotices,
                    owedPackNotices);
        }

        private State withHeld(List<Held> now) {
            return new State(
                    derelict,
                    founder,
                    founded,
                    now,
                    moles,
                    wrecks,
                    legacyFoundingPlace,
                    tugs,
                    issued,
                    reissued,
                    owedMoveNotices,
                    owedTowNotices,
                    owedPackNotices);
        }

        private State withMoles(List<Slot> now) {
            return new State(
                    derelict,
                    founder,
                    founded,
                    held,
                    now,
                    wrecks,
                    legacyFoundingPlace,
                    tugs,
                    issued,
                    reissued,
                    owedMoveNotices,
                    owedTowNotices,
                    owedPackNotices);
        }

        private State withFoundingPlaceSettled() {
            return new State(
                    derelict,
                    founder,
                    founded,
                    held,
                    moles,
                    wrecks,
                    false,
                    tugs,
                    issued,
                    reissued,
                    owedMoveNotices,
                    owedTowNotices,
                    owedPackNotices);
        }

        private State withWrecks(List<Condemned> now) {
            return new State(
                    derelict,
                    founder,
                    founded,
                    held,
                    moles,
                    now,
                    legacyFoundingPlace,
                    tugs,
                    issued,
                    reissued,
                    owedMoveNotices,
                    owedTowNotices,
                    owedPackNotices);
        }

        private State withOwedPackNotices(List<PackNotice> now) {
            return new State(
                    derelict,
                    founder,
                    founded,
                    held,
                    moles,
                    wrecks,
                    legacyFoundingPlace,
                    tugs,
                    issued,
                    reissued,
                    owedMoveNotices,
                    owedTowNotices,
                    now);
        }

        private State withOwedTowNotices(List<UUID> now) {
            return new State(
                    derelict,
                    founder,
                    founded,
                    held,
                    moles,
                    wrecks,
                    legacyFoundingPlace,
                    tugs,
                    issued,
                    reissued,
                    owedMoveNotices,
                    now,
                    owedPackNotices);
        }

        private State withTugs(List<Tug> now) {
            return new State(
                    derelict,
                    founder,
                    founded,
                    held,
                    moles,
                    wrecks,
                    legacyFoundingPlace,
                    now,
                    issued,
                    reissued,
                    owedMoveNotices,
                    owedTowNotices,
                    owedPackNotices);
        }

        private State withIssued(List<UUID> now) {
            return new State(
                    derelict,
                    founder,
                    founded,
                    held,
                    moles,
                    wrecks,
                    legacyFoundingPlace,
                    tugs,
                    now,
                    reissued,
                    owedMoveNotices,
                    owedTowNotices,
                    owedPackNotices);
        }

        /** With {@code player} recorded as issued. */
        private State issuedTo(UUID player) {
            Set<UUID> all = new LinkedHashSet<>(issued);
            all.add(player);
            return withIssued(List.copyOf(all));
        }

        /** With the wreck {@code pod} condemned, written off by {@code writer} and paid for by {@code payer}. */
        private State condemning(UUID pod, Optional<UUID> writer, Optional<UUID> payer) {
            List<Condemned> all = new ArrayList<>(wrecks);
            all.add(new Condemned(pod, writer, payer));
            return withWrecks(all);
        }

        /** With the place that {@code pod} holds free. */
        private State withoutPlaceOf(UUID pod) {
            return withMoles(
                    moles.stream().filter(slot -> !slot.pod().equals(pod)).toList());
        }

        /** With {@code player} due a free Mole again, which is not their first. */
        private State notIssuedTo(UUID player) {
            Set<UUID> all = new LinkedHashSet<>(reissued);
            all.add(player);
            return new State(
                    derelict,
                    founder,
                    founded,
                    held,
                    moles,
                    wrecks,
                    legacyFoundingPlace,
                    tugs,
                    issued.stream().filter(id -> !id.equals(player)).toList(),
                    List.copyOf(all),
                    owedMoveNotices,
                    owedTowNotices,
                    owedPackNotices);
        }

        /**
         * Data from before version 5 may hold a write-off that was paid and still waiting: it takes effect on load,
         * with no debt, the wreck condemned and its owner due a free Mole. A filed slot that is not a wreck keeps its
         * Mole.
         */
        private State withFiledWriteOffsTaken() {
            State state = this;
            for (Slot slot : moles) {
                if (slot.filed().isEmpty() || !slot.wrecked()) {
                    continue;
                }
                state = state.condemning(slot.pod(), Optional.of(slot.player()), Optional.empty())
                        .withoutPlaceOf(slot.pod())
                        .notIssuedTo(slot.player());
            }
            return state;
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
                    State.BODY,
                    FIFTH_VERSION,
                    State.BODY,
                    SIXTH_VERSION,
                    State.BODY,
                    SEVENTH_VERSION,
                    State.BODY,
                    EIGHTH_VERSION,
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
        this.saved = SavedState.load(
                ID, VERSION, loaded, state -> state.withPlacesIssued().withFiledWriteOffsTaken());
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

    /** Records the charter that got the derelict Mole. It is the first one: a second call throws. */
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

    /**
     * Gives {@code player} their one place, held by {@code pod}. A player with a place already, or a pod that holds
     * one, throws.
     */
    void claim(UUID player, UUID pod, boolean wrecked, Optional<String> serial) {
        if (slotOf(player).isPresent() || slotHolding(pod).isPresent()) {
            throw new IllegalStateException("player " + player + " or pod " + pod + " holds a Mole place already");
        }
        change(old -> {
            List<Slot> moles = new ArrayList<>(old.moles());
            moles.add(new Slot(player, pod, wrecked, Optional.empty(), serial));
            return old.withMoles(moles).issuedTo(player);
        });
    }

    /** Whether {@code player} is due a Mole for free: their first, or one for a place an operator freed. */
    public boolean isDue(UUID player) {
        return slotOf(player).isEmpty() && !state().issued().contains(player);
    }

    /** Whether the next Mole of {@code player} would be their first: a free one, with none taken back before. */
    boolean isFirstIssue(UUID player) {
        return isDue(player) && !state().reissued().contains(player);
    }

    /** Forgets that {@code player} had a Mole: the next one is free. */
    void forgetIssue(UUID player) {
        change(old -> old.notIssuedTo(player));
    }

    /** Records that {@code player} is owed the line saying their Mole moved. */
    void oweMoveNotice(UUID player) {
        if (state().owedMoveNotices().contains(player)) {
            return;
        }
        change(old -> {
            List<UUID> owed = new ArrayList<>(old.owedMoveNotices());
            owed.add(player);
            return old.withOwedMoveNotices(owed);
        });
    }

    /** Whether {@code player} was owed the line saying their Mole moved; they are not owed it after this. */
    boolean takeMoveNotice(UUID player) {
        if (!state().owedMoveNotices().contains(player)) {
            return false;
        }
        change(old -> old.withOwedMoveNotices(
                old.owedMoveNotices().stream().filter(id -> !id.equals(player)).toList()));
        return true;
    }

    /** Records that {@code player} is owed the line saying a tug brought their Mole home. */
    void oweTowNotice(UUID player) {
        if (state().owedTowNotices().contains(player)) {
            return;
        }
        change(old -> {
            List<UUID> owed = new ArrayList<>(old.owedTowNotices());
            owed.add(player);
            return old.withOwedTowNotices(owed);
        });
    }

    /** Whether {@code player} was owed the line saying their Mole came home; they are not owed it after this. */
    boolean takeTowNotice(UUID player) {
        if (!state().owedTowNotices().contains(player)) {
            return false;
        }
        change(old -> old.withOwedTowNotices(
                old.owedTowNotices().stream().filter(id -> !id.equals(player)).toList()));
        return true;
    }

    /** Records a pod as {@code charter}'s and no other's. */
    void moveHeld(CharterId charter, UUID pod) {
        change(old -> old.withHeld(old.held().stream()
                .map(entry -> new Held(
                        entry.charter(),
                        entry.pods().stream().filter(id -> !id.equals(pod)).toList()))
                .toList()));
        hold(charter, pod);
    }

    /**
     * Records that the pod holding a place is a wreck, or is not any more. A pod that holds no place changes nothing.
     */
    void markWrecked(UUID pod, boolean wrecked) {
        changeSlot(pod, slot -> slot.withWrecked(wrecked));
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
        change(old -> old.withoutPlaceOf(pod));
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
    void condemn(UUID pod, Optional<UUID> writer, Optional<UUID> payer) {
        if (isCondemned(pod)) {
            return;
        }
        change(old -> old.condemning(pod, writer, payer));
    }

    boolean isCondemned(UUID pod) {
        return state().condemned().contains(pod);
    }

    /** Who wrote off the condemned wreck {@code pod}; empty for a crew's pod, or one condemned by an older build. */
    Optional<UUID> writerOf(UUID pod) {
        return condemnedWreck(pod).flatMap(Condemned::writer);
    }

    /** Who paid to give up the condemned wreck {@code pod}; empty for one condemned before version 9. */
    Optional<UUID> payerOf(UUID pod) {
        return condemnedWreck(pod).flatMap(Condemned::payer);
    }

    private Optional<Condemned> condemnedWreck(UUID pod) {
        return state().wrecks().stream()
                .filter(wreck -> wreck.pod().equals(pod))
                .findFirst();
    }

    /** Records that a player is still to be told of a pack that went home. */
    void owePackNotice(PackNotice notice) {
        change(old -> {
            List<PackNotice> owed = new ArrayList<>(old.owedPackNotices());
            owed.add(notice);
            return old.withOwedPackNotices(owed);
        });
    }

    /** What {@code player} is owed of packs that went home; they are not owed it after this. */
    List<PackNotice> takePackNotices(UUID player) {
        List<PackNotice> owed = state().owedPackNotices().stream()
                .filter(notice -> notice.player().equals(player))
                .toList();
        if (!owed.isEmpty()) {
            change(old -> old.withOwedPackNotices(old.owedPackNotices().stream()
                    .filter(notice -> !notice.player().equals(player))
                    .toList()));
        }
        return owed;
    }

    /** Forgets a condemned pod once it is destroyed. */
    void forgetCondemned(UUID pod) {
        if (isCondemned(pod)) {
            change(old -> old.withWrecks(old.wrecks().stream()
                    .filter(wreck -> !wreck.pod().equals(pod))
                    .toList()));
        }
    }

    /** The rescue tugs {@code player} has out, in the order they were bought. */
    public List<Tug> tugsOf(UUID player) {
        return state().tugs().stream()
                .filter(tug -> tug.player().equals(player))
                .toList();
    }

    /** The tug {@code player} bought last of those they have out, if they have one. */
    public Optional<Tug> tugOf(UUID player) {
        List<Tug> own = tugsOf(player);
        return own.isEmpty() ? Optional.empty() : Optional.of(own.getLast());
    }

    /** The record of the tug {@code pod}, whoever bought it, until it docks or is lost. */
    public Optional<Tug> tug(UUID pod) {
        return state().tugs().stream().filter(tug -> tug.pod().equals(pod)).findFirst();
    }

    /**
     * Whether {@code pod} is on record as a tug that is out, a member's Mole, a charter's pod, the founding Mole or a
     * condemned wreck. No is proof that it is gone, or was never anybody's; yes is no proof that it still exists,
     * because {@link State#held} keeps a charter's destroyed pods, which the price of the next one counts.
     */
    boolean isOnRecord(UUID pod) {
        return isTugOut(pod)
                || slotHolding(pod).isPresent()
                || isCondemned(pod)
                || state().derelict().equals(Optional.of(pod))
                || state().held().stream().anyMatch(entry -> entry.pods().contains(pod));
    }

    /** True while the tug {@code pod} is out. */
    boolean isTugOut(UUID pod) {
        return tug(pod).isPresent();
    }

    /** Records that {@code player} has the tug {@code pod} out. */
    void holdTug(UUID player, UUID pod, boolean free) {
        change(old -> {
            List<Tug> tugs = new ArrayList<>(old.tugs());
            tugs.add(new Tug(player, pod, free));
            return old.withTugs(tugs);
        });
    }

    /** Forgets the tug {@code pod}: it docked, was lost or was removed. One not on record changes nothing. */
    void releaseTug(UUID pod) {
        if (isTugOut(pod)) {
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
