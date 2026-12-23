package io.github.pkeppeler.deepcharter.records;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * The records nothing else in the world keeps (#2207): what each charter has hauled and how many wrecks it has
 * salvaged. Counting begins when a world first loads with this data. The charters that existed then are remembered,
 * so the board can say that their counts leave out what came before. Data of another version loads as
 * unreadable, is written back unchanged and is then not counted into.
 */
public final class RecordsData extends SavedData {
    public static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "records");

    /** What a charter has done since counting began. */
    public record Tally(long hauled, int salvaged) {
        static final Tally NONE = new Tally(0, 0);
    }

    private record Saved(CharterId charter, long hauled, int salvaged) {
        private static final Codec<Saved> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        CharterId.CODEC.fieldOf("charter").forGetter(Saved::charter),
                        Codec.LONG.fieldOf("hauled").forGetter(Saved::hauled),
                        Codec.INT.fieldOf("salvaged").forGetter(Saved::salvaged))
                .apply(instance, Saved::new));
    }

    /**
     * @param begun  false until counting has
     * @param before the charters that existed already when it began
     */
    private record Body(boolean begun, List<CharterId> before, List<Saved> tallies) {
        private static final MapCodec<Body> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        Codec.BOOL.fieldOf("begun").forGetter(Body::begun),
                        CharterId.CODEC.listOf().fieldOf("before").forGetter(Body::before),
                        Saved.CODEC.listOf().fieldOf("tallies").forGetter(Body::tallies))
                .apply(instance, Body::new));

        private Body {
            before = List.copyOf(before);
            tallies = List.copyOf(tallies);
        }
    }

    private static final Codec<Versioned<Body>> VERSIONED_CODEC = Versioned.codec(VERSION, Body.CODEC, Map.of());

    /** The codec of the saved data, which never fails to decode. */
    public static final Codec<RecordsData> CODEC = VERSIONED_CODEC.xmap(RecordsData::new, RecordsData::versioned);

    public static final SavedDataType<RecordsData> TYPE =
            new SavedDataType<>(ID, RecordsData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Body> state;

    public RecordsData() {
        this.state = SavedState.fresh(ID, VERSION, new Body(false, List.of(), List.of()));
    }

    private RecordsData(Versioned<Body> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, body -> body);
    }

    /** The world's counts. Call on the server thread. */
    public static RecordsData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    private Versioned<Body> versioned() {
        return state.versioned(body -> body);
    }

    /** False (logged once) when the saved data is of a version this build cannot read. */
    public boolean isReadable() {
        return state.isReadable();
    }

    /** Begins counting, once, in a world that holds {@code existing} charters already. */
    // test-seam: RecordsTest begins counting on data of its own
    public void begin(Collection<CharterId> existing) {
        Body body = state.orThrow();
        if (!body.begun()) {
            state.set(new Body(true, List.copyOf(existing), body.tallies()));
            setDirty();
        }
    }

    // test-seam: RecordsTest reads that the server start began the count
    public boolean begun() {
        return state.orThrow().begun();
    }

    /** True for a charter older than the counting: its counts leave out what it did before. */
    public boolean countsLate(CharterId charter) {
        return state.orThrow().before().contains(charter);
    }

    public Tally tally(CharterId charter) {
        return state.orThrow().tallies().stream()
                .filter(saved -> saved.charter().equals(charter))
                .findFirst()
                .map(saved -> new Tally(saved.hauled(), saved.salvaged()))
                .orElse(Tally.NONE);
    }

    /** Adds to the charter's counts. {@code hauled} dollars stop at {@link Long#MAX_VALUE}. */
    // test-seam: RecordsTest counts into data of its own
    public void add(CharterId charter, long hauled, int salvaged) {
        if (hauled < 0 || salvaged < 0) {
            throw new IllegalArgumentException("cannot count " + hauled + " hauled and " + salvaged + " salvaged");
        }
        Body body = state.orThrow();
        Map<CharterId, Saved> tallies = new LinkedHashMap<>();
        body.tallies().forEach(saved -> tallies.put(saved.charter(), saved));
        Tally now = tally(charter);
        long total = now.hauled() > Long.MAX_VALUE - hauled ? Long.MAX_VALUE : now.hauled() + hauled;
        tallies.put(charter, new Saved(charter, total, now.salvaged() + salvaged));
        state.set(new Body(body.begun(), body.before(), new ArrayList<>(tallies.values())));
        setDirty();
    }
}
