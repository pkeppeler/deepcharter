package io.github.pkeppeler.deepcharter.playlog;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.pod.HullCause;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.StringRepresentable;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * What the play log must remember between two lines, saved with the world so that a restart or a logoff loses no dive:
 * the players in the order they joined, which gives each their number, the dives still out and the losses whose pilot
 * has not dived since. The UUIDs stay here; none is written to the log.
 *
 * <p>The saved form has a {@link #VERSION}. Version 1 had no {@code people} and is still read. Data of another
 * version loads as unreadable and is written back unchanged (ADR 0007).
 */
public final class PlayLogData extends SavedData {
    public static final int VERSION = 2;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "play_log");

    private static final Codec<HullCause> HULL_CAUSE = Codec.STRING.comapFlatMap(
            name -> Arrays.stream(HullCause.values())
                    .filter(cause -> word(cause).equals(name))
                    .findFirst()
                    .map(DataResult::success)
                    .orElseGet(() -> DataResult.error(() -> "no hull cause " + name)),
            PlayLogData::word);

    /** How a constant is written, in the saved data and in a line. */
    static String word(Enum<?> constant) {
        return constant.name().toLowerCase(Locale.ROOT);
    }

    /** Why a dive came home. */
    enum Ended implements StringRepresentable {
        FUEL,
        FULL_HOLD,
        WEIGHT,
        TURNED_BACK,
        TELEPORTED,
        WRECK;

        static final Codec<Ended> CODEC = StringRepresentable.fromEnum(Ended::values);

        @Override
        public String getSerializedName() {
            return word(this);
        }
    }

    /** What became of a dive and its haul. Only a sale and a work order pay. */
    enum Result {
        SALE,
        ORDER,
        WITHDRAWN,
        DUMPED,
        NOTHING,
        KEPT,
        LEFT_POD,
        WRECK
    }

    /** What became of a lost pod. */
    enum Outcome implements StringRepresentable {
        RESTORED,
        GIVEN_UP,
        TOWED_HOME,
        LEFT;

        static final Codec<Outcome> CODEC = StringRepresentable.fromEnum(Outcome::values);

        @Override
        public String getSerializedName() {
            return word(this);
        }
    }

    /**
     * One dive still out, keyed by its pilot. Its clocks are the pilot's play time in ticks, never a rider's.
     *
     * @param pilot      who flew it out, and owns the dive
     * @param pod        the pod that is out
     * @param crew       everyone else seen aboard
     * @param start      the pilot's play time when it left
     * @param seen       their play time when it was last looked at, or when it came home
     * @param aboard     the ticks of it the pilot has been in the pod
     * @param arrived    whether it has come home and waits for its haul to go
     * @param ended      why it came home, once it has
     * @param teleported whether an emergency teleporter took it
     * @param before     the hold as it left, which an earlier dive counted
     * @param hold       the hold at the last look before it came home
     * @param hull       hull lost, by cause
     * @param beats      beats of layer 7 met with the drill in bone, {@code jarred} and {@code kept}
     */
    record Dive(
            UUID pilot,
            UUID pod,
            List<UUID> crew,
            long start,
            long seen,
            long aboard,
            boolean arrived,
            Optional<Ended> ended,
            boolean teleported,
            Build build,
            Reach reach,
            Hold before,
            Hold hold,
            Burn burn,
            Map<HullCause, Float> hull,
            Map<String, Integer> beats) {
        static final Codec<Dive> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.STRING_CODEC.fieldOf("pilot").forGetter(Dive::pilot),
                        UUIDUtil.STRING_CODEC.fieldOf("pod").forGetter(Dive::pod),
                        UUIDUtil.STRING_CODEC.listOf().fieldOf("crew").forGetter(Dive::crew),
                        Codec.LONG.fieldOf("start").forGetter(Dive::start),
                        Codec.LONG.fieldOf("seen").forGetter(Dive::seen),
                        Codec.LONG.fieldOf("aboard").forGetter(Dive::aboard),
                        Codec.BOOL.fieldOf("arrived").forGetter(Dive::arrived),
                        Ended.CODEC.optionalFieldOf("ended").forGetter(Dive::ended),
                        Codec.BOOL.fieldOf("teleported").forGetter(Dive::teleported),
                        Build.CODEC.fieldOf("build").forGetter(Dive::build),
                        Reach.CODEC.fieldOf("reach").forGetter(Dive::reach),
                        Hold.CODEC.fieldOf("before").forGetter(Dive::before),
                        Hold.CODEC.fieldOf("hold").forGetter(Dive::hold),
                        Burn.CODEC.fieldOf("burn").forGetter(Dive::burn),
                        Codec.unboundedMap(HULL_CAUSE, Codec.FLOAT)
                                .fieldOf("hull")
                                .forGetter(Dive::hull),
                        // Of version 2 as it stands: a dive saved before the beat was built has met none.
                        Codec.unboundedMap(Codec.STRING, Codec.INT)
                                .optionalFieldOf("beats", Map.of())
                                .forGetter(Dive::beats))
                .apply(instance, Dive::new));

        Dive {
            crew = List.copyOf(crew);
            hull = Map.copyOf(hull);
            beats = Map.copyOf(beats);
        }

        /** With the pilot's clock moved on to {@code now}, counting it as time in the pod when {@code inPod}. */
        Dive at(long now, boolean inPod) {
            long more = inPod ? Math.max(0, now - seen) : 0;
            return new Dive(
                    pilot,
                    pod,
                    crew,
                    start,
                    now,
                    aboard + more,
                    arrived,
                    ended,
                    teleported,
                    build,
                    reach,
                    before,
                    hold,
                    burn,
                    hull,
                    beats);
        }

        Dive looked(List<UUID> newCrew, Build newBuild, Reach newReach, Hold newHold, Burn newBurn) {
            return new Dive(
                    pilot,
                    pod,
                    newCrew,
                    start,
                    seen,
                    aboard,
                    arrived,
                    ended,
                    teleported,
                    newBuild,
                    newReach,
                    before,
                    newHold,
                    newBurn,
                    hull,
                    beats);
        }

        Dive cameHome(Ended why) {
            return new Dive(
                    pilot,
                    pod,
                    crew,
                    start,
                    seen,
                    aboard,
                    true,
                    Optional.of(why),
                    teleported,
                    build,
                    reach,
                    before,
                    hold,
                    burn,
                    hull,
                    beats);
        }

        Dive tookTheTeleporter() {
            return new Dive(
                    pilot, pod, crew, start, seen, aboard, arrived, ended, true, build, reach, before, hold, burn, hull,
                    beats);
        }

        Dive losing(Map<HullCause, Float> newHull) {
            return new Dive(
                    pilot,
                    pod,
                    crew,
                    start,
                    seen,
                    aboard,
                    arrived,
                    ended,
                    teleported,
                    build,
                    reach,
                    before,
                    hold,
                    burn,
                    newHull,
                    beats);
        }

        /** Having met one more beat of layer 7 with the drill in bone. */
        Dive met(boolean jarred) {
            Map<String, Integer> more = new TreeMap<>(beats);
            more.merge(jarred ? "jarred" : "kept", 1, Integer::sum);
            return new Dive(
                    pilot,
                    pod,
                    crew,
                    start,
                    seen,
                    aboard,
                    arrived,
                    ended,
                    teleported,
                    build,
                    reach,
                    before,
                    hold,
                    burn,
                    hull,
                    more);
        }
    }

    /** The pod's chassis and the tier it gets from each part fitted. */
    record Build(String chassis, Map<String, Integer> parts) {
        static final Codec<Build> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Codec.STRING.fieldOf("chassis").forGetter(Build::chassis),
                        Codec.unboundedMap(Codec.STRING, Codec.INT)
                                .fieldOf("parts")
                                .forGetter(Build::parts))
                .apply(instance, Build::new));

        Build {
            parts = Map.copyOf(parts);
        }
    }

    /** The deepest the pod has been: layer 0 is none, with an empty zone. */
    record Reach(int layer, String zone, int depth) {
        static final Codec<Reach> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Codec.INT.fieldOf("layer").forGetter(Reach::layer),
                        Codec.STRING.fieldOf("zone").forGetter(Reach::zone),
                        Codec.INT.fieldOf("depth").forGetter(Reach::depth))
                .apply(instance, Reach::new));
    }

    /**
     * A hold as the log saw it.
     *
     * @param colonyDollars  what it sells for at the colony
     * @param outpostDollars what it sells for at an outpost
     */
    record Hold(Map<String, Integer> ores, long colonyDollars, long outpostDollars, boolean full, boolean heavy) {
        static final Codec<Hold> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Codec.unboundedMap(Codec.STRING, Codec.INT)
                                .fieldOf("ores")
                                .forGetter(Hold::ores),
                        Codec.LONG.fieldOf("colony_dollars").forGetter(Hold::colonyDollars),
                        Codec.LONG.fieldOf("outpost_dollars").forGetter(Hold::outpostDollars),
                        Codec.BOOL.fieldOf("full").forGetter(Hold::full),
                        Codec.BOOL.fieldOf("heavy").forGetter(Hold::heavy))
                .apply(instance, Hold::new));

        static final Hold NOTHING = new Hold(Map.of(), 0, 0, false, false);

        Hold {
            ores = Map.copyOf(ores);
        }

        /** What it sells for at an outpost, or else at the colony. */
        long dollars(boolean atOutpost) {
            return atOutpost ? outpostDollars : colonyDollars;
        }

        int count() {
            return ores.values().stream().mapToInt(Integer::intValue).sum();
        }
    }

    /**
     * Fuel: the litres gone so far, the litres in the tank at the last look, and whether the pod was ever stranded.
     */
    record Burn(float litres, float inTank, boolean stranded) {
        static final Codec<Burn> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Codec.FLOAT.fieldOf("litres").forGetter(Burn::litres),
                        Codec.FLOAT.fieldOf("in_tank").forGetter(Burn::inTank),
                        Codec.BOOL.fieldOf("stranded").forGetter(Burn::stranded))
                .apply(instance, Burn::new));
    }

    /**
     * One loss whose pilot has not dived since.
     *
     * @param pod     the wrecked pod
     * @param pilot   who lost it
     * @param owner   who holds it as their Mole, when someone does
     * @param at      the pilot's play time at the loss
     * @param atHome  whether it was in the colony or an outpost already, so that nothing has to tow it
     * @param outcome what became of it: empty while nothing has
     * @param cost    dollars the recovery cost
     */
    record Loss(
            UUID pod,
            UUID pilot,
            Optional<UUID> owner,
            long at,
            String chassis,
            int layer,
            String zone,
            boolean atHome,
            Optional<Outcome> outcome,
            long cost) {
        static final Codec<Loss> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.STRING_CODEC.fieldOf("pod").forGetter(Loss::pod),
                        UUIDUtil.STRING_CODEC.fieldOf("pilot").forGetter(Loss::pilot),
                        UUIDUtil.STRING_CODEC.optionalFieldOf("owner").forGetter(Loss::owner),
                        Codec.LONG.fieldOf("at").forGetter(Loss::at),
                        Codec.STRING.fieldOf("chassis").forGetter(Loss::chassis),
                        Codec.INT.fieldOf("layer").forGetter(Loss::layer),
                        Codec.STRING.fieldOf("zone").forGetter(Loss::zone),
                        Codec.BOOL.fieldOf("at_home").forGetter(Loss::atHome),
                        Outcome.CODEC.optionalFieldOf("outcome").forGetter(Loss::outcome),
                        Codec.LONG.fieldOf("cost").forGetter(Loss::cost))
                .apply(instance, Loss::new));

        Loss became(Outcome what, long dollars) {
            return new Loss(pod, pilot, owner, at, chassis, layer, zone, atHome, Optional.of(what), dollars);
        }
    }

    /** The last thing the log has of a player, and their play time then. */
    record Last(Thing thing, long at) {
        static final Codec<Last> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Thing.CODEC.fieldOf("thing").forGetter(Last::thing),
                        Codec.LONG.fieldOf("at").forGetter(Last::at))
                .apply(instance, Last::new));
    }

    /** What a session line says came before it. */
    enum Thing implements StringRepresentable {
        DIVE,
        LOSS,
        PURCHASE;

        static final Codec<Thing> CODEC = StringRepresentable.fromEnum(Thing::values);

        @Override
        public String getSerializedName() {
            return word(this);
        }
    }

    /**
     * What a session line needs about one player.
     *
     * @param since   their play time when they came into the world; empty once that stay's line is written
     * @param seen    their play time at the last look
     * @param account their charter's account at the last look
     * @param debt    what their charter owed then
     * @param reach   the deepest they have been
     * @param pod     the pod they last piloted, a tug aside
     * @param last    the last thing the log has of them
     */
    record Person(
            UUID player,
            Optional<Long> since,
            long seen,
            long account,
            long debt,
            Reach reach,
            Optional<Build> pod,
            Optional<Last> last) {
        static final Codec<Person> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.STRING_CODEC.fieldOf("player").forGetter(Person::player),
                        Codec.LONG.optionalFieldOf("since").forGetter(Person::since),
                        Codec.LONG.fieldOf("seen").forGetter(Person::seen),
                        Codec.LONG.fieldOf("account").forGetter(Person::account),
                        Codec.LONG.fieldOf("debt").forGetter(Person::debt),
                        Reach.CODEC.fieldOf("reach").forGetter(Person::reach),
                        Build.CODEC.optionalFieldOf("pod").forGetter(Person::pod),
                        Last.CODEC.optionalFieldOf("last").forGetter(Person::last))
                .apply(instance, Person::new));

        static Person unknown(UUID player) {
            return new Person(
                    player, Optional.empty(), 0, 0, 0, new Reach(0, "", 0), Optional.empty(), Optional.empty());
        }

        /** A stay begins. A player outside a charter has nothing and owes nothing. */
        Person came(long now, Optional<Charter> charter) {
            return new Person(player, Optional.of(now), now, account(charter), debt(charter), reach, pod, last);
        }

        Person looked(long now, Optional<Charter> charter, Reach deepest, Optional<Build> piloted) {
            return new Person(player, since, now, account(charter), debt(charter), deepest, piloted, last);
        }

        private static long account(Optional<Charter> charter) {
            return charter.map(Charter::account).orElse(0L);
        }

        private static long debt(Optional<Charter> charter) {
            return charter.map(Charter::debt).orElse(0L);
        }

        Person gone() {
            return new Person(player, Optional.empty(), seen, account, debt, reach, pod, last);
        }

        /** With {@code thing} as the last thing, unless a later one is there already. */
        Person did(Thing thing, long at) {
            if (last.filter(found -> found.at() > at).isPresent()) {
                return this;
            }
            return new Person(player, since, seen, account, debt, reach, pod, Optional.of(new Last(thing, at)));
        }
    }

    /** The live state: changed in place, with {@link #changed} after. */
    static final class State {
        final List<UUID> players = new ArrayList<>();
        final Map<UUID, Dive> dives = new LinkedHashMap<>();
        final Map<UUID, Loss> losses = new LinkedHashMap<>();
        final Map<UUID, Person> people = new LinkedHashMap<>();
        /** For each pod, what its hold has gained and lost, by reason and ware, since a line last said. */
        final Map<UUID, Map<String, Integer>> holds = new LinkedHashMap<>();
    }

    private record PodMoves(UUID pod, Map<String, Integer> counts) {
        static final Codec<PodMoves> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.STRING_CODEC.fieldOf("pod").forGetter(PodMoves::pod),
                        Codec.unboundedMap(Codec.STRING, Codec.INT)
                                .fieldOf("counts")
                                .forGetter(PodMoves::counts))
                .apply(instance, PodMoves::new));
    }

    private record Body(
            List<UUID> players, List<Dive> dives, List<Loss> losses, List<Person> people, List<PodMoves> holds) {
        static final Codec<Body> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.STRING_CODEC.listOf().fieldOf("players").forGetter(Body::players),
                        Dive.CODEC.listOf().fieldOf("dives").forGetter(Body::dives),
                        Loss.CODEC.listOf().fieldOf("losses").forGetter(Body::losses),
                        Person.CODEC
                                .listOf()
                                .optionalFieldOf("people", List.of())
                                .forGetter(Body::people),
                        PodMoves.CODEC
                                .listOf()
                                .optionalFieldOf("holds", List.of())
                                .forGetter(Body::holds))
                .apply(instance, Body::new));

        State state() {
            State state = new State();
            state.players.addAll(players);
            dives.forEach(dive -> state.dives.put(dive.pilot(), dive));
            losses.forEach(loss -> state.losses.put(loss.pod(), loss));
            people.forEach(person -> state.people.put(person.player(), person));
            holds.forEach(moves -> state.holds.put(moves.pod(), new HashMap<>(moves.counts())));
            return state;
        }
    }

    private static final Codec<Versioned<Body>> VERSIONED_CODEC =
            Versioned.codec(VERSION, Body.CODEC.fieldOf("log"), Map.of(1, Body.CODEC.fieldOf("log")));

    /** The codec of the saved data, which never fails to decode. */
    public static final Codec<PlayLogData> CODEC = VERSIONED_CODEC.xmap(PlayLogData::new, PlayLogData::versioned);

    public static final SavedDataType<PlayLogData> TYPE =
            new SavedDataType<>(ID, PlayLogData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<State> state;

    public PlayLogData() {
        this.state = SavedState.fresh(ID, VERSION, new State());
    }

    private PlayLogData(Versioned<Body> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, Body::state);
    }

    /** The world's record. Call on the server thread. */
    public static PlayLogData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    /** Empty (logged once) when the saved data is of a version this build cannot read. */
    Optional<State> readable() {
        return state.readable();
    }

    void changed() {
        setDirty();
    }

    private Versioned<Body> versioned() {
        return state.versioned(live -> new Body(
                List.copyOf(live.players),
                List.copyOf(live.dives.values()),
                List.copyOf(live.losses.values()),
                List.copyOf(live.people.values()),
                live.holds.entrySet().stream()
                        .map(entry -> new PodMoves(entry.getKey(), Map.copyOf(entry.getValue())))
                        .toList()));
    }
}
