package io.github.pkeppeler.deepcharter.wreck;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * What a {@link LastingWreck} has to remember (#2550, #2551): the charters that have had theirs, and the wreck it last
 * set at its place in each level. Each place has a file of its own. Versioned as {@link WreckSightings} is.
 */
abstract class FindData extends SavedData {
    private static final int VERSION = 1;

    /**
     * The wreck last set at a place.
     *
     * @param taken the game time at which it was first seen away from its place, while it is away
     */
    record Find(UUID wreck, Optional<Long> taken) {
        private static final Codec<Find> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.STRING_CODEC.fieldOf("wreck").forGetter(Find::wreck),
                        Codec.LONG.optionalFieldOf("taken").forGetter(Find::taken))
                .apply(instance, Find::new));
    }

    /**
     * What a place's file holds.
     *
     * @param seen    the wreck of the place that each charter has seen last; only the Crawler's place asks for it
     * @param brought the wreck of the place that each charter was the last to have on its cable; as {@code seen}
     */
    record Body(
            List<CharterId> served,
            Map<ResourceKey<Level>, Find> set,
            Optional<UUID> famous,
            Map<CharterId, UUID> seen,
            Map<CharterId, UUID> brought) {
        private static final Codec<Map<CharterId, UUID>> WRECKS =
                Codec.unboundedMap(UUIDUtil.STRING_CODEC.xmap(CharterId::new, CharterId::value), UUIDUtil.STRING_CODEC);
        private static final MapCodec<Body> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        CharterId.CODEC.listOf().fieldOf("served").forGetter(Body::served),
                        Codec.unboundedMap(Level.RESOURCE_KEY_CODEC, Find.CODEC)
                                .fieldOf("set")
                                .forGetter(Body::set),
                        UUIDUtil.STRING_CODEC.optionalFieldOf("famous").forGetter(Body::famous),
                        WRECKS.optionalFieldOf("seen", Map.of()).forGetter(Body::seen),
                        WRECKS.optionalFieldOf("brought", Map.of()).forGetter(Body::brought))
                .apply(instance, Body::new));
    }

    /** The live state, as {@link Body}: a set and maps that change, the famous wreck under its own only key. */
    private record Live(
            Set<CharterId> served,
            Map<ResourceKey<Level>, Find> set,
            Set<UUID> famous,
            Map<CharterId, UUID> seen,
            Map<CharterId, UUID> brought) {}

    private static final Codec<Versioned<Body>> VERSIONED_CODEC = Versioned.codec(VERSION, Body.CODEC, Map.of());

    private final SavedState<Live> state;
    /** The levels whose place had no room for its wreck when last looked at. Not saved. */
    private final Set<ResourceKey<Level>> cramped = new HashSet<>();

    FindData(Identifier id) {
        this.state = SavedState.fresh(
                id,
                VERSION,
                new Live(new HashSet<>(), new LinkedHashMap<>(), new HashSet<>(), new HashMap<>(), new HashMap<>()));
    }

    FindData(Identifier id, Versioned<Body> loaded) {
        this.state = SavedState.load(
                id,
                VERSION,
                loaded,
                body -> new Live(
                        new HashSet<>(body.served()),
                        new LinkedHashMap<>(body.set()),
                        body.famous().stream().collect(Collectors.toCollection(HashSet::new)),
                        new HashMap<>(body.seen()),
                        new HashMap<>(body.brought())));
    }

    /** The codec of a place's file, which never fails to decode. */
    static <D extends FindData> Codec<D> codec(Function<Versioned<Body>, D> make) {
        return VERSIONED_CODEC.xmap(make, FindData::versioned);
    }

    private Versioned<Body> versioned() {
        return state.versioned(live -> new Body(
                List.copyOf(live.served()),
                Map.copyOf(live.set()),
                live.famous().stream().findFirst(),
                Map.copyOf(live.seen()),
                Map.copyOf(live.brought())));
    }

    /** False, logged once, when the file is of a version this build cannot read. Never throws. */
    boolean isReadable() {
        return state.isReadable();
    }

    boolean served(CharterId charter) {
        return state.orThrow().served().contains(charter);
    }

    /** Whether any charter on record has had its own. */
    boolean servedAny() {
        return !state.orThrow().served().isEmpty();
    }

    void serve(CharterId charter) {
        if (state.orThrow().served().add(charter)) {
            setDirty();
        }
    }

    /** The wreck last set at the place in {@code level}, wherever it is by now. */
    Optional<Find> set(ResourceKey<Level> level) {
        return Optional.ofNullable(state.orThrow().set().get(level));
    }

    void set(ResourceKey<Level> level, Find find) {
        state.orThrow().set().put(level, find);
        setDirty();
    }

    /** The wreck last given the number that is kept for one of this place, if there is such a number. */
    Optional<UUID> famous() {
        return state.orThrow().famous().stream().findFirst();
    }

    void setFamous(UUID wreck) {
        state.orThrow().famous().clear();
        state.orThrow().famous().add(wreck);
        setDirty();
    }

    /** The wreck of this place that {@code charter} has seen last. */
    Optional<UUID> seen(CharterId charter) {
        return Optional.ofNullable(state.orThrow().seen().get(charter));
    }

    void see(CharterId charter, UUID wreck) {
        if (!wreck.equals(state.orThrow().seen().put(charter, wreck))) {
            setDirty();
        }
    }

    /** The wreck of this place that {@code charter} has had on its cable, and nobody else since. */
    Optional<UUID> brought(CharterId charter) {
        return Optional.ofNullable(state.orThrow().brought().get(charter));
    }

    void bring(CharterId charter, UUID wreck) {
        state.orThrow().brought().values().removeIf(wreck::equals);
        state.orThrow().brought().put(charter, wreck);
        setDirty();
    }

    /** Whether the place in {@code level} had no room for its wreck when it was last tried. */
    boolean isCramped(ResourceKey<Level> level) {
        return cramped.contains(level);
    }

    /** Marks the place in {@code level} as without room, and answers whether it was not marked already. */
    boolean firstCramped(ResourceKey<Level> level) {
        return cramped.add(level);
    }

    void roomFound(ResourceKey<Level> level) {
        cramped.remove(level);
    }
}
