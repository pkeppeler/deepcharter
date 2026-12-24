package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.DeepCharter;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.stream.Collectors;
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

    /** The most cubes in one: those of a mate who has left hold nothing to read, and would all go in. */
    private static final int CUBES = 512;

    /**
     * Once all is taken, what changes is gathered for this long, as a digging pod changes a cube each tick. Then it
     * goes out as fast as it can until there is no more, however many batches that is.
     */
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
     * Whose ground the client has been given of a level it no longer shows, or shows now; kept until they leave the crew,
     * so the player is told of it once whichever layer they look at then.
     */
    private final Set<UUID> given = new HashSet<>();

    /**
     * The cubes there were when the maps were laid open, the nearest first, and how many of them have been taken. The
     * client's map is whole once they are all sent, however much goes on changing. Put in order on the other thread:
     * four campaigns are over 100,000 cubes, more than one tick has time for.
     */
    private CompletableFuture<long[]> owed = CompletableFuture.completedFuture(new long[0]);

    private int taken;

    /** The cubes that have changed since. */
    private final LongLinkedOpenHashSet changed = new LongLinkedOpenHashSet();

    /** The cubes of those who left, which go before anything else. */
    private final LongLinkedOpenHashSet leavers = new LongLinkedOpenHashSet();

    /** The batch on the other thread. */
    private Optional<Batch> batch = Optional.empty();

    /** Whether every map that is asked for has been read. */
    private boolean allRead;

    private boolean afresh;
    private boolean toldFilled;
    private int wait;

    /**
     * @param more whether more of what there was at first is owed after it
     * @param takesBack whether cubes of somebody who left are in it
     */
    private record Batch(CompletableFuture<CrewMerge.Merged> merged, boolean more, boolean takesBack) {}

    CrewFeed(Executor worker) {
        this.worker = worker;
    }

    /** Whose maps this keeps in memory. */
    Set<UUID> wanted() {
        return wanted;
    }

    /** Whether any of the maps that are asked for, or whose ground the client was given, is not among {@code crew}. */
    boolean hasOthersThan(Set<UUID> crew) {
        return !crew.containsAll(wanted) || !crew.containsAll(given);
    }

    /** Whether the client may hold ground that a later leaver takes back. */
    boolean hasAny() {
        return !wanted.isEmpty() || !given.isEmpty();
    }

    /** Notes whose ground the level shown holds, before it is let go. */
    private void note() {
        level.ifPresent(shown -> watched.forEach((id, map) -> {
            if (map.cubes(shown).length > 0) {
                given.add(id);
            }
        }));
    }

    /** Whether the client is still to be told to forget ground of somebody who is crew no longer. */
    boolean isTakingBack() {
        return !leavers.isEmpty() || batch.filter(Batch::takesBack).isPresent();
    }

    /** Lets go of everything, as the client does when it disconnects or shows another level. */
    void stop() {
        note();
        watched.values().forEach(map -> map.unwatch(watcher));
        watched.clear();
        wanted = Set.of();
        level = Optional.empty();
        changed.clear();
        leavers.clear();
        batch = Optional.empty();
        owed = CompletableFuture.completedFuture(new long[0]);
        taken = 0;
    }

    /**
     * Drops the maps of all who are not among {@code crew}. Only their own cubes are laid anew, without them, so the
     * client forgets what nobody else knows and is not sent the rest again. Answers whose ground that was.
     */
    Set<UUID> keepOnly(Set<UUID> crew) {
        if (!hasOthersThan(crew)) {
            return new HashSet<>();
        }
        note();
        Set<UUID> gone = given.stream().filter(mate -> !crew.contains(mate)).collect(Collectors.toSet());
        given.retainAll(crew);
        wanted = wanted.stream().filter(crew::contains).collect(Collectors.toUnmodifiableSet());
        level.ifPresent(shown -> watched.entrySet().removeIf(mate -> {
            boolean left = !crew.contains(mate.getKey());
            if (left) {
                mate.getValue().unwatch(watcher);
                leavers.addAll(LongArrayList.wrap(mate.getValue().cubes(shown)));
            }
            return left;
        }));
        return gone;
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
        if (!level.equals(Optional.of(now))) {
            stop();
            level = Optional.of(now);
            // The numbers start again, and a batch under way is of no use to anyone.
            merge = new CrewMerge();
            afresh = true;
            toldFilled = false;
            wait = 0;
        }
        wanted = Set.copyOf(crew.keySet());
        lay(now, at, crew);
        return goOn(own, true);
    }

    /** As {@link #next} while the crew's ground is not shown: only what is to be taken back goes out. */
    Optional<CrewCubesPayload> takeBack(ExploredMap own) {
        return level.isPresent() ? goOn(own, false) : Optional.empty();
    }

    /** Answers with the batch that is done, if one is, and hands over the next. */
    private Optional<CrewCubesPayload> goOn(ExploredMap own, boolean showing) {
        ResourceKey<Level> shown = level.orElseThrow();
        if (batch.filter(under -> !under.merged().isDone()).isPresent()) {
            return Optional.empty();
        }
        Optional<CrewCubesPayload> answer = batch.flatMap(done -> payload(shown, done));
        batch = Optional.empty();
        wait = Math.max(0, wait - 1);
        if (!leavers.isEmpty() || (showing && (isOwing() || (wait == 0 && !changed.isEmpty())))) {
            boolean takesBack = !leavers.isEmpty();
            List<CrewMerge.Cube> cubes = take(shown, own, showing);
            CrewMerge into = merge;
            batch = Optional.of(
                    new Batch(CompletableFuture.supplyAsync(() -> into.merge(cubes), worker), isOwing(), takesBack));
            wait = isOwing() || !changed.isEmpty() ? 0 : GATHER_TICKS;
        } else if (showing && answer.isEmpty() && allRead && !toldFilled && !isOwing()) {
            // The first answer goes out with nothing in it too: until then the client shows its map as loading.
            return Optional.of(answer(shown, CrewMerge.Merged.NOTHING, false));
        }
        return answer;
    }

    /** Whether some of what there was when the maps were laid open is still to be taken. */
    private boolean isOwing() {
        return !owed.isDone() || taken < owed.join().length;
    }

    /** Watches each map that has been read since, and owes the client its cubes. */
    private void lay(ResourceKey<Level> now, BlockPos at, Map<UUID, CompletableFuture<Optional<ExploredMap>>> crew) {
        List<long[]> laid = new ArrayList<>();
        allRead = true;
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
    }

    /**
     * The next cubes the client lacks, as they are now: as many as one batch takes, those of who left first, and unless
     * it is {@code showing} the crew's ground no others. One that no mate knows any more is among them, with nothing.
     */
    private List<CrewMerge.Cube> take(ResourceKey<Level> now, ExploredMap own, boolean showing) {
        List<Reading> ownReadings = own.readingsFrom(1);
        Map<UUID, List<Reading>> readings = new HashMap<>();
        watched.forEach((id, map) -> readings.put(id, map.readingsFrom(1)));
        List<CrewMerge.Cube> cubes = new ArrayList<>();
        int bytes = 0;
        int copied = 0;
        long[] first = owed.getNow(new long[0]);
        while (cubes.size() < CUBES && bytes < READ_BYTES && copied < COPIED) {
            long section;
            if (!leavers.isEmpty()) {
                section = leavers.removeFirstLong();
            } else if (showing && taken < first.length) {
                section = first[taken++];
            } else if (showing && !changed.isEmpty()) {
                section = changed.removeFirstLong();
            } else {
                break;
            }
            List<CrewMerge.Source> crew = new ArrayList<>();
            for (Map.Entry<UUID, ExploredMap> mate : watched.entrySet()) {
                ExploredMap map = mate.getValue();
                Optional<ExploredSection.Snapshot> cube = map.snapshot(now, section);
                if (cube.isPresent()) {
                    crew.add(new CrewMerge.Source(readings.getOrDefault(mate.getKey(), List.of()), cube.get()));
                    if (map.isOpen(now, section)) {
                        copied++;
                    } else {
                        bytes += cube.get().packed().get().length;
                    }
                }
            }
            copied += !crew.isEmpty() && own.isOpen(now, section) ? 1 : 0;
            cubes.add(new CrewMerge.Cube(
                    section,
                    crew.isEmpty()
                            ? Optional.empty()
                            : own.snapshot(now, section).map(cube -> new CrewMerge.Source(ownReadings, cube)),
                    crew));
        }
        return cubes;
    }

    private Optional<CrewCubesPayload> payload(ResourceKey<Level> now, Batch done) {
        boolean more = done.more() || !allRead;
        try {
            CrewMerge.Merged merged = done.merged().join();
            return merged.isNothing() && (more || toldFilled)
                    // What was gathered added nothing and took nothing back.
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
        return new CrewCubesPayload(now, first, merged.readings(), merged.cubes(), merged.gone(), more);
    }
}
