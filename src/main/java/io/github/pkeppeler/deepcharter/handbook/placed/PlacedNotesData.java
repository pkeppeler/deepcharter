package io.github.pkeppeler.deepcharter.handbook.placed;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Where each charter's {@link PlacedNote}s were set (#2760), saved with the world. What a charter has found is {@code
 * NotesData}'s. Data of another version loads as unreadable and is written back unchanged, and no Note is set then.
 */
public final class PlacedNotesData extends SavedData {
    public static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "placed_notes");

    /**
     * A sheet as it was set, and the lamp beside it.
     *
     * @param at   the Note's block, or the lowest cell of MOLE-0117 to the north-west
     * @param lamp its lamp, where it has one of its own
     */
    public record Sheet(GlobalPos at, Optional<BlockPos> lamp) {
        static final Codec<Sheet> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        GlobalPos.CODEC.fieldOf("at").forGetter(Sheet::at),
                        BlockPos.CODEC.optionalFieldOf("lamp").forGetter(Sheet::lamp))
                .apply(instance, Sheet::new));
    }

    /**
     * One Note of one charter.
     *
     * @param sheet where it lies
     * @param met   whether somebody has been by it: then it stays
     * @param moves how often it was set again
     * @param old   sheets nobody met, which go once their ground is loaded and nobody is near
     */
    public record Place(Sheet sheet, boolean met, int moves, List<Sheet> old) {
        static final Codec<Place> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Sheet.CODEC.fieldOf("sheet").forGetter(Place::sheet),
                        Codec.BOOL.fieldOf("met").forGetter(Place::met),
                        Codec.INT.fieldOf("moves").forGetter(Place::moves),
                        Sheet.CODEC.listOf().fieldOf("old").forGetter(Place::old))
                .apply(instance, Place::new));

        public Place {
            old = List.copyOf(old);
        }

        static Place first(Sheet sheet) {
            return new Place(sheet, false, 0, List.of());
        }

        Place meet() {
            return new Place(sheet, true, moves, old);
        }

        /** As it is once {@code next} is set in the place of a sheet nobody met. */
        Place moveTo(Sheet next) {
            List<Sheet> left = new ArrayList<>(old);
            left.add(sheet);
            return new Place(next, false, moves + 1, left);
        }

        Place without(Sheet gone) {
            return new Place(
                    sheet,
                    met,
                    moves,
                    old.stream().filter(one -> !one.equals(gone)).toList());
        }
    }

    private record Entry(CharterId charter, int note, Place place) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        CharterId.CODEC.fieldOf("charter").forGetter(Entry::charter),
                        Codec.INT.fieldOf("note").forGetter(Entry::note),
                        Place.CODEC.fieldOf("place").forGetter(Entry::place))
                .apply(instance, Entry::new));
    }

    private record Key(CharterId charter, int note) {}

    public static final Codec<PlacedNotesData> CODEC = Versioned.codec(
                    VERSION, Entry.CODEC.listOf().fieldOf("places"))
            .xmap(PlacedNotesData::new, PlacedNotesData::versioned);
    // Datafixer type: as for NotesData.
    public static final SavedDataType<PlacedNotesData> TYPE =
            new SavedDataType<>(ID, PlacedNotesData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Map<Key, Place>> state;

    public PlacedNotesData() {
        this.state = SavedState.fresh(ID, VERSION, new LinkedHashMap<>());
    }

    private PlacedNotesData(Versioned<List<Entry>> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, entries -> {
            Map<Key, Place> places = new LinkedHashMap<>();
            entries.forEach(entry -> places.put(new Key(entry.charter(), entry.note()), entry.place()));
            return places;
        });
    }

    private Versioned<List<Entry>> versioned() {
        return state.versioned(places -> places.entrySet().stream()
                .map(entry -> new Entry(entry.getKey().charter(), entry.getKey().note(), entry.getValue()))
                .toList());
    }

    /** The world's record; empty, and logged once, while it cannot be read. Never throws. */
    static Optional<PlacedNotesData> readable(MinecraftServer server) {
        return Optional.of(server.getDataStorage().computeIfAbsent(TYPE)).filter(data -> data.state.isReadable());
    }

    /** Where {@code note} lies for {@code charter}; empty while it is not set, and while the record cannot be read. */
    // test-seam: tests and evidence scenes go to what was set
    public static Optional<Place> placeOf(MinecraftServer server, CharterId charter, PlacedNote note) {
        return readable(server).flatMap(data -> data.place(charter, note));
    }

    Optional<Place> place(CharterId charter, PlacedNote note) {
        return Optional.ofNullable(state.orThrow().get(new Key(charter, note.number())));
    }

    void put(CharterId charter, PlacedNote note, Place place) {
        if (!place.equals(state.orThrow().put(new Key(charter, note.number()), place))) {
            setDirty();
        }
    }

    /** Every MOLE-0117 there is, whoever's. */
    List<Sheet> moles() {
        return state.orThrow().entrySet().stream()
                .filter(entry -> entry.getKey().note() == PlacedNote.MOLE.number())
                .map(entry -> entry.getValue().sheet())
                .toList();
    }
}
