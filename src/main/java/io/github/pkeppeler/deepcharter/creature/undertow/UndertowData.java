package io.github.pkeppeler.deepcharter.creature.undertow;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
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
import java.util.function.UnaryOperator;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * How far each charter has driven the Undertow down (#922), saved with the world, so that a crew that dies, leaves or
 * stops the server finds it as far down as it was. A charter with no record has not met it. Data of another version
 * loads as unreadable and is written back unchanged.
 */
public final class UndertowData extends SavedData {
    public static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "undertow");

    /**
     * What one charter has done.
     *
     * @param driven how far down it is, from 0 (untouched) to 1 (gone for good, for this charter)
     * @param heard  whether this charter's drill on the breach has woken it once: the breach never wakes it again
     */
    public record Record(float driven, boolean heard) {
        public static final Record NONE = new Record(0, false);

        public Record {
            if (!(driven >= 0 && driven <= 1)) {
                throw new IllegalArgumentException("driven down is a share from 0 to 1, got " + driven);
            }
        }

        public boolean isBeaten() {
            return driven >= 1;
        }
    }

    private record Entry(CharterId charter, Record record) {
        private static final Codec<Entry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        CharterId.CODEC.fieldOf("charter").forGetter(Entry::charter),
                        Codec.floatRange(0, 1)
                                .fieldOf("driven")
                                .forGetter(entry -> entry.record().driven()),
                        Codec.BOOL
                                .fieldOf("heard")
                                .forGetter(entry -> entry.record().heard()))
                .apply(instance, (charter, driven, heard) -> new Entry(charter, new Record(driven, heard))));
    }

    private static final MapCodec<List<Entry>> BODY = Entry.CODEC.listOf().fieldOf("charters");
    public static final Codec<UndertowData> CODEC =
            Versioned.codec(VERSION, BODY).xmap(UndertowData::new, UndertowData::versioned);
    // Datafixer type: as for CharterData (ADR 0007).
    public static final SavedDataType<UndertowData> TYPE =
            new SavedDataType<>(ID, UndertowData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Map<CharterId, Record>> state;

    public UndertowData() {
        this.state = SavedState.fresh(ID, VERSION, new LinkedHashMap<>());
    }

    private UndertowData(Versioned<List<Entry>> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, entries -> {
            Map<CharterId, Record> records = new LinkedHashMap<>();
            entries.forEach(entry -> records.put(entry.charter(), entry.record()));
            return records;
        });
    }

    private Versioned<List<Entry>> versioned() {
        return state.versioned(records -> {
            List<Entry> entries = new ArrayList<>();
            records.forEach((charter, record) -> entries.add(new Entry(charter, record)));
            return entries;
        });
    }

    /** The world's record if it can be read; otherwise empty, after logging that once. Never throws. */
    private static Optional<UndertowData> readable(MinecraftServer server) {
        UndertowData data = server.getDataStorage().computeIfAbsent(TYPE);
        return data.state.isReadable() ? Optional.of(data) : Optional.empty();
    }

    /** What {@code charter} has done. Data that cannot be read says nothing yet: it wakes, and can be driven down. */
    public static Record of(MinecraftServer server, CharterId charter) {
        return readable(server)
                .map(data -> data.state.orThrow().getOrDefault(charter, Record.NONE))
                .orElse(Record.NONE);
    }

    static void update(MinecraftServer server, CharterId charter, UnaryOperator<Record> change) {
        readable(server).ifPresent(data -> {
            Map<CharterId, Record> records = data.state.orThrow();
            Record before = records.getOrDefault(charter, Record.NONE);
            Record after = change.apply(before);
            if (!after.equals(before)) {
                records.put(charter, after);
                data.setDirty();
            }
        });
    }
}
