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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * How far each charter has driven the Undertow down, and where it is awake (#922), saved with the world, so that a crew
 * that dies, leaves or stops the server finds it as far down as it was. A charter with no record has not met it. Data
 * of another version loads as unreadable and is written back unchanged.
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

    /** What is saved: each charter's record, and the lairs in which it is awake. */
    private record Saved(List<Entry> charters, List<GlobalPos> awake) {
        private static final MapCodec<Saved> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        Entry.CODEC.listOf().fieldOf("charters").forGetter(Saved::charters),
                        GlobalPos.CODEC.listOf().fieldOf("awake").forGetter(Saved::awake))
                .apply(instance, Saved::new));
    }

    /** The live state. */
    private record Live(Map<CharterId, Record> records, Set<GlobalPos> awake) {}

    public static final Codec<UndertowData> CODEC =
            Versioned.codec(VERSION, Saved.CODEC).xmap(UndertowData::new, UndertowData::versioned);
    // Datafixer type: as for CharterData (ADR 0007).
    public static final SavedDataType<UndertowData> TYPE =
            new SavedDataType<>(ID, UndertowData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Live> state;

    public UndertowData() {
        this.state = SavedState.fresh(ID, VERSION, new Live(new LinkedHashMap<>(), new LinkedHashSet<>()));
    }

    private UndertowData(Versioned<Saved> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, saved -> {
            Map<CharterId, Record> records = new LinkedHashMap<>();
            saved.charters().forEach(entry -> records.put(entry.charter(), entry.record()));
            return new Live(records, new LinkedHashSet<>(saved.awake()));
        });
    }

    private Versioned<Saved> versioned() {
        return state.versioned(live -> {
            List<Entry> entries = new ArrayList<>();
            live.records().forEach((charter, record) -> entries.add(new Entry(charter, record)));
            return new Saved(entries, List.copyOf(live.awake()));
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
                .map(data -> data.state.orThrow().records().getOrDefault(charter, Record.NONE))
                .orElse(Record.NONE);
    }

    /** Changes what {@code charter} has done. */
    // test-seam: a test of the end of a fight begins near it
    public static void update(MinecraftServer server, CharterId charter, UnaryOperator<Record> change) {
        readable(server).ifPresent(data -> {
            Map<CharterId, Record> records = data.state.orThrow().records();
            Record before = records.getOrDefault(charter, Record.NONE);
            Record after = change.apply(before);
            if (!after.equals(before)) {
                records.put(charter, after);
                data.setDirty();
            }
        });
    }

    /** Whether it is awake in the lair at {@code lair}. */
    // test-seam: what a restart reads is a copy of this record, which no server holds
    public boolean isAwakeAt(GlobalPos lair) {
        return state.orThrow().awake().contains(lair);
    }

    /** The lairs in which it is awake. */
    static List<GlobalPos> awake(MinecraftServer server) {
        return readable(server)
                .map(data -> List.copyOf(data.state.orThrow().awake()))
                .orElse(List.of());
    }

    static void setAwake(MinecraftServer server, GlobalPos lair, boolean awake) {
        readable(server).ifPresent(data -> {
            Set<GlobalPos> lairs = data.state.orThrow().awake();
            if (awake ? lairs.add(lair) : lairs.remove(lair)) {
                data.setDirty();
            }
        });
    }
}
