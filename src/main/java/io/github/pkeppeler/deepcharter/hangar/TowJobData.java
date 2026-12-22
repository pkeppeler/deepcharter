package io.github.pkeppeler.deepcharter.hangar;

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
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Where each charter stands with the first tow ({@link TowJob}, #2204), saved with the world. A record of its own, so
 * the hangar's is not versioned for it. Data of another version loads as unreadable and is written back unchanged.
 */
public final class TowJobData extends SavedData {
    public static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "tow_job");

    /**
     * One charter's job. A charter with no entry has not taken it.
     *
     * @param wreck   the wreck it is to bring home; empty once it is home, or when the wreck left the world
     * @param done    the wreck came home and the bounty was paid: the job is not offered again
     * @param tugUsed the charter has had its free tug
     */
    public record Job(CharterId charter, Optional<UUID> wreck, boolean done, boolean tugUsed) {
        private static final Codec<Job> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        CharterId.CODEC.fieldOf("charter").forGetter(Job::charter),
                        UUIDUtil.CODEC.optionalFieldOf("wreck").forGetter(Job::wreck),
                        Codec.BOOL.fieldOf("done").forGetter(Job::done),
                        Codec.BOOL.fieldOf("tug_used").forGetter(Job::tugUsed))
                .apply(instance, Job::new));
    }

    private static final Codec<Versioned<List<Job>>> VERSIONED_CODEC =
            Versioned.codec(VERSION, Job.CODEC.listOf().fieldOf("jobs"));
    public static final Codec<TowJobData> CODEC = VERSIONED_CODEC.xmap(TowJobData::new, TowJobData::versioned);
    // Datafixer type: as for CharterData (ADR 0007), vanilla's fixers find nothing of theirs in a file that carries our
    // own version.
    public static final SavedDataType<TowJobData> TYPE =
            new SavedDataType<>(ID, TowJobData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Map<CharterId, Job>> state;

    public TowJobData() {
        this.state = SavedState.fresh(ID, VERSION, new LinkedHashMap<>());
    }

    private TowJobData(Versioned<List<Job>> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, jobs -> {
            Map<CharterId, Job> map = new LinkedHashMap<>();
            jobs.forEach(job -> map.put(job.charter(), job));
            return map;
        });
    }

    private Versioned<List<Job>> versioned() {
        return state.versioned(live -> new ArrayList<>(live.values()));
    }

    /** The world's jobs if they are readable; otherwise empty, after logging that once. Never throws. */
    static Optional<TowJobData> readable(MinecraftServer server) {
        TowJobData data = server.getDataStorage().computeIfAbsent(TYPE);
        return data.state.isReadable() ? Optional.of(data) : Optional.empty();
    }

    Optional<Job> of(CharterId charter) {
        return Optional.ofNullable(state.orThrow().get(charter));
    }

    /** The job whose wreck is {@code pod}. */
    Optional<Job> holding(UUID pod) {
        return state.orThrow().values().stream()
                .filter(job -> job.wreck().filter(pod::equals).isPresent())
                .findFirst();
    }

    void put(Job job) {
        if (!job.equals(state.orThrow().put(job.charter(), job))) {
            setDirty();
        }
    }
}
