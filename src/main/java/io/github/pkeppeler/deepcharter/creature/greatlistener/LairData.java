package io.github.pkeppeler.deepcharter.creature.greatlistener;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Where the Great Listener's lair is (#929): one in a world, for good once its floor is laid. Data of another version
 * loads as unreadable and is written back unchanged, and no second lair is laid then.
 */
public final class LairData extends SavedData {
    public static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "great_listener_lair");

    /**
     * The lair.
     *
     * @param middle  over the middle of its floor
     * @param feet    where its feet stand
     * @param nervium where the Nervium stands
     */
    public record Lair(GlobalPos middle, List<BlockPos> feet, BlockPos nervium) {
        private static final Codec<Lair> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        GlobalPos.CODEC.fieldOf("middle").forGetter(Lair::middle),
                        BlockPos.CODEC.listOf().fieldOf("feet").forGetter(Lair::feet),
                        BlockPos.CODEC.fieldOf("nervium").forGetter(Lair::nervium))
                .apply(instance, Lair::new));

        public Lair {
            feet = List.copyOf(feet);
        }
    }

    /** The lair, and the charters whose people have stood in it. */
    private record Body(Optional<Lair> lair, Set<CharterId> found) {
        private static final MapCodec<Body> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        Lair.CODEC.optionalFieldOf("lair").forGetter(Body::lair),
                        CharterId.CODEC
                                .listOf()
                                .<Set<CharterId>>xmap(LinkedHashSet::new, List::copyOf)
                                .optionalFieldOf("found", Set.of())
                                .forGetter(Body::found))
                .apply(instance, Body::new));
    }

    public static final Codec<LairData> CODEC =
            Versioned.codec(VERSION, Body.CODEC).xmap(LairData::new, LairData::versioned);
    // Datafixer type: as for CharterData (ADR 0007).
    public static final SavedDataType<LairData> TYPE =
            new SavedDataType<>(ID, LairData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Body> state;

    public LairData() {
        this.state = SavedState.fresh(ID, VERSION, new Body(Optional.empty(), Set.of()));
    }

    /** A world whose lair is {@code lair}. */
    // test-seam: a test has the world's lair in a hall of its own
    public static LairData of(Lair lair) {
        LairData data = new LairData();
        data.state.set(new Body(Optional.of(lair), Set.of()));
        return data;
    }

    private LairData(Versioned<Body> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, body -> body);
    }

    private Versioned<Body> versioned() {
        return state.versioned(body -> body);
    }

    private static LairData in(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    /** The world's lair; empty while it has none, or when that cannot be read. */
    public static Optional<Lair> lair(MinecraftServer server) {
        return in(server).state.readable().flatMap(Body::lair);
    }

    /** Whether the world is still to get one: not when the record cannot be read. */
    // test-seam: a test holds that a record nobody can read wants no second lair
    public static boolean isWanted(MinecraftServer server) {
        return in(server).state.readable().filter(body -> body.lair().isEmpty()).isPresent();
    }

    static void set(MinecraftServer server, Lair lair) {
        LairData data = in(server);
        data.state.set(new Body(Optional.of(lair), Set.of()));
        data.setDirty();
    }

    /** Whether one of {@code charter} has stood in the world's lair. */
    static boolean isFound(MinecraftServer server, CharterId charter) {
        return in(server)
                .state
                .readable()
                .filter(body -> body.found().contains(charter))
                .isPresent();
    }

    /** One of {@code charter} stands in the world's lair. */
    static void find(MinecraftServer server, CharterId charter) {
        LairData data = in(server);
        data.state.readable().filter(body -> !body.found().contains(charter)).ifPresent(body -> {
            Set<CharterId> found = new LinkedHashSet<>(body.found());
            found.add(charter);
            data.state.set(new Body(body.lair(), Set.copyOf(found)));
            data.setDirty();
        });
    }
}
