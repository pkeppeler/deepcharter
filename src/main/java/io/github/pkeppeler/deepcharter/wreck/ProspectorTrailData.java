package io.github.pkeppeler.deepcharter.wreck;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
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

        private static Crew unknown(CharterId charter) {
            return new Crew(charter, false, Optional.empty(), false, Optional.empty());
        }

        private Crew withTold() {
            return new Crew(charter, true, found, hauled, pods);
        }

        /** A wreck that is new to the crew, which it has not towed. */
        private Crew withFound(UUID wreck) {
            return found.equals(Optional.of(wreck)) ? this : new Crew(charter, told, Optional.of(wreck), false, pods);
        }

        private Crew withHauled(boolean towed) {
            return new Crew(charter, told, found, towed, pods);
        }

        private Crew withPod(UUID pod) {
            List<UUID> had = pods.orElse(List.of());
            return had.contains(pod)
                    ? this
                    : withPods(Stream.concat(had.stream(), Stream.of(pod)).toList());
        }

        /** Without {@code pod}: a list left empty stays, since the crew has had one. */
        private Crew withoutPod(UUID pod) {
            return pods.filter(had -> had.contains(pod))
                    .map(had -> withPods(
                            had.stream().filter(other -> !other.equals(pod)).toList()))
                    .orElse(this);
        }

        private Crew withPods(List<UUID> now) {
            return new Crew(charter, told, found, hauled, Optional.of(now));
        }
    }

    private record Body(List<Crew> crews) {
        private static final MapCodec<Body> CODEC = RecordCodecBuilder.mapCodec(
                instance -> instance.group(Crew.CODEC.listOf().fieldOf("crews").forGetter(Body::crews))
                        .apply(instance, Body::new));
    }

    private static final Codec<Versioned<Body>> VERSIONED_CODEC = Versioned.codec(VERSION, Body.CODEC, Map.of());
    /** The codec of the saved data, which never fails to decode. */
    public static final Codec<ProspectorTrailData> CODEC =
            VERSIONED_CODEC.xmap(ProspectorTrailData::new, ProspectorTrailData::versioned);
    // Datafixer type: as for CharterData (ADR 0007), vanilla's fixers find nothing of theirs in a file that carries our
    // own version.
    public static final SavedDataType<ProspectorTrailData> TYPE =
            new SavedDataType<>(ID, ProspectorTrailData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Map<CharterId, Crew>> state;

    public ProspectorTrailData() {
        this.state = SavedState.fresh(ID, VERSION, new HashMap<>());
    }

    private ProspectorTrailData(Versioned<Body> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, body -> {
            Map<CharterId, Crew> crews = new HashMap<>();
            body.crews().forEach(crew -> crews.put(crew.charter(), crew));
            return crews;
        });
    }

    private Versioned<Body> versioned() {
        return state.versioned(crews -> new Body(List.copyOf(crews.values())));
    }

    /** The data if it is readable; otherwise empty, after logging that once. Never throws. Server thread. */
    static Optional<ProspectorTrailData> readable(MinecraftServer server) {
        ProspectorTrailData data = server.getDataStorage().computeIfAbsent(TYPE);
        return data.state.isReadable() ? Optional.of(data) : Optional.empty();
    }

    Crew of(CharterId charter) {
        Crew crew = state.orThrow().get(charter);
        return crew == null ? Crew.unknown(charter) : crew;
    }

    private List<Crew> crews() {
        return List.copyOf(state.orThrow().values());
    }

    private void put(Crew crew) {
        if (!crew.equals(state.orThrow().put(crew.charter(), crew))) {
            setDirty();
        }
    }

    void tell(CharterId charter) {
        put(of(charter).withTold());
    }

    void find(CharterId charter, UUID wreck) {
        put(of(charter).withFound(wreck));
    }

    /**
     * Records that {@code charter} has {@code wreck} on a cable of its own: it knows where she lies, and every other
     * crew that had towed her does no more, whoever of them is online.
     */
    void haul(CharterId charter, UUID wreck) {
        find(charter, wreck);
        for (Crew crew : crews()) {
            if (crew.found().equals(Optional.of(wreck))) {
                put(crew.withHauled(crew.charter().equals(charter)));
            }
        }
    }

    /** Puts {@code pod} among {@code charter}'s, and takes it off any other's. */
    void own(CharterId charter, UUID pod) {
        for (Crew crew : crews()) {
            if (!crew.charter().equals(charter)) {
                put(crew.withoutPod(pod));
            }
        }
        put(of(charter).withPod(pod));
    }

    /** Takes {@code pod} off its charter's. */
    void disown(UUID pod) {
        crews().forEach(crew -> put(crew.withoutPod(pod)));
    }
}
