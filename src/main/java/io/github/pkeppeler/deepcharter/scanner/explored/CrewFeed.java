package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.DeepCharter;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Sends one client what the rest of its player's charter has explored, while the view is open (#2290, ADR 0237): the
 * nearest cubes first, and again when a crewmate's map changes. It watches their maps, so it looks at nothing that has
 * not changed, and it lays them over each other on another thread, one batch at a time. Server thread, but for the
 * merge itself.
 */
final class CrewFeed {
    /** The most packed bytes of the crew's maps read for one payload; what is sent is seldom more. */
    private static final int READ_BYTES = 32 * 1024;

    /**
     * The most unpacked cubes copied for one, those round the players at work: about a microsecond and 8 KB each. They
     * are packed on the other thread. The widest scan crosses about this many.
     */
    private static final int COPIED = 128;

    /** Once the client has it all, what changes is gathered for this long, as a digging pod changes a cube each tick. */
    private static final int GATHER_TICKS = 20;

    private final Executor worker;
    private CrewMerge merge = new CrewMerge();
    private Optional<ResourceKey<Level>> level = Optional.empty();

    /** The maps that are shown, by whose they are. */
    private final Map<UUID, ExploredMap> watched = new HashMap<>();

    /** Whose maps are asked for: those shown, and any still being read. */
    private Set<UUID> wanted = Set.of();

    private final Consumer<ExploredMap.At> watcher = this::changed;

    /**
     * The cubes there were when the maps were laid open, the nearest first, and how many of them have been taken. The
     * client's map is whole once they are all sent, however much goes on changing. Put in order on the other thread:
     * four campaigns are over 100,000 cubes, more than one tick has time for.
     */
    private CompletableFuture<long[]> owed = CompletableFuture.completedFuture(new long[0]);

    private int taken;

    /** The cubes that have changed since. */
    private final LongLinkedOpenHashSet changed = new LongLinkedOpenHashSet();

    /** The batch on the other thread, and whether more was owed after it. */
    private Optional<Batch> batch = Optional.empty();

    private boolean afresh;
    private boolean toldFilled;
    private int wait;

    private record Batch(CompletableFuture<CrewMerge.Merged> merged, boolean more) {}

    CrewFeed(Executor worker) {
        this.worker = worker;
    }

    /** Whose maps this keeps in memory. */
    Set<UUID> wanted() {
        return wanted;
    }

    /** Whether the client may hold something of a player who is not among {@code crew}. */
    boolean holdsOther(Set<UUID> crew) {
        return !crew.containsAll(wanted);
    }

    /** Lets go of everything; the next payload tells the client to do the same. */
    void stop() {
        watched.values().forEach(map -> map.unwatch(watcher));
        watched.clear();
        wanted = Set.of();
        level = Optional.empty();
        changed.clear();
        batch = Optional.empty();
        owed = CompletableFuture.completedFuture(new long[0]);
        taken = 0;
    }

    private void changed(ExploredMap.At at) {
        if (level.equals(Optional.of(at.level()))) {
            changed.add(at.section());
        }
    }

    /**
     * This tick's payload for a player at {@code at} in {@code now}, whose own map is {@code own} and whose crewmates'
     * maps are {@code crew}, or empty when there is none.
     */
    Optional<CrewCubesPayload> next(
            ResourceKey<Level> now,
            BlockPos at,
            ExploredMap own,
            Map<UUID, CompletableFuture<Optional<ExploredMap>>> crew) {
        if (!level.equals(Optional.of(now)) || holdsOther(crew.keySet())) {
            stop();
            level = Optional.of(now);
            // The numbers start again, and a batch under way is of no use to anyone.
            merge = new CrewMerge();
            afresh = true;
            toldFilled = false;
            wait = 0;
        }
        wanted = Set.copyOf(crew.keySet());
        boolean allRead = lay(now, at, crew);
        if (batch.filter(under -> !under.merged().isDone()).isPresent()) {
            return Optional.empty();
        }
        Optional<CrewCubesPayload> answer = batch.flatMap(done -> payload(now, done, allRead));
        batch = Optional.empty();
        if (wait > 0) {
            wait--;
        } else if (isOwing() || !changed.isEmpty()) {
            List<CrewMerge.Cube> cubes = take(now, own);
            if (!cubes.isEmpty()) {
                CrewMerge into = merge;
                batch = Optional.of(
                        new Batch(CompletableFuture.supplyAsync(() -> into.merge(cubes), worker), isOwing()));
                wait = toldFilled ? GATHER_TICKS : 0;
            }
        } else if (answer.isEmpty() && allRead && !toldFilled) {
            // The first answer goes out with nothing in it too: until then the client shows its map as loading.
            return Optional.of(answer(now, new CrewMerge.Merged(List.of(), List.of()), false));
        }
        return answer;
    }

    /** Whether some of what there was when the maps were laid open is still to be taken. */
    private boolean isOwing() {
        return !owed.isDone() || taken < owed.join().length;
    }

    /** Watches each map that has been read since, and owes the client its cubes. Answers whether all have been. */
    private boolean lay(ResourceKey<Level> now, BlockPos at, Map<UUID, CompletableFuture<Optional<ExploredMap>>> crew) {
        List<long[]> laid = new ArrayList<>();
        boolean allRead = true;
        for (Map.Entry<UUID, CompletableFuture<Optional<ExploredMap>>> mate : crew.entrySet()) {
            allRead &= mate.getValue().isDone();
            if (!watched.containsKey(mate.getKey())) {
                // A file that cannot be read shares nothing, and was logged when it was tried.
                mate.getValue().getNow(Optional.empty()).ifPresent(map -> {
                    map.watch(watcher);
                    watched.put(mate.getKey(), map);
                    laid.add(map.cubes(now));
                });
            }
        }
        if (!laid.isEmpty()) {
            int from = taken;
            taken = 0;
            owed = owed.thenApplyAsync(
                    before -> {
                        laid.add(Arrays.copyOfRange(before, from, before.length));
                        return ExploredMap.nearestFirst(
                                laid.stream()
                                        .flatMapToLong(Arrays::stream)
                                        .distinct()
                                        .toArray(),
                                at);
                    },
                    worker);
        }
        return allRead;
    }

    /** The next cubes the client lacks, as they are now: as many as one batch takes. */
    private List<CrewMerge.Cube> take(ResourceKey<Level> now, ExploredMap own) {
        List<Reading> ownReadings = own.readingsFrom(1);
        Map<UUID, List<Reading>> readings = new HashMap<>();
        watched.forEach((id, map) -> readings.put(id, map.readingsFrom(1)));
        List<CrewMerge.Cube> cubes = new ArrayList<>();
        int bytes = 0;
        int copied = 0;
        long[] first = owed.getNow(new long[0]);
        while ((taken < first.length || !changed.isEmpty()) && bytes < READ_BYTES && copied < COPIED) {
            long section = taken < first.length ? first[taken++] : changed.removeFirstLong();
            List<CrewMerge.Source> crew = new ArrayList<>();
            for (Map.Entry<UUID, ExploredMap> mate : watched.entrySet()) {
                ExploredMap map = mate.getValue();
                Optional<ExploredSection.Snapshot> cube = map.snapshot(now, section);
                if (cube.isPresent()) {
                    crew.add(new CrewMerge.Source(readings.getOrDefault(mate.getKey(), List.of()), cube.get()));
                    copied += map.isOpen(now, section) ? 1 : 0;
                    bytes += map.isOpen(now, section) ? 0 : cube.get().packed().get().length;
                }
            }
            if (!crew.isEmpty()) {
                copied += own.isOpen(now, section) ? 1 : 0;
                cubes.add(new CrewMerge.Cube(
                        section,
                        own.snapshot(now, section).map(cube -> new CrewMerge.Source(ownReadings, cube)),
                        crew));
            }
        }
        return cubes;
    }

    private Optional<CrewCubesPayload> payload(ResourceKey<Level> now, Batch done, boolean allRead) {
        boolean more = done.more() || !allRead;
        try {
            CrewMerge.Merged merged = done.merged().join();
            return merged.cubes().isEmpty() && (more || toldFilled)
                    // What was gathered added nothing. Its numbers, if any, went with an earlier cube.
                    ? Optional.empty()
                    : Optional.of(answer(now, merged, more));
        } catch (CompletionException e) {
            DeepCharter.LOGGER.error("A piece of a crew's map is not sent", e);
            return Optional.empty();
        }
    }

    private CrewCubesPayload answer(ResourceKey<Level> now, CrewMerge.Merged merged, boolean more) {
        boolean first = afresh;
        afresh = false;
        toldFilled |= !more;
        return new CrewCubesPayload(now, first, merged.readings(), merged.cubes(), more);
    }
}
