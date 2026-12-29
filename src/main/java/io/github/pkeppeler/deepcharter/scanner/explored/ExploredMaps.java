package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/**
 * The explored maps of the players online (#2264, ADR 0219), by player and not by entity, so a death, another pod or
 * another level changes nothing. A map is read when its player joins and written when it has changed: with the world's
 * own save, when they leave and when the server stops. All reading and writing is on one thread of its own in order, so
 * a player who rejoins at once reads what was just written, and the server thread never waits but at the stop.
 *
 * <p>The map of a player who is offline is held too once a crewmate has opened a crew map ({@link CrewFeed}, #2290),
 * until that crewmate logs out or one of the two leaves the charter.
 */
public final class ExploredMaps {
    private static final int STOP_WAIT_SECONDS = 60;

    private static final String FILE_END = ".dat";
    /** What a player's file is named by, and the one before it that a save keeps until it is done. */
    private static final Pattern FILE_NAME =
            Pattern.compile("([0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})\\.dat(?:_old)?");

    /** How often where the crew is is looked at for a player who is shown it. */
    private static final int PLACES_TICKS = 10;

    /** The maps of the running server; null when none runs. */
    private static @Nullable ExploredMaps current;

    private final Path folder;
    private final HolderGetter<Block> blocks;
    private final ExecutorService disk = thread("Deep Charter explored maps");

    /** Lays the maps of a crew over each other. */
    private final ExecutorService merger = thread("Deep Charter crew maps");

    private final Map<UUID, Held> held = new HashMap<>();

    /** The viewers online. */
    private final Map<UUID, Viewer> viewers = new HashMap<>();

    /** A player's map once it is read; {@code saveFailed} asks for another try at the next save. */
    private record Held(ExploredFile file, CompletableFuture<Optional<ExploredMap>> map, AtomicBoolean saveFailed) {
        Optional<ExploredMap> ready() {
            return map.getNow(Optional.empty());
        }
    }

    /** What the client of a player online has been sent, made anew at each login. */
    private static final class Viewer {
        private final ExploredSender sender = new ExploredSender();
        private final CrewFeed crew;

        /** The charter whose crew the client was shown last. */
        private Optional<CharterId> charter = Optional.empty();

        /** Where the crew was when last sent; empty when the client is to be told whatever it is. */
        private Optional<List<CrewPlacesPayload.Place>> places = Optional.empty();

        Viewer(Executor merger) {
            this.crew = new CrewFeed(merger);
        }
    }

    private static ExecutorService thread(String name) {
        return Executors.newSingleThreadExecutor(work -> {
            Thread thread = new Thread(work, name);
            thread.setDaemon(true);
            return thread;
        });
    }

    private ExploredMaps(MinecraftServer server) {
        this.folder = server.getWorldPath(LevelResource.ROOT).resolve("deepcharter/explored");
        // registry-lookup: a saved map names its blocks; one that is not found is shown as stone
        this.blocks = server.registryAccess().lookupOrThrow(Registries.BLOCK);
    }

    static void init() {
        ServerLifecycleEvents.SERVER_STARTING.register(server -> current = null);
        ServerPlayConnectionEvents.JOIN.register(
                (handler, sender, server) -> of(server).join(handler.getPlayer().getUUID()));
        ServerPlayerEvents.LEAVE.register(
                player -> of(player.level().getServer()).leave(player.getUUID()));
        ServerLifecycleEvents.BEFORE_SAVE.register(
                (server, flush, force) -> of(server).saveAll());
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            of(server).stop();
            current = null;
        });
    }

    private static ExploredMaps of(MinecraftServer server) {
        ExploredMaps maps = current;
        if (maps == null) {
            maps = new ExploredMaps(server);
            current = maps;
        }
        return maps;
    }

    /**
     * The map of the online player {@code id}, or empty while it is being read and when its file cannot be read: the
     * caller then remembers nothing, and an unreadable file is never written over. Server thread.
     */
    public static Optional<ExploredMap> readable(MinecraftServer server, UUID id) {
        Held map = of(server).held.get(id);
        return map == null ? Optional.empty() : map.ready();
    }

    /**
     * What one player has explored of some rows of a level, by its cubes.
     *
     * @param seen the cubes they have seen anything of
     * @param been those of them that they or their pod have been in, or dug in
     * @param at   the very blocks, as {@link BlockPos#asLong}: a million of them in a large map, so a set of longs that
     *             boxes none, handed over as it is
     */
    public record Trail(Set<Long> seen, Set<Long> been, Set<Long> at) {
        /** Of one who has no map, or one that cannot be read, which says nothing. */
        static final Trail NONE = new Trail(Set.of(), Set.of(), Set.of());

        public Trail {
            seen = Set.copyOf(seen);
            been = Set.copyOf(been);
        }
    }

    /** Everybody who has a map saved in this world, told once the folder is read. */
    public static CompletableFuture<Set<UUID>> everybody(MinecraftServer server) {
        ExploredMaps maps = of(server);
        return CompletableFuture.supplyAsync(maps::saved, maps.disk).exceptionally(e -> {
            DeepCharter.LOGGER.error("The explored maps in {} could not be listed", maps.folder, e);
            return Set.of();
        });
    }

    private Set<UUID> saved() {
        Set<UUID> ids = new HashSet<>();
        if (Files.isDirectory(folder)) {
            try (Stream<Path> files = Files.list(folder)) {
                // One whose last save was cut short has the file before it alone.
                files.map(file -> FILE_NAME.matcher(file.getFileName().toString()))
                        .filter(Matcher::matches)
                        .forEach(name -> ids.add(UUID.fromString(name.group(1))));
            } catch (IOException e) {
                DeepCharter.LOGGER.error("The explored maps in {} could not be listed", folder, e);
            }
        }
        return ids;
    }

    /** The trail of {@code id} in the rows {@code low} to {@code high} of {@code level}, as their file has it. */
    public static CompletableFuture<Trail> trail(ServerLevel level, UUID id, int low, int high) {
        ExploredMaps maps = of(level.getServer());
        ResourceKey<Level> dimension = level.dimension();
        return CompletableFuture.supplyAsync(
                        () -> maps.read(id, new ExploredFile(maps.folder.resolve(id + FILE_END)))
                                .map(map -> trail(map, dimension, low, high))
                                .orElse(Trail.NONE),
                        maps.disk)
                .exceptionally(e -> {
                    DeepCharter.LOGGER.error("The explored map of {} could not be looked through", id, e);
                    return Trail.NONE;
                });
    }

    private static Trail trail(ExploredMap map, ResourceKey<Level> level, int low, int high) {
        Set<Long> seen = new HashSet<>();
        Set<Long> been = new HashSet<>();
        for (long section : map.cubes(level)) {
            int y = SectionPos.y(section);
            if (y >= SectionPos.blockToSectionCoord(low) && y <= SectionPos.blockToSectionCoord(high)) {
                seen.add(section);
                if (map.hasBeenIn(level, section)) {
                    been.add(section);
                }
            }
        }
        return new Trail(seen, been, map.visited(level, low, high, null));
    }

    /** Whether a player in play has seen any of {@code sections} of {@code level}. */
    public static boolean anyoneSees(ServerLevel level, Set<Long> sections) {
        return anyMap(level, map -> sections.stream().anyMatch(at -> map.knows(level.dimension(), at)));
    }

    /** Whether a player in play has been in any of {@code sections} of {@code level}. */
    public static boolean anyoneHasBeenIn(ServerLevel level, Set<Long> sections) {
        return anyMap(level, map -> sections.stream().anyMatch(at -> map.hasBeenIn(level.dimension(), at)));
    }

    /** Whether a player in play has been in, or dug, any of {@code at} of {@code level}. */
    public static boolean anyoneHasBeenAt(ServerLevel level, Set<Long> at) {
        Set<Long> cubes = new HashSet<>();
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        for (long pos : at) {
            cubes.add(SectionPos.blockToSection(pos));
            low = Math.min(low, BlockPos.getY(pos));
            high = Math.max(high, BlockPos.getY(pos));
        }
        int from = low;
        int to = high;
        return anyMap(
                level,
                map -> map.visited(level.dimension(), from, to, cubes)
                        .longStream()
                        .anyMatch(at::contains));
    }

    /** Whether a player in play has been anywhere in {@code box} of {@code level}, or dug there. */
    public static boolean anyoneHasBeenWithin(ServerLevel level, BoundingBox box) {
        Set<Long> cubes = cubes(AABB.of(box));
        return anyMap(
                level,
                map -> map.visited(level.dimension(), box.minY(), box.maxY(), cubes)
                        .longStream()
                        .anyMatch(at -> box.isInside(BlockPos.getX(at), BlockPos.getY(at), BlockPos.getZ(at))));
    }

    /** Whether the map of a player in play is still being read: what they have explored is not known yet. */
    public static boolean isReading(MinecraftServer server) {
        return of(server).held.values().stream().anyMatch(held -> !held.map().isDone());
    }

    private static boolean anyMap(ServerLevel level, Predicate<ExploredMap> asks) {
        return of(level.getServer()).held.values().stream()
                .flatMap(held -> held.ready().stream())
                .anyMatch(asks);
    }

    /** The cubes that {@code volume} touches. */
    public static Set<Long> cubes(AABB volume) {
        return SectionPos.betweenClosedStream(
                        SectionPos.blockToSectionCoord(volume.minX),
                        SectionPos.blockToSectionCoord(volume.minY),
                        SectionPos.blockToSectionCoord(volume.minZ),
                        SectionPos.blockToSectionCoord(volume.maxX),
                        SectionPos.blockToSectionCoord(volume.maxY),
                        SectionPos.blockToSectionCoord(volume.maxZ))
                .map(SectionPos::asLong)
                .collect(Collectors.toUnmodifiableSet());
    }

    /** Sends the player's client what it lacks, while its view is open. */
    static void send(ServerPlayer player) {
        ExploredMaps maps = of(player.level().getServer());
        Viewer viewer = maps.viewers.get(player.getUUID());
        if (viewer != null) {
            readable(player.level().getServer(), player.getUUID()).ifPresent(own -> {
                viewer.sender.tick(player, own);
                maps.sendCrew(player, viewer, own);
            });
        }
    }

    /** Sends the player's client what the rest of their charter explored and where they are, while it shows that. */
    private void sendCrew(ServerPlayer player, Viewer viewer, ExploredMap own) {
        boolean shows = viewer.sender.isOpen()
                && player.getVehicle() instanceof PodEntity pod
                && MapFeatures.of(pod).crew();
        if ((!shows && !viewer.crew.hasAny() && !viewer.crew.isTakingBack())
                || !ServerPlayNetworking.canSend(player, CrewCubesPayload.TYPE)
                || !ServerPlayNetworking.canSend(player, CrewPlacesPayload.TYPE)) {
            return;
        }
        MinecraftServer server = player.level().getServer();
        Optional<Charter> charter = Charters.readableCharterOf(server, player.getUUID());
        Set<UUID> mates = charter.map(of -> crewmates(of, player.getUUID())).orElse(Set.of());
        Optional<CharterId> now = charter.map(Charter::id);
        if (viewer.crew.hasOthersThan(mates)) {
            // Who left the charter takes their map with them at once, whatever the player is doing.
            Set<UUID> gone = viewer.crew.keepOnly(mates);
            release();
            if (!now.equals(viewer.charter) && !gone.isEmpty()) {
                player.sendSystemMessage(Component.translatable("message.deepcharter.crew_map.crew_gone"));
            } else {
                gone.forEach(mate -> player.sendSystemMessage(Component.translatable(
                        "message.deepcharter.crew_map.mate_gone", Charters.displayName(server, mate))));
            }
        }
        viewer.charter = now;
        if (!shows) {
            viewer.crew.takeBack(own).ifPresent(payload -> ServerPlayNetworking.send(player, payload));
            return;
        }
        if (viewer.places.isEmpty() || server.getTickCount() % PLACES_TICKS == 0) {
            List<CrewPlacesPayload.Place> places = places(server, mates);
            if (!viewer.places.equals(Optional.of(places))) {
                viewer.places = Optional.of(places);
                ServerPlayNetworking.send(player, new CrewPlacesPayload(places));
            }
        }
        // The player's own map first: it is what they opened, and the two together would double the traffic.
        if (viewer.sender.isFilled()) {
            Map<UUID, CompletableFuture<Optional<ExploredMap>>> maps = new HashMap<>();
            mates.forEach(mate -> maps.put(mate, hold(mate).map()));
            viewer.crew
                    .next(player.level().dimension(), player.blockPosition(), own, maps)
                    .ifPresent(payload -> ServerPlayNetworking.send(player, payload));
        }
    }

    /** The others on the roster of the player's {@code charter}. */
    private static Set<UUID> crewmates(Charter charter, UUID player) {
        return charter.roster().stream().filter(mate -> !mate.equals(player)).collect(Collectors.toUnmodifiableSet());
    }

    private static List<CrewPlacesPayload.Place> places(MinecraftServer server, Set<UUID> mates) {
        return server.getPlayerList().getPlayers().stream()
                .filter(mate -> mates.contains(mate.getUUID()) && ExploredRecorder.counts(mate))
                .map(mate -> new CrewPlacesPayload.Place(
                        mate.getGameProfile().name(),
                        mate.getBlockX(),
                        Depth.of(mate.level(), mate.getBlockY()),
                        mate.getBlockZ()))
                .toList();
    }

    /** The player opened or closed their view. */
    static void view(ServerPlayer player, ExploredViewPayload view) {
        Viewer viewer = of(player.level().getServer()).viewers.get(player.getUUID());
        if (viewer != null) {
            viewer.sender.view(view);
            // The client forgot where they were when it closed the view.
            viewer.places = Optional.empty();
        }
    }

    private void join(UUID id) {
        viewers.put(id, new Viewer(merger));
        // Held for a crewmate, but its file could not be read then: it is tried again, as at every login.
        held.computeIfPresent(
                id, (any, map) -> map.map().isDone() && map.ready().isEmpty() ? null : map);
        hold(id);
    }

    /** The player's map, read now unless it is held already: a crewmate may be shown it while they are offline. */
    private Held hold(UUID id) {
        return held.computeIfAbsent(id, any -> {
            ExploredFile file = new ExploredFile(folder.resolve(id + FILE_END));
            return new Held(file, CompletableFuture.supplyAsync(() -> read(id, file), disk), new AtomicBoolean());
        });
    }

    private Optional<ExploredMap> read(UUID id, ExploredFile file) {
        try {
            return Optional.of(file.read(blocks));
        } catch (IOException e) {
            DeepCharter.LOGGER.error(
                    "The explored map of {} cannot be read: it is kept, and nothing new is remembered", id, e);
            return Optional.empty();
        }
    }

    /**
     * As {@link #trail}, but empty for a map that cannot be read, which may know anything, and with the very blocks of
     * the rows {@code from} to {@code to} alone.
     */
    public static CompletableFuture<Optional<Trail>> knownTrail(
            ServerLevel level, UUID id, int low, int high, int from, int to) {
        ExploredMaps maps = of(level.getServer());
        ResourceKey<Level> dimension = level.dimension();
        return CompletableFuture.supplyAsync(
                        () -> maps.read(id, new ExploredFile(maps.folder.resolve(id + FILE_END)))
                                .map(map -> {
                                    Trail whole = trail(map, dimension, low, high);
                                    return new Trail(
                                            whole.seen(), whole.been(), map.visited(dimension, from, to, null));
                                }),
                        maps.disk)
                .exceptionally(e -> {
                    DeepCharter.LOGGER.error("The explored map of {} could not be looked through", id, e);
                    return Optional.empty();
                });
    }

    private void leave(UUID id) {
        Viewer viewer = viewers.remove(id);
        if (viewer != null) {
            viewer.crew.stop();
        }
        Held map = held.get(id);
        if (map != null) {
            save(id, map);
        }
        release();
    }

    /** Lets go of the maps of players who are offline and whom nobody online is shown. */
    private void release() {
        Set<UUID> kept = new HashSet<>(viewers.keySet());
        viewers.values().forEach(viewer -> kept.addAll(viewer.crew.wanted()));
        held.keySet().retainAll(kept);
    }

    private void saveAll() {
        held.forEach(this::save);
    }

    private void save(UUID id, Held of) {
        of.ready()
                .filter(map -> of.saveFailed().getAndSet(false) || map.changed())
                .ifPresent(map -> {
                    ExploredMap.Changes changes = map.takeChanges();
                    disk.execute(() -> {
                        try {
                            of.file().write(changes);
                        } catch (IOException | RuntimeException e) {
                            of.saveFailed().set(true);
                            DeepCharter.LOGGER.error("The explored map of {} was not saved", id, e);
                        }
                    });
                });
    }

    private void stop() {
        saveAll();
        merger.shutdownNow();
        disk.shutdown();
        try {
            if (!disk.awaitTermination(STOP_WAIT_SECONDS, TimeUnit.SECONDS)) {
                DeepCharter.LOGGER.error("The explored maps were not all saved in {} s", STOP_WAIT_SECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
