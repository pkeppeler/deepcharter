package io.github.pkeppeler.deepcharter.start;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Whether this world was started at a later {@link Stage}, and how far that has come: who has been given their share,
 * and how much of the shafts is dug. A world without the command has none. Data of another version loads as unreadable
 * and is written back unchanged (ADR 0007); the world then counts as started, but nobody is given anything.
 */
public final class StartData extends SavedData {
    public static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "later_start");

    /**
     * A late start under way, or done.
     *
     * @param stage    where the world started
     * @param crew     the players who were online as it started
     * @param charter  the charter everybody is signed on to, once the first of them is in town
     * @param players  everyone who has had their share of the kit but the pod, in order, which gives each their number
     * @param unfitted those of them whose pod is not fitted out yet
     * @param shaft    the pad's ground block in the middle of the shaft's mouth, once it is chosen
     * @param dug      how many slabs of the shafts are dug, or {@link #ALL_DUG}
     * @param badger   whether the stage has handed out the Badger its charter gets
     * @param refused  those who could not be signed on: nothing more is tried for them
     * @param reached  those who have done what their stage was started for: breached on, or found their Prospector
     */
    public record Started(
            Stage stage,
            int crew,
            Optional<CharterId> charter,
            List<UUID> players,
            List<UUID> unfitted,
            Optional<BlockPos> shaft,
            int dug,
            boolean badger,
            List<UUID> refused,
            List<UUID> reached) {
        static final int ALL_DUG = -1;

        private static final Codec<Started> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Stage.CODEC.fieldOf("stage").forGetter(Started::stage),
                        Codec.INT.fieldOf("crew").forGetter(Started::crew),
                        CharterId.CODEC.optionalFieldOf("charter").forGetter(Started::charter),
                        UUIDUtil.CODEC.listOf().fieldOf("players").forGetter(Started::players),
                        UUIDUtil.CODEC.listOf().fieldOf("unfitted").forGetter(Started::unfitted),
                        BlockPos.CODEC.optionalFieldOf("shaft").forGetter(Started::shaft),
                        Codec.INT.fieldOf("dug").forGetter(Started::dug),
                        Codec.BOOL.fieldOf("badger").forGetter(Started::badger),
                        UUIDUtil.CODEC.listOf().fieldOf("refused").forGetter(Started::refused),
                        UUIDUtil.CODEC.listOf().fieldOf("reached").forGetter(Started::reached))
                .apply(instance, Started::new));

        public Started {
            players = List.copyOf(players);
            unfitted = List.copyOf(unfitted);
            refused = List.copyOf(refused);
            reached = List.copyOf(reached);
        }

        public boolean isDug() {
            return dug == ALL_DUG;
        }

        /** Whether {@code player} is still to be brought to town and signed on. */
        boolean isDue(UUID player) {
            return !players.contains(player) && !refused.contains(player);
        }

        /** The player's number, from 1; empty for one who has had no share. */
        Optional<Integer> number(UUID player) {
            int index = players.indexOf(player);
            return index < 0 ? Optional.empty() : Optional.of(index + 1);
        }

        private Started withCharter(CharterId id) {
            return new Started(stage, crew, Optional.of(id), players, unfitted, shaft, dug, badger, refused, reached);
        }

        private Started withPlayer(UUID player) {
            List<UUID> all = new ArrayList<>(players);
            all.add(player);
            List<UUID> waiting = new ArrayList<>(unfitted);
            waiting.add(player);
            return new Started(stage, crew, charter, all, waiting, shaft, dug, badger, refused, reached);
        }

        private Started withFitted(UUID player) {
            List<UUID> waiting = new ArrayList<>(unfitted);
            waiting.remove(player);
            return new Started(stage, crew, charter, players, waiting, shaft, dug, badger, refused, reached);
        }

        private Started withRefused(UUID player) {
            List<UUID> all = new ArrayList<>(refused);
            all.add(player);
            return new Started(stage, crew, charter, players, unfitted, shaft, dug, badger, all, reached);
        }

        private Started withReached(UUID player) {
            List<UUID> all = new ArrayList<>(reached);
            all.add(player);
            return new Started(stage, crew, charter, players, unfitted, shaft, dug, badger, refused, all);
        }

        private Started withBadger() {
            return new Started(stage, crew, charter, players, unfitted, shaft, dug, true, refused, reached);
        }

        private Started withShaft(BlockPos at) {
            return new Started(stage, crew, charter, players, unfitted, Optional.of(at), dug, badger, refused, reached);
        }

        private Started withDug(int slabs) {
            return new Started(stage, crew, charter, players, unfitted, shaft, slabs, badger, refused, reached);
        }
    }

    private static final MapCodec<Optional<Started>> BODY = Started.CODEC.optionalFieldOf("started");
    private static final Codec<Versioned<Optional<Started>>> VERSIONED_CODEC = Versioned.codec(VERSION, BODY);

    /** The codec of the saved data, which never fails to decode. */
    public static final Codec<StartData> CODEC = VERSIONED_CODEC.xmap(StartData::new, StartData::versioned);

    public static final SavedDataType<StartData> TYPE =
            new SavedDataType<>(ID, StartData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Optional<Started>> state;

    public StartData() {
        this.state = SavedState.fresh(ID, VERSION, Optional.empty());
    }

    private StartData(Versioned<Optional<Started>> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, started -> started);
    }

    public static StartData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    private Versioned<Optional<Started>> versioned() {
        return state.versioned(started -> started);
    }

    /** False (logged once) when the saved data is of a version this build cannot read. */
    public boolean isReadable() {
        return state.isReadable();
    }

    /** How this world was started, if it was started late and that can be read. Never throws. */
    public Optional<Started> started() {
        return state.isReadable() ? state.orThrow() : Optional.empty();
    }

    void begin(Stage stage, int crew) {
        if (state.orThrow().isPresent()) {
            throw new IllegalStateException("this world is started already");
        }
        state.set(Optional.of(new Started(
                stage,
                crew,
                Optional.empty(),
                List.of(),
                List.of(),
                Optional.empty(),
                0,
                false,
                List.of(),
                List.of())));
        setDirty();
    }

    private void change(UnaryOperator<Started> change) {
        state.set(Optional.of(change.apply(state.orThrow().orElseThrow())));
        setDirty();
    }

    void setCharter(CharterId charter) {
        change(started -> started.withCharter(charter));
    }

    void add(UUID player) {
        change(started -> started.withPlayer(player));
    }

    void fitted(UUID player) {
        change(started -> started.withFitted(player));
    }

    void refuse(UUID player) {
        change(started -> started.withRefused(player));
    }

    void reach(UUID player) {
        change(started -> started.withReached(player));
    }

    void setBadger() {
        change(Started::withBadger);
    }

    void setShaft(BlockPos at) {
        change(started -> started.withShaft(at));
    }

    void setDug(int slabs) {
        change(started -> started.withDug(slabs));
    }
}
