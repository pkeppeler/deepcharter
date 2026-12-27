package io.github.pkeppeler.deepcharter.wreck;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * What {@link ConvoyWreck} has to remember (#2550): the charters that have had their Hauler, and the wreck it last set
 * at the convoy's head in each level. Versioned as {@link WreckSightings} is.
 */
public final class ConvoyData extends SavedData {
    private static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "convoy_nine");

    /**
     * The wreck last set at a head.
     *
     * @param taken the game time at which it was first seen away from the head, while it is away
     */
    record Find(UUID wreck, Optional<Long> taken) {
        private static final Codec<Find> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.STRING_CODEC.fieldOf("wreck").forGetter(Find::wreck),
                        Codec.LONG.optionalFieldOf("taken").forGetter(Find::taken))
                .apply(instance, Find::new));
    }

    private record Body(List<CharterId> served, Map<ResourceKey<Level>, Find> set, Optional<UUID> famous) {
        private static final MapCodec<Body> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        CharterId.CODEC.listOf().fieldOf("served").forGetter(Body::served),
                        Codec.unboundedMap(Level.RESOURCE_KEY_CODEC, Find.CODEC)
                                .fieldOf("set")
                                .forGetter(Body::set),
                        UUIDUtil.STRING_CODEC.optionalFieldOf("famous").forGetter(Body::famous))
                .apply(instance, Body::new));
    }

    /** The live state, as {@link Body}: a set and maps that change, the famous wreck under its own only key. */
    private record Live(Set<CharterId> served, Map<ResourceKey<Level>, Find> set, Set<UUID> famous) {}

    private static final Codec<Versioned<Body>> VERSIONED_CODEC = Versioned.codec(VERSION, Body.CODEC, Map.of());
    public static final Codec<ConvoyData> CODEC = VERSIONED_CODEC.xmap(ConvoyData::new, ConvoyData::versioned);
    // Datafixer type: as for CharterData (ADR 0007), vanilla's fixers find nothing of theirs in a file that carries our
    // own version.
    public static final SavedDataType<ConvoyData> TYPE =
            new SavedDataType<>(ID, ConvoyData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Live> state;
    /** The levels whose head had no room for a Hauler, so that the log says it once. Not saved. */
    private final Set<ResourceKey<Level>> cramped = new HashSet<>();

    public ConvoyData() {
        this.state = SavedState.fresh(ID, VERSION, new Live(new HashSet<>(), new LinkedHashMap<>(), new HashSet<>()));
    }

    private ConvoyData(Versioned<Body> loaded) {
        this.state = SavedState.load(
                ID,
                VERSION,
                loaded,
                body -> new Live(
                        new HashSet<>(body.served()),
                        new LinkedHashMap<>(body.set()),
                        body.famous().stream().collect(Collectors.toCollection(HashSet::new))));
    }

    private Versioned<Body> versioned() {
        return state.versioned(live -> new Body(
                List.copyOf(live.served()),
                Map.copyOf(live.set()),
                live.famous().stream().findFirst()));
    }

    /** The data if it is readable; otherwise empty, after logging that once. Never throws. Server thread. */
    static Optional<ConvoyData> readable(MinecraftServer server) {
        return Optional.of(server.getDataStorage().computeIfAbsent(TYPE)).filter(data -> data.state.isReadable());
    }

    boolean served(CharterId charter) {
        return state.orThrow().served().contains(charter);
    }

    void serve(CharterId charter) {
        if (state.orThrow().served().add(charter)) {
            setDirty();
        }
    }

    /** The wreck last set at the head of the convoy in {@code level}, wherever it is by now. */
    Optional<Find> set(ResourceKey<Level> level) {
        return Optional.ofNullable(state.orThrow().set().get(level));
    }

    void set(ResourceKey<Level> level, Find find) {
        state.orThrow().set().put(level, find);
        setDirty();
    }

    /** The wreck last given the number HAULER-0009. */
    Optional<UUID> famous() {
        return state.orThrow().famous().stream().findFirst();
    }

    void setFamous(UUID wreck) {
        state.orThrow().famous().clear();
        state.orThrow().famous().add(wreck);
        setDirty();
    }

    /** Whether the head of {@code level} had no room for a Hauler when it was last tried. */
    boolean isCramped(ResourceKey<Level> level) {
        return cramped.contains(level);
    }

    /** Whether this is the first time since the server started that the head of {@code level} had no room. */
    boolean firstCramped(ResourceKey<Level> level) {
        return cramped.add(level);
    }
}
