package io.github.pkeppeler.deepcharter.pod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Every tow cable in the world, by the pod it tows (#2590, ADR 0293): the tower's end of what {@link PodTowing#STATE}
 * keeps on the towed pod, so that a tower knows of a tow whose ground is not loaded. The attachment is the truth and
 * this an index of it: a loaded pod is read, never its line here, and {@link PodTowing} writes the line again while the
 * pod is loaded. A cable with no line here whose tower is on nobody's record leads to nothing.
 *
 * <p>Data of another version is kept as it was read and neither read nor changed ({@link #readable}).
 */
public final class TowCables extends SavedData {
    static final int VERSION = 1;

    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "tow_cables");

    /**
     * One cable.
     *
     * @param towed the pod on it
     * @param tower the pod it hangs from
     * @param at    the block the towed pod was last seen at
     * @param from  the block its tower was last seen at
     * @param cut   the tower is gone or the pod given up: the pod comes off the cable when its ground loads. Kept until
     *              then, because the hangar's records do not say that a pod is gone
     */
    record Cable(UUID towed, UUID tower, GlobalPos at, GlobalPos from, boolean cut) {
        private static final Codec<Cable> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.CODEC.fieldOf("towed").forGetter(Cable::towed),
                        UUIDUtil.CODEC.fieldOf("tower").forGetter(Cable::tower),
                        GlobalPos.CODEC.fieldOf("at").forGetter(Cable::at),
                        GlobalPos.CODEC.fieldOf("from").forGetter(Cable::from),
                        Codec.BOOL.fieldOf("cut").forGetter(Cable::cut))
                .apply(instance, Cable::new));

        Cable towedAt(GlobalPos now) {
            return new Cable(towed, tower, now, from, cut);
        }

        Cable towerAt(GlobalPos now) {
            return new Cable(towed, tower, at, now, cut);
        }

        Cable asCut() {
            return new Cable(towed, tower, at, from, true);
        }
    }

    private record Body(List<Cable> cables) {
        private static final MapCodec<Body> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        Cable.CODEC.listOf().fieldOf("cables").forGetter(Body::cables))
                .apply(instance, Body::new));
    }

    static final Codec<TowCables> CODEC =
            Versioned.codec(VERSION, Body.CODEC).xmap(TowCables::new, TowCables::versioned);
    // Datafixer type: as for CharterData (ADR 0007).
    public static final SavedDataType<TowCables> TYPE =
            new SavedDataType<>(ID, TowCables::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Map<UUID, Cable>> state;

    TowCables() {
        this.state = SavedState.fresh(ID, VERSION, new HashMap<>());
    }

    private TowCables(Versioned<Body> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, body -> {
            Map<UUID, Cable> map = new HashMap<>();
            body.cables().forEach(cable -> map.put(cable.towed(), cable));
            return map;
        });
    }

    private Versioned<Body> versioned() {
        return state.versioned(live -> new Body(List.copyOf(live.values())));
    }

    /** The world's cables; empty, logged once, when the saved data cannot be read. Never throws. Server thread. */
    static Optional<TowCables> readable(MinecraftServer server) {
        TowCables cables = server.getDataStorage().computeIfAbsent(TYPE);
        return cables.state.isReadable() ? Optional.of(cables) : Optional.empty();
    }

    Optional<Cable> of(UUID towed) {
        return Optional.ofNullable(state.orThrow().get(towed));
    }

    /** The cables from {@code tower} that are not cut, in a list of their own. */
    List<Cable> from(UUID tower) {
        List<Cable> found = new ArrayList<>();
        for (Cable cable : state.orThrow().values()) {
            if (cable.tower().equals(tower) && !cable.cut()) {
                found.add(cable);
            }
        }
        return found;
    }

    List<Cable> all() {
        return List.copyOf(state.orThrow().values());
    }

    void put(Cable cable) {
        if (!cable.equals(state.orThrow().put(cable.towed(), cable))) {
            setDirty();
        }
    }

    void remove(UUID towed) {
        if (state.orThrow().remove(towed) != null) {
            setDirty();
        }
    }
}
