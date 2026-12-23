package io.github.pkeppeler.deepcharter.wreck;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Where the world last saw each wreck (#1676), so the {@link WreckLocator} can point to one whose chunk is not loaded
 * without loading it. A wreck is noted when it is made, and each time it enters a level (a wreck site's Prospector the
 * moment its chunk is drawn); its place is noted again when its chunk unloads. It is forgotten when it is restored, or
 * when it leaves the world for good (scrapped, written off, or moved to another level, where it is noted anew). While a
 * wreck is loaded the locator reads the live pod, not this note, so a tow never leaves it pointing at an old place.
 * The owner's marker ({@code hangar/WreckMarkers}, #2262) reads it the same way, and notes a loaded wreck's place again
 * ({@link #refresh}) while its owner is online and when the server stops.
 *
 * <p>The saved form has a {@link #VERSION}. Data of another version loads as unreadable and is written back
 * unchanged; it is then neither read nor changed, and callbacks never throw ({@link #readable}).
 */
public final class WreckSightings extends SavedData {
    public static final int VERSION = 2;
    /** The version before an owner could hide a wreck's marker (#2262): every wreck in it is shown. */
    private static final int FIRST_VERSION = 1;

    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "wreck_sightings");

    /**
     * One wreck as last seen.
     *
     * @param pod the wreck's entity id
     * @param level the level it lies in
     * @param pos the block it was last seen at
     * @param owner the charter it is registered to, if any
     * @param lore whether it is the story Prospector, which the locator leaves to the Notes
     * @param hidden whether the owner of its marker has hidden it, for as long as it stays this wreck
     */
    public record Sighting(
            UUID pod, ResourceKey<Level> level, BlockPos pos, Optional<CharterId> owner, boolean lore, boolean hidden) {
        private static final Codec<Sighting> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.CODEC.fieldOf("pod").forGetter(Sighting::pod),
                        Level.RESOURCE_KEY_CODEC.fieldOf("level").forGetter(Sighting::level),
                        BlockPos.CODEC.fieldOf("pos").forGetter(Sighting::pos),
                        CharterId.CODEC.optionalFieldOf("owner").forGetter(Sighting::owner),
                        Codec.BOOL.fieldOf("lore").forGetter(Sighting::lore),
                        Codec.BOOL.optionalFieldOf("hidden", false).forGetter(Sighting::hidden))
                .apply(instance, Sighting::new));

        static Sighting of(PodEntity pod, ServerLevel level, boolean hidden) {
            return new Sighting(
                    pod.getUUID(),
                    level.dimension(),
                    pod.blockPosition(),
                    PodComponents.registration(pod).map(PodComponents.Registration::owner),
                    PodComponents.isFamousProspector(pod),
                    hidden);
        }
    }

    private record Body(List<Sighting> sightings) {
        private static final MapCodec<Body> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        Sighting.CODEC.listOf().fieldOf("sightings").forGetter(Body::sightings))
                .apply(instance, Body::new));
    }

    private static final Codec<Versioned<Body>> VERSIONED_CODEC =
            Versioned.codec(VERSION, Body.CODEC, Map.of(FIRST_VERSION, Body.CODEC));
    public static final Codec<WreckSightings> CODEC =
            VERSIONED_CODEC.xmap(WreckSightings::new, WreckSightings::versioned);
    // Datafixer type: as for CharterData (ADR 0007), vanilla's fixers find nothing of theirs in a file that carries our
    // own version.
    public static final SavedDataType<WreckSightings> TYPE =
            new SavedDataType<>(ID, WreckSightings::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Map<UUID, Sighting>> state;

    public WreckSightings() {
        this.state = SavedState.fresh(ID, VERSION, new HashMap<>());
    }

    private WreckSightings(Versioned<Body> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, body -> {
            Map<UUID, Sighting> map = new HashMap<>();
            body.sightings().forEach(sighting -> map.put(sighting.pod(), sighting));
            return map;
        });
    }

    private Versioned<Body> versioned() {
        return state.versioned(live -> new Body(new ArrayList<>(live.values())));
    }

    /** Records the wreck {@code pod}, loaded or not, as {@code owner}'s. Does nothing for a pod with no sighting. */
    public static void reassign(MinecraftServer server, UUID pod, CharterId owner) {
        readable(server).ifPresent(data -> {
            Sighting seen = data.state.orThrow().get(pod);
            if (seen != null) {
                data.state
                        .orThrow()
                        .put(
                                pod,
                                new Sighting(
                                        pod, seen.level(), seen.pos(), Optional.of(owner), seen.lore(), seen.hidden()));
                data.setDirty();
            }
        });
    }

    /** Where {@code pod} was last seen as a wreck, if it is on record. Never throws. Server thread. */
    public static Optional<Sighting> find(MinecraftServer server, UUID pod) {
        return readable(server).map(data -> data.state.orThrow().get(pod));
    }

    /** Notes the place of {@code pod}, a loaded wreck, as it is now. Never throws. Server thread. */
    public static void refresh(ServerLevel level, PodEntity pod) {
        note(level, pod);
    }

    /** Hides the marker of the wreck {@code pod}, or shows it again. Does nothing with no sighting. Server thread. */
    public static void toggleHidden(MinecraftServer server, UUID pod) {
        readable(server).ifPresent(data -> {
            Sighting seen = data.state.orThrow().get(pod);
            if (seen != null) {
                data.state
                        .orThrow()
                        .put(
                                pod,
                                new Sighting(pod, seen.level(), seen.pos(), seen.owner(), seen.lore(), !seen.hidden()));
                data.setDirty();
            }
        });
    }

    static void init() {
        WreckEvents.WRECKED.register(pod -> {
            if (pod.level() instanceof ServerLevel level) {
                note(level, pod);
            }
        });
        WreckEvents.RESTORED.register(pod -> {
            if (pod.level() instanceof ServerLevel level) {
                readable(level.getServer()).ifPresent(data -> data.forget(pod.getUUID()));
            }
        });
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof PodEntity pod && Wrecks.isWreck(pod)) {
                note(level, pod);
            }
        });
        ServerEntityEvents.ENTITY_UNLOAD.register(WreckSightings::onUnload);
    }

    private static void onUnload(Entity entity, ServerLevel level) {
        if (!(entity instanceof PodEntity pod)) {
            return;
        }
        Entity.RemovalReason reason = pod.getRemovalReason();
        if (reason != null && reason.shouldDestroy()) {
            readable(level.getServer()).ifPresent(data -> data.forget(pod.getUUID()));
        } else if (Wrecks.isWreck(pod)) {
            note(level, pod);
        }
    }

    private static void note(ServerLevel level, PodEntity pod) {
        readable(level.getServer()).ifPresent(data -> {
            Sighting before = data.state.orThrow().get(pod.getUUID());
            Sighting seen = Sighting.of(pod, level, before != null && before.hidden());
            if (!seen.equals(data.state.orThrow().put(pod.getUUID(), seen))) {
                data.setDirty();
            }
        });
    }

    private void forget(UUID pod) {
        if (state.orThrow().remove(pod) != null) {
            setDirty();
        }
    }

    /**
     * The world's sightings if they are readable; otherwise empty, after logging that once. Never throws. Server
     * thread.
     */
    static Optional<WreckSightings> readable(MinecraftServer server) {
        WreckSightings sightings = server.getDataStorage().computeIfAbsent(TYPE);
        return sightings.state.isReadable() ? Optional.of(sightings) : Optional.empty();
    }

    /** The wrecks last seen in {@code level}. */
    List<Sighting> in(ResourceKey<Level> level) {
        return state.orThrow().values().stream()
                .filter(sighting -> sighting.level().equals(level))
                .toList();
    }
}
