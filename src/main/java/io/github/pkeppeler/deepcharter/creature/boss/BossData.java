package io.github.pkeppeler.deepcharter.creature.boss;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * How far each charter has driven one boss off, and where it is awake, saved with the world, so that a crew that dies,
 * leaves or stops the server finds it as it was. A charter with no record has not met it. Data of another version loads
 * as unreadable and is written back unchanged: what is done meanwhile counts until the server stops, so that the fight
 * can be won, and is then forgotten. Each boss has a file of its own.
 */
public abstract class BossData extends SavedData {
    /** The version of what is saved, the same for every boss. */
    public static final int VERSION = 1;

    /**
     * What one charter has done.
     *
     * @param driven how far off it is driven, from 0 (untouched) to 1 (gone for good, for this charter)
     * @param heard  whether this charter's own noise has woken it once, such as its drill at the Undertow's breach:
     *               noise alone never wakes it for them again
     */
    public record Record(float driven, boolean heard) {
        public static final Record NONE = new Record(0, false);

        public Record {
            if (!(driven >= 0 && driven <= 1)) {
                throw new IllegalArgumentException("driven off is a share from 0 to 1, got " + driven);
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
    protected record Saved(List<Entry> charters, List<GlobalPos> awake) {
        private static final MapCodec<Saved> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        Entry.CODEC.listOf().fieldOf("charters").forGetter(Saved::charters),
                        GlobalPos.CODEC.listOf().fieldOf("awake").forGetter(Saved::awake))
                .apply(instance, Saved::new));
    }

    /** The live state. */
    private record Live(Map<CharterId, Record> records, Set<GlobalPos> awake) {
        private Live() {
            this(new LinkedHashMap<>(), new LinkedHashSet<>());
        }
    }

    private final SavedState<Live> state;
    /** What counts while the saved data cannot be read. */
    private final Live meanwhile = new Live();

    /** A world that has none yet. */
    protected BossData(Identifier id) {
        this.state = SavedState.fresh(id, VERSION, new Live());
    }

    protected BossData(Identifier id, Versioned<Saved> loaded) {
        this.state = SavedState.load(id, VERSION, loaded, saved -> {
            Live live = new Live();
            saved.charters().forEach(entry -> live.records().put(entry.charter(), entry.record()));
            live.awake().addAll(saved.awake());
            return live;
        });
    }

    /** The codec of a boss's file, which {@code make} makes its data of. */
    protected static <D extends BossData> Codec<D> codec(Function<Versioned<Saved>, D> make) {
        return Versioned.codec(VERSION, Saved.CODEC).xmap(make, BossData::versioned);
    }

    private Versioned<Saved> versioned() {
        return state.versioned(live -> {
            List<Entry> entries = new ArrayList<>();
            live.records().forEach((charter, record) -> entries.add(new Entry(charter, record)));
            return new Saved(entries, List.copyOf(live.awake()));
        });
    }

    /** What counts now: what is saved, or, when that cannot be read (logged once), what was done since. */
    private Live live() {
        return state.isReadable() ? state.orThrow() : meanwhile;
    }

    /** What {@code charter} has done. */
    protected final Record recordOf(CharterId charter) {
        return live().records().getOrDefault(charter, Record.NONE);
    }

    /** Changes what {@code charter} has done. */
    protected final void change(CharterId charter, UnaryOperator<Record> change) {
        Record before = recordOf(charter);
        Record after = change.apply(before);
        if (!after.equals(before)) {
            live().records().put(charter, after);
            setDirty();
        }
    }

    /** Whether it is awake in the lair at {@code lair}. */
    // test-seam: what a restart reads is a copy of this record, which no server holds
    public final boolean isAwakeAt(GlobalPos lair) {
        return live().awake().contains(lair);
    }

    /** The lairs in which it is awake. */
    protected final List<GlobalPos> lairs() {
        return List.copyOf(live().awake());
    }

    protected final void markAwake(GlobalPos lair, boolean awake) {
        Set<GlobalPos> lairs = live().awake();
        if (awake ? lairs.add(lair) : lairs.remove(lair)) {
            setDirty();
        }
    }
}
