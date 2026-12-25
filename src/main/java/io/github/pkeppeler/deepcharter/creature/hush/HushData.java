package io.github.pkeppeler.deepcharter.creature.hush;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * The charters that have towed a Badger out from under the Hush (#920): it wakes for none of them again. Saved with the
 * world. Whether it is awake now, and how much of the growth is cut, is the Badger's own ({@code PodGrowth}). Data of
 * another version loads as unreadable and is written back unchanged.
 */
public final class HushData extends SavedData {
    public static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hush");
    private static final MapCodec<List<CharterId>> BODY =
            CharterId.CODEC.listOf().fieldOf("beaten");
    private static final Codec<Versioned<List<CharterId>>> VERSIONED_CODEC = Versioned.codec(VERSION, BODY);
    public static final Codec<HushData> CODEC = VERSIONED_CODEC.xmap(HushData::new, HushData::versioned);
    // Datafixer type: as for CharterData (ADR 0007).
    public static final SavedDataType<HushData> TYPE =
            new SavedDataType<>(ID, HushData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Set<CharterId>> state;

    public HushData() {
        this.state = SavedState.fresh(ID, VERSION, new LinkedHashSet<>());
    }

    private HushData(Versioned<List<CharterId>> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, LinkedHashSet::new);
    }

    private Versioned<List<CharterId>> versioned() {
        return state.versioned(beaten -> new ArrayList<>(beaten));
    }

    /** The world's record if it can be read; otherwise empty, after logging that once. Never throws. */
    private static Optional<HushData> readable(MinecraftServer server) {
        HushData data = server.getDataStorage().computeIfAbsent(TYPE);
        return data.state.isReadable() ? Optional.of(data) : Optional.empty();
    }

    /** Whether {@code charter} is done with the Hush. A record that cannot be read says no: it wakes, and can be beaten. */
    public static boolean hasBeaten(MinecraftServer server, CharterId charter) {
        return readable(server)
                .map(data -> data.state.orThrow().contains(charter))
                .orElse(false);
    }

    static void beat(MinecraftServer server, CharterId charter) {
        readable(server).ifPresent(data -> {
            if (data.state.orThrow().add(charter)) {
                data.setDirty();
            }
        });
    }
}
