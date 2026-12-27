package io.github.pkeppeler.deepcharter.wreck;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * What {@link ProspectorTrail} has to remember of each charter (#2648): that a member has stood in PROSPECTOR-0002's
 * bay with her gone, the wreck it last came close to, and its pods that are bigger than a Mole. Versioned as {@link
 * WreckSightings} is.
 */
public final class ProspectorTrailData extends SavedData {
    public static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "prospector_trail");

    /**
     * One charter's part.
     *
     * @param told  whether a member has stood in the empty bay
     * @param found the unowned Prospector wreck a member last came close to
     * @param hauled whether it had that wreck on a cable of its own, the last to do so: it knows where she lies
     * @param pods  its pods bigger than a Mole, those lost and not given up included; empty (not a list of none) while
     *     none was ever on record, as in a world from before this
     */
    record Crew(CharterId charter, boolean told, Optional<UUID> found, boolean hauled, Optional<List<UUID>> pods) {
        private static final Codec<Crew> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        CharterId.CODEC.fieldOf("charter").forGetter(Crew::charter),
                        Codec.BOOL.fieldOf("told").forGetter(Crew::told),
                        UUIDUtil.STRING_CODEC.optionalFieldOf("found").forGetter(Crew::found),
                        Codec.BOOL.fieldOf("hauled").forGetter(Crew::hauled),
                        UUIDUtil.STRING_CODEC.listOf().optionalFieldOf("pods").forGetter(Crew::pods))
                .apply(instance, Crew::new));
    }

    private record Body(List<Crew> crews) {
        private static final MapCodec<Body> CODEC = RecordCodecBuilder.mapCodec(
                instance -> instance.group(Crew.CODEC.listOf().fieldOf("crews").forGetter(Body::crews))
                        .apply(instance, Body::new));
    }

    /** The live state, which changes in place. */
    private record Live(
            Set<CharterId> told, Map<CharterId, UUID> found, Set<CharterId> hauled, Map<CharterId, Set<UUID>> pods) {
        static Live empty() {
            return new Live(new HashSet<>(), new HashMap<>(), new HashSet<>(), new HashMap<>());
        }

        Crew crew(CharterId charter) {
            return new Crew(
                    charter,
                    told.contains(charter),
                    Optional.ofNullable(found.get(charter)),
                    hauled.contains(charter),
                    Optional.ofNullable(pods.get(charter)).map(List::copyOf));
        }
    }

    private static final Codec<Versioned<Body>> VERSIONED_CODEC = Versioned.codec(VERSION, Body.CODEC, Map.of());
    /** The codec of the saved data, which never fails to decode. */
    public static final Codec<ProspectorTrailData> CODEC =
            VERSIONED_CODEC.xmap(ProspectorTrailData::new, ProspectorTrailData::versioned);
    // Datafixer type: as for CharterData (ADR 0007), vanilla's fixers find nothing of theirs in a file that carries our
    // own version.
    public static final SavedDataType<ProspectorTrailData> TYPE =
            new SavedDataType<>(ID, ProspectorTrailData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Live> state;

    public ProspectorTrailData() {
        this.state = SavedState.fresh(ID, VERSION, Live.empty());
    }

    private ProspectorTrailData(Versioned<Body> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, body -> {
            Live live = Live.empty();
            for (Crew crew : body.crews()) {
                if (crew.told()) {
                    live.told().add(crew.charter());
                }
                crew.found().ifPresent(wreck -> live.found().put(crew.charter(), wreck));
                if (crew.hauled()) {
                    live.hauled().add(crew.charter());
                }
                crew.pods().ifPresent(pods -> live.pods().put(crew.charter(), new HashSet<>(pods)));
            }
            return live;
        });
    }

    private Versioned<Body> versioned() {
        return state.versioned(live -> {
            Set<CharterId> charters = new HashSet<>(live.told());
            charters.addAll(live.found().keySet());
            charters.addAll(live.pods().keySet());
            return new Body(charters.stream().map(live::crew).toList());
        });
    }

    /** The data if it is readable; otherwise empty, after logging that once. Never throws. Server thread. */
    static Optional<ProspectorTrailData> readable(MinecraftServer server) {
        ProspectorTrailData data = server.getDataStorage().computeIfAbsent(TYPE);
        return data.state.isReadable() ? Optional.of(data) : Optional.empty();
    }

    Crew of(CharterId charter) {
        return state.orThrow().crew(charter);
    }

    void tell(CharterId charter) {
        if (state.orThrow().told().add(charter)) {
            setDirty();
        }
    }

    void find(CharterId charter, UUID wreck) {
        if (!wreck.equals(state.orThrow().found().put(charter, wreck))) {
            state.orThrow().hauled().remove(charter);
            setDirty();
        }
    }

    /**
     * Records that {@code charter} has {@code wreck} on a cable of its own: it knows where she lies, and every other
     * crew that had towed her does no more, whoever of them is online.
     */
    void haul(CharterId charter, UUID wreck) {
        find(charter, wreck);
        Live live = state.orThrow();
        boolean changed = live.hauled()
                .removeIf(other ->
                        !other.equals(charter) && wreck.equals(live.found().get(other)));
        if (live.hauled().add(charter) || changed) {
            setDirty();
        }
    }

    /** Puts {@code pod} among {@code charter}'s, and takes it off any other's. */
    void own(CharterId charter, UUID pod) {
        Map<CharterId, Set<UUID>> pods = state.orThrow().pods();
        boolean changed =
                pods.computeIfAbsent(charter, ignored -> new HashSet<>()).add(pod);
        for (Map.Entry<CharterId, Set<UUID>> other : pods.entrySet()) {
            changed |= !other.getKey().equals(charter) && other.getValue().remove(pod);
        }
        if (changed) {
            setDirty();
        }
    }

    /** Takes {@code pod} off its charter's, which keeps an entry: it has had one. */
    void disown(UUID pod) {
        boolean changed = false;
        for (Set<UUID> pods : state.orThrow().pods().values()) {
            changed |= pods.remove(pod);
        }
        if (changed) {
            setDirty();
        }
    }
}
