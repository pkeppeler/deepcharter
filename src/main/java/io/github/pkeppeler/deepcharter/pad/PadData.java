package io.github.pkeppeler.deepcharter.pad;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * The pad plates of the world: a charter has at most one in the hall of each of its outposts, so a plate is named by its
 * charter and layer. The plate's block is the truth about whether it is still there: a trip that finds none forgets it.
 *
 * <p>The saved form has a {@link #VERSION}. Data of another version loads as unreadable, is written back unchanged, and
 * every use of it throws, as for {@code OutpostData}: callers on a callback check {@link #isReadable()} first.
 */
public final class PadData extends SavedData {
    public static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pads");

    /**
     * One plate.
     *
     * @param charter   the charter that set it down
     * @param layer     the layer of the outpost it lies in
     * @param dimension the level of that outpost
     * @param pos       the plate's block
     */
    public record Plate(CharterId charter, int layer, ResourceKey<Level> dimension, BlockPos pos) {
        private static final Codec<Plate> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        CharterId.CODEC.fieldOf("charter").forGetter(Plate::charter),
                        Codec.INT.fieldOf("layer").forGetter(Plate::layer),
                        Level.RESOURCE_KEY_CODEC.fieldOf("dimension").forGetter(Plate::dimension),
                        BlockPos.CODEC.fieldOf("pos").forGetter(Plate::pos))
                .apply(instance, Plate::new));
    }

    private static final Codec<Versioned<List<Plate>>> VERSIONED_CODEC =
            Versioned.codec(VERSION, Plate.CODEC.listOf().fieldOf("plates"), Map.of());

    /** The codec of the saved data, which never fails to decode. */
    public static final Codec<PadData> CODEC = VERSIONED_CODEC.xmap(PadData::new, PadData::versioned);

    public static final SavedDataType<PadData> TYPE =
            new SavedDataType<>(ID, PadData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<List<Plate>> state;

    public PadData() {
        this.state = SavedState.fresh(ID, VERSION, new ArrayList<>());
    }

    private PadData(Versioned<List<Plate>> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, ArrayList::new);
    }

    /** The world's plates. Call on the server thread. */
    public static PadData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    private Versioned<List<Plate>> versioned() {
        return state.versioned(List::copyOf);
    }

    /** False (logged once) when the saved data is of a version this build cannot read: every other method then throws. */
    public boolean isReadable() {
        return state.isReadable();
    }

    /** Every plate, in the order set down. */
    public List<Plate> all() {
        return List.copyOf(state.orThrow());
    }

    /** The charter's plate in {@code layer}, if it has one. */
    public Optional<Plate> of(CharterId charter, int layer) {
        return state.orThrow().stream()
                .filter(plate -> plate.charter().equals(charter) && plate.layer() == layer)
                .findFirst();
    }

    /** The plate at {@code pos} of {@code dimension}, if one is recorded there. */
    public Optional<Plate> at(ResourceKey<Level> dimension, BlockPos pos) {
        return state.orThrow().stream()
                .filter(plate ->
                        plate.dimension().equals(dimension) && plate.pos().equals(pos))
                .findFirst();
    }

    /** Records {@code plate}, in place of the one its charter had in that layer. */
    void put(Plate plate) {
        forget(plate.charter(), plate.layer());
        state.orThrow().add(plate);
        setDirty();
    }

    /** Forgets the charter's plate in {@code layer}, if it has one. */
    void forget(CharterId charter, int layer) {
        if (state.orThrow().removeIf(plate -> plate.charter().equals(charter) && plate.layer() == layer)) {
            setDirty();
        }
    }
}
