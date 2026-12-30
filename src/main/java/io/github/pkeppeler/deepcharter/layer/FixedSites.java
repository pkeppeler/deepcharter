package io.github.pkeppeler.deepcharter.layer;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Where a {@link FixedPlace} lies in each level of this world (#2717, ADR 0309), settled once and saved, a record for
 * each place. A world from before the place's layer has ground at the first of the seed's sites that will never hold
 * it, so it takes the first site, ring by ring outward, that no saved chunk touches. A new world has no chunks yet and
 * takes the first.
 *
 * <p>It is settled as the level loads, before any chunk of it is made, and is on disk before the first can be: the
 * place is drawn chunk by chunk, so every one has to be told the same. Generation reads {@link #middle} from its own
 * threads. Data of another version loads as unreadable and is written back unchanged; the place is not drawn then,
 * since nobody can tell whether it lies elsewhere.
 */
public final class FixedSites extends SavedData {
    public static final int VERSION = 1;
    /** The longest the server waits for all the chunks it has to look up. They are read as it starts, not in play. */
    private static final long WAIT_SECONDS = 20;

    /** The column of a level's place: "hall" in the record, whichever it is, as Checkpoint's was the first. */
    private record Column(int x, int z) {
        static final Codec<Column> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Codec.INT.fieldOf("x").forGetter(Column::x),
                        Codec.INT.fieldOf("z").forGetter(Column::z))
                .apply(instance, Column::new));
    }

    /** What a level settled on: its place's column, or none where every site lies in old ground. */
    private record Site(ResourceKey<Level> level, Optional<Column> hall) {
        static final Codec<Site> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Level.RESOURCE_KEY_CODEC.fieldOf("level").forGetter(Site::level),
                        Column.CODEC.optionalFieldOf("hall").forGetter(Site::hall))
                .apply(instance, Site::new));
    }

    /** A search of the sites: whether it read all it needed, and the first free one. */
    private record Search(boolean finished, Optional<BlockPos> site) {}

    private static final MapCodec<List<Site>> BODY = Site.CODEC.listOf().fieldOf("sites");
    private static final Codec<Versioned<List<Site>>> VERSIONED_CODEC = Versioned.codec(VERSION, BODY);
    private static final Map<FixedPlace, SavedDataType<FixedSites>> TYPES = types();

    /** What this run has settled, for the threads that generate chunks. */
    private static final Map<FixedPlace, Map<ResourceKey<Level>, BlockPos>> MIDDLES = middles();

    private final SavedState<Map<ResourceKey<Level>, Site>> state;

    public FixedSites(FixedPlace place) {
        this.state = SavedState.fresh(id(place), VERSION, new LinkedHashMap<>());
    }

    private FixedSites(FixedPlace place, Versioned<List<Site>> loaded) {
        this.state = SavedState.load(id(place), VERSION, loaded, sites -> {
            Map<ResourceKey<Level>, Site> byLevel = new LinkedHashMap<>();
            sites.forEach(site -> byLevel.put(site.level(), site));
            return byLevel;
        });
    }

    private static Identifier id(FixedPlace place) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, place.file());
    }

    public static Codec<FixedSites> codec(FixedPlace place) {
        return VERSIONED_CODEC.xmap(loaded -> new FixedSites(place, loaded), FixedSites::versioned);
    }

    /** The record of {@code place}. */
    public static SavedDataType<FixedSites> type(FixedPlace place) {
        return Objects.requireNonNull(TYPES.get(place), place.file());
    }

    private static Map<FixedPlace, SavedDataType<FixedSites>> types() {
        Map<FixedPlace, SavedDataType<FixedSites>> types = new EnumMap<>(FixedPlace.class);
        for (FixedPlace place : FixedPlace.values()) {
            // Datafixer type: as for CharterData (ADR 0007).
            types.put(
                    place,
                    new SavedDataType<>(
                            id(place),
                            () -> new FixedSites(place),
                            codec(place),
                            DataFixTypes.SAVED_DATA_COMMAND_STORAGE));
        }
        return types;
    }

    private static Map<FixedPlace, Map<ResourceKey<Level>, BlockPos>> middles() {
        Map<FixedPlace, Map<ResourceKey<Level>, BlockPos>> middles = new EnumMap<>(FixedPlace.class);
        for (FixedPlace place : FixedPlace.values()) {
            middles.put(place, new ConcurrentHashMap<>());
        }
        return middles;
    }

    private static Map<ResourceKey<Level>, BlockPos> middles(FixedPlace place) {
        return Objects.requireNonNull(MIDDLES.get(place), place.file());
    }

    private Versioned<List<Site>> versioned() {
        return state.versioned(byLevel -> List.copyOf(byLevel.values()));
    }

    static void init() {
        ServerLevelEvents.LOAD.register(FixedSites::onLoad);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> MIDDLES.values().forEach(Map::clear));
    }

    /**
     * The middle of {@code place} in {@code level}, at its lowest open row; empty for a level without its layer, and
     * for one where its site could not be settled. Any thread.
     */
    public static Optional<BlockPos> middle(ServerLevel level, FixedPlace place) {
        return Optional.ofNullable(middles(place).get(level.dimension()));
    }

    private static void onLoad(MinecraftServer server, ServerLevel level) {
        for (FixedPlace place : FixedPlace.values()) {
            LayerStructures.layerBands(level).stream()
                    .filter(band -> band.layer() == place.layer())
                    .findFirst()
                    .flatMap(band -> settled(server, level, place, band))
                    .ifPresent(middle -> middles(place).put(level.dimension(), middle));
        }
    }

    /** The saved site of {@code place} in {@code level}, or the one it takes now. */
    // test-seam: a test settles twice with ground made at the site between, and with a record of a later build
    public static Optional<BlockPos> settled(
            MinecraftServer server, ServerLevel level, FixedPlace place, LayerChain.Band band) {
        FixedSites data = server.getDataStorage().computeIfAbsent(type(place));
        if (!data.state.isReadable()) {
            return Optional.empty();
        }
        Map<ResourceKey<Level>, Site> sites = data.state.orThrow();
        Site known = sites.get(level.dimension());
        if (known != null) {
            return known.hall().map(hall -> place.at(band, hall.x(), hall.z()));
        }
        Search search = search(level, place, band);
        if (search.finished()) {
            Optional<Column> hall = search.site().map(middle -> new Column(middle.getX(), middle.getZ()));
            sites.put(level.dimension(), new Site(level.dimension(), hall));
            data.setDirty();
            // A crash after the first chunk of the place is saved and before this is would settle on another place.
            server.getDataStorage().saveAndJoin();
        }
        return search.site();
    }

    /**
     * The first site that no saved chunk touches; empty if the chunks could not be read, to be tried at the next start.
     */
    // test-seam: a test saves old ground at the first site and asks which one is free then
    public static Optional<BlockPos> firstFree(ServerLevel level, FixedPlace place, LayerChain.Band band) {
        return search(level, place, band).site();
    }

    private static Search search(ServerLevel level, FixedPlace place, LayerChain.Band band) {
        List<BlockPos> sites = place.sites(level.getSeed(), band);
        long started = System.nanoTime();
        long deadline = started + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
        for (BlockPos middle : sites) {
            try {
                if (!isTouched(level, place, middle, deadline)) {
                    DeepCharter.LOGGER.info(
                            "{} lies at site {} of {}, found in {} ms",
                            place,
                            sites.indexOf(middle) + 1,
                            sites.size(),
                            TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
                    return new Search(true, Optional.of(middle));
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return new Search(false, Optional.empty());
            } catch (ExecutionException | TimeoutException e) {
                DeepCharter.LOGGER.error(
                        "Could not read the ground of the sites of {}; none is chosen this run", place, e);
                return new Search(false, Optional.empty());
            }
        }
        DeepCharter.LOGGER.warn(
                "All {} sites for {} lie in old ground, read in {} ms; it has none here",
                sites.size(),
                place,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
        return new Search(true, Optional.empty());
    }

    private static boolean isTouched(ServerLevel level, FixedPlace place, BlockPos middle, long deadline)
            throws InterruptedException, ExecutionException, TimeoutException {
        List<CompletableFuture<Boolean>> reads = place.chunks(middle).stream()
                .map(chunk -> isSaved(level, chunk))
                .toList();
        boolean touched = false;
        for (CompletableFuture<Boolean> read : reads) {
            touched |= read.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        }
        return touched;
    }

    private static CompletableFuture<Boolean> isSaved(ServerLevel level, ChunkPos chunk) {
        return level.getChunkSource().chunkMap.read(chunk).thenApply(Optional::isPresent);
    }
}
