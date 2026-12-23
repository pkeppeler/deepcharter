package io.github.pkeppeler.deepcharter.hangar;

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
     * @param wreck    the wreck it is to bring home; empty before it is laid, once it is home, or when it left the
     *                 world
     * @param done     the wreck came home and the bounty was paid: the job is not offered again
     * @param tugUsed  the charter has had its free tug
     * @param spot     the shaft the charter holds while its job is open
     * @param fuseOwed the Pay Office fuse is earned and nobody has been handed it yet
     * @param freeTug  the job's free tug, to give it back if it docks with nothing in tow
     * @param announced the charter has been told that the job is on offer
     * @param taker    who pressed for it last: the one the objective line sends for the tug
     */
    public record Job(
            CharterId charter,
            Optional<UUID> wreck,
            boolean done,
            boolean tugUsed,
            Optional<Integer> spot,
            boolean fuseOwed,
            Optional<UUID> freeTug,
            boolean announced,
            Optional<UUID> taker) {
        private static final Codec<Job> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        CharterId.CODEC.fieldOf("charter").forGetter(Job::charter),
                        UUIDUtil.CODEC.optionalFieldOf("wreck").forGetter(Job::wreck),
                        Codec.BOOL.fieldOf("done").forGetter(Job::done),
                        Codec.BOOL.fieldOf("tug_used").forGetter(Job::tugUsed),
                        Codec.INT.optionalFieldOf("spot").forGetter(Job::spot),
                        Codec.BOOL.fieldOf("fuse_owed").forGetter(Job::fuseOwed),
                        UUIDUtil.CODEC.optionalFieldOf("free_tug").forGetter(Job::freeTug),
                        Codec.BOOL.fieldOf("announced").forGetter(Job::announced),
                        UUIDUtil.CODEC.optionalFieldOf("taker").forGetter(Job::taker))
                .apply(instance, Job::new));

        /** True while the job is held and its free tug is still to be had. */
        boolean owesTug() {
            return spot.isPresent() && !tugUsed;
        }

        /** A charter that has not taken the job yet. */
        private static Job none(CharterId charter) {
            return new Job(
                    charter,
                    Optional.empty(),
                    false,
                    false,
                    Optional.empty(),
                    false,
                    Optional.empty(),
                    false,
                    Optional.empty());
        }

        private Job with(Optional<UUID> pod, boolean isDone, Optional<Integer> at, boolean owesFuse) {
            return new Job(charter, pod, isDone, tugUsed, at, owesFuse, freeTug, announced, taker);
        }

        /** Holding the shaft {@code at}, its wreck not laid yet. */
        Job claiming(int at, UUID by) {
            return new Job(
                    charter,
                    Optional.empty(),
                    done,
                    tugUsed,
                    Optional.of(at),
                    fuseOwed,
                    freeTug,
                    announced,
                    Optional.of(by));
        }

        Job laid(UUID pod) {
            return with(Optional.of(pod), done, spot, fuseOwed);
        }

        /** The wreck left the world some other way: the shaft is let go and the job is offered again. */
        Job reopened() {
            return with(Optional.empty(), done, Optional.empty(), fuseOwed);
        }

        Job finished(boolean owesFuse) {
            return with(Optional.empty(), true, Optional.empty(), owesFuse);
        }

        Job withFuseHanded() {
            return with(wreck, done, spot, false);
        }

        /** The charter has its free tug, {@code tug}. */
        Job withTug(UUID tug) {
            return new Job(charter, wreck, done, true, spot, fuseOwed, Optional.of(tug), announced, taker);
        }

        /** The free tug has been used for something else: it can no longer be given back. */
        Job withFreeTugSpent() {
            return new Job(charter, wreck, done, tugUsed, spot, fuseOwed, Optional.empty(), announced, taker);
        }

        /** The free tug is back unused: the next one is free again. */
        Job withTugBack() {
            return new Job(charter, wreck, done, false, spot, fuseOwed, Optional.empty(), announced, taker);
        }

        Job withAnnounced() {
            return new Job(charter, wreck, done, tugUsed, spot, fuseOwed, freeTug, true, taker);
        }
    }

    /**
     * The saved body.
     *
     * @param jobs one entry for each charter that has taken the job
     * @param cut  the shafts that have been cut, each once in a world
     */
    private record Body(List<Job> jobs, List<Integer> cut) {
        private static final MapCodec<Body> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        Job.CODEC.listOf().fieldOf("jobs").forGetter(Body::jobs),
                        Codec.INT.listOf().fieldOf("cut").forGetter(Body::cut))
                .apply(instance, Body::new));
    }

    private static final class Live {
        final Map<CharterId, Job> jobs = new LinkedHashMap<>();
        final Set<Integer> cut = new LinkedHashSet<>();
    }

    private static final Codec<Versioned<Body>> VERSIONED_CODEC = Versioned.codec(VERSION, Body.CODEC);
    public static final Codec<TowJobData> CODEC = VERSIONED_CODEC.xmap(TowJobData::new, TowJobData::versioned);
    // Datafixer type: as for CharterData (ADR 0007), vanilla's fixers find nothing of theirs in a file that carries our
    // own version.
    public static final SavedDataType<TowJobData> TYPE =
            new SavedDataType<>(ID, TowJobData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Live> state;

    public TowJobData() {
        this.state = SavedState.fresh(ID, VERSION, new Live());
    }

    private TowJobData(Versioned<Body> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, body -> {
            Live live = new Live();
            body.jobs().forEach(job -> live.jobs.put(job.charter(), job));
            live.cut.addAll(body.cut());
            return live;
        });
    }

    private Versioned<Body> versioned() {
        return state.versioned(live -> new Body(new ArrayList<>(live.jobs.values()), new ArrayList<>(live.cut)));
    }

    /** The world's jobs if they are readable; otherwise empty, after logging that once. Never throws. */
    static Optional<TowJobData> readable(MinecraftServer server) {
        TowJobData data = server.getDataStorage().computeIfAbsent(TYPE);
        return data.state.isReadable() ? Optional.of(data) : Optional.empty();
    }

    Optional<Job> of(CharterId charter) {
        return Optional.ofNullable(state.orThrow().jobs.get(charter));
    }

    /** The charter's job, a fresh one if it has none. */
    Job ofOrNone(CharterId charter) {
        return of(charter).orElseGet(() -> Job.none(charter));
    }

    List<Job> all() {
        return List.copyOf(state.orThrow().jobs.values());
    }

    /** The job whose wreck is {@code pod}. */
    Optional<Job> holding(UUID pod) {
        return state.orThrow().jobs.values().stream()
                .filter(job -> job.wreck().filter(pod::equals).isPresent())
                .findFirst();
    }

    /** The job that holds the shaft {@code spot}. */
    Optional<Job> claimant(int spot) {
        return state.orThrow().jobs.values().stream()
                .filter(job -> job.spot().filter(held -> held == spot).isPresent())
                .findFirst();
    }

    // test-seam: TowJobTest reads that a cut shaft survives a save
    public boolean isCut(int spot) {
        return state.orThrow().cut.contains(spot);
    }

    // test-seam: TowJobTest records a cut shaft to save and load
    public void markCut(int spot) {
        if (state.orThrow().cut.add(spot)) {
            setDirty();
        }
    }

    /** Forgets every job and cut shaft. */
    // test-seam: TowJobTest fills the shafts anew, and the server's records must go with them
    public void forget() {
        state.orThrow().jobs.clear();
        state.orThrow().cut.clear();
        setDirty();
    }

    public void put(Job job) {
        if (!job.equals(state.orThrow().jobs.put(job.charter(), job))) {
            setDirty();
        }
    }
}
