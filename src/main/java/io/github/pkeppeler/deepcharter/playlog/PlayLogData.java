package io.github.pkeppeler.deepcharter.playlog;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * What the play log must remember between two lines, saved with the world so that a restart or a logoff loses no dive:
 * the players in the order they joined, which gives each their number, the dives still out and the losses whose pilot
 * has not dived since. The UUIDs stay here; none is written to the log.
 *
 * <p>The saved form has a {@link #VERSION}. Data of another version loads as unreadable and is written back
 * unchanged (ADR 0007).
 */
public final class PlayLogData extends SavedData {
    public static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "play_log");

    /**
     * One dive still out, keyed by its pilot.
     *
     * @param pilot   who flew it out
     * @param pod     the pod that is out
     * @param crew    everyone else seen aboard
     * @param start   the pilot's play time when it left, in ticks
     * @param seen    their play time when it was last looked at, or when it came home
     * @param arrived whether it has come home and waits for the sale
     * @param ended   why it came home, once it has
     * @param hull    hull lost, by cause
     */
    record Dive(
            UUID pilot,
            UUID pod,
            List<UUID> crew,
            long start,
            long seen,
            boolean arrived,
            String ended,
            Build build,
            Reach reach,
            Hold hold,
            Burn burn,
            Map<String, Float> hull) {
        static final Codec<Dive> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.STRING_CODEC.fieldOf("pilot").forGetter(Dive::pilot),
                        UUIDUtil.STRING_CODEC.fieldOf("pod").forGetter(Dive::pod),
                        UUIDUtil.STRING_CODEC.listOf().fieldOf("crew").forGetter(Dive::crew),
                        Codec.LONG.fieldOf("start").forGetter(Dive::start),
                        Codec.LONG.fieldOf("seen").forGetter(Dive::seen),
                        Codec.BOOL.fieldOf("arrived").forGetter(Dive::arrived),
                        Codec.STRING.fieldOf("ended").forGetter(Dive::ended),
                        Build.CODEC.fieldOf("build").forGetter(Dive::build),
                        Reach.CODEC.fieldOf("reach").forGetter(Dive::reach),
                        Hold.CODEC.fieldOf("hold").forGetter(Dive::hold),
                        Burn.CODEC.fieldOf("burn").forGetter(Dive::burn),
                        Codec.unboundedMap(Codec.STRING, Codec.FLOAT)
                                .fieldOf("hull")
                                .forGetter(Dive::hull))
                .apply(instance, Dive::new));

        Dive {
            crew = List.copyOf(crew);
            hull = Map.copyOf(hull);
        }

        Dive seenAs(List<UUID> newCrew, long now, Build newBuild, Reach newReach, Hold newHold, Burn newBurn) {
            return new Dive(
                    pilot, pod, newCrew, start, now, arrived, ended, newBuild, newReach, newHold, newBurn, hull);
        }

        Dive cameHome(String why) {
            return new Dive(pilot, pod, crew, start, seen, true, why, build, reach, hold, burn, hull);
        }

        Dive losing(Map<String, Float> newHull) {
            return new Dive(pilot, pod, crew, start, seen, arrived, ended, build, reach, hold, burn, newHull);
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
     * The hold at the last look before it came home.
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

        Hold {
            ores = Map.copyOf(ores);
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
            String outcome,
            long cost) {
        static final Codec<Loss> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.STRING_CODEC.fieldOf("pod").forGetter(Loss::pod),
                        UUIDUtil.STRING_CODEC.fieldOf("pilot").forGetter(Loss::pilot),
                        UUIDUtil.STRING_CODEC.optionalFieldOf("owner").forGetter(Loss::owner),
                        Codec.LONG.fieldOf("at").forGetter(Loss::at),
                        Codec.STRING.fieldOf("chassis").forGetter(Loss::chassis),
                        Codec.INT.fieldOf("layer").forGetter(Loss::layer),
                        Codec.STRING.fieldOf("zone").forGetter(Loss::zone),
                        Codec.STRING.fieldOf("outcome").forGetter(Loss::outcome),
                        Codec.LONG.fieldOf("cost").forGetter(Loss::cost))
                .apply(instance, Loss::new));

        Loss became(String what, long dollars) {
            return new Loss(pod, pilot, owner, at, chassis, layer, zone, what, dollars);
        }
    }

    /** The live state: changed in place, with {@link #changed} after. */
    static final class State {
        final List<UUID> players = new ArrayList<>();
        final Map<UUID, Dive> dives = new LinkedHashMap<>();
        final Map<UUID, Loss> losses = new LinkedHashMap<>();
    }

    private record Body(List<UUID> players, List<Dive> dives, List<Loss> losses) {
        static final Codec<Body> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.STRING_CODEC.listOf().fieldOf("players").forGetter(Body::players),
                        Dive.CODEC.listOf().fieldOf("dives").forGetter(Body::dives),
                        Loss.CODEC.listOf().fieldOf("losses").forGetter(Body::losses))
                .apply(instance, Body::new));

        State state() {
            State state = new State();
            state.players.addAll(players);
            dives.forEach(dive -> state.dives.put(dive.pilot(), dive));
            losses.forEach(loss -> state.losses.put(loss.pod(), loss));
            return state;
        }
    }

    private static final Codec<Versioned<Body>> VERSIONED_CODEC = Versioned.codec(VERSION, Body.CODEC.fieldOf("log"));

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
                List.copyOf(live.players), List.copyOf(live.dives.values()), List.copyOf(live.losses.values())));
    }
}
