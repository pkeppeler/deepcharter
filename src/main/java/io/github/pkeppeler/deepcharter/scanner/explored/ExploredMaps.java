package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.storage.LevelResource;
import org.jspecify.annotations.Nullable;

/**
 * The explored maps of the players online (#2264, ADR 0219), by player and not by entity, so a death, another pod or
 * another level changes nothing. A map is read when its player joins and written when it has changed: with the world's
 * own save, when they leave and when the server stops. All reading and writing is on one thread of its own in order, so
 * a player who rejoins at once reads what was just written, and the server thread never waits but at the stop.
 */
public final class ExploredMaps {
    private static final int STOP_WAIT_SECONDS = 60;

    /** The maps of the running server; null when none runs. */
    private static @Nullable ExploredMaps current;

    private final Path folder;
    private final HolderGetter<Block> blocks;
    private final ExecutorService disk = Executors.newSingleThreadExecutor(work -> {
        Thread thread = new Thread(work, "Deep Charter explored maps");
        thread.setDaemon(true);
        return thread;
    });
    private final Map<UUID, Held> held = new HashMap<>();

    /** A player's map once it is read; {@code saveFailed} asks for another try at the next save. */
    private record Held(
            ExploredFile file,
            CompletableFuture<Optional<ExploredMap>> map,
            AtomicBoolean saveFailed,
            ExploredSender sender) {
        Optional<ExploredMap> ready() {
            return map.getNow(Optional.empty());
        }
    }

    private ExploredMaps(MinecraftServer server) {
        this.folder = server.getWorldPath(LevelResource.ROOT).resolve("deepcharter/explored");
        this.blocks = server.registryAccess().lookupOrThrow(Registries.BLOCK);
    }

    static void init() {
        ServerLifecycleEvents.SERVER_STARTING.register(server -> current = null);
        ServerPlayConnectionEvents.JOIN.register(
                (handler, sender, server) -> of(server).join(handler.getPlayer().getUUID()));
        ServerPlayConnectionEvents.DISCONNECT.register(
                (handler, server) -> of(server).leave(handler.getPlayer().getUUID()));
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

    /** Sends the player's client what it lacks, while its view is open. */
    static void send(ServerPlayer player) {
        Held map = of(player.level().getServer()).held.get(player.getUUID());
        if (map != null) {
            map.ready().ifPresent(ready -> map.sender().tick(player, ready));
        }
    }

    /** The player opened or closed their view, whose middle is {@code at}. */
    static void view(ServerPlayer player, ExploredViewPayload view) {
        Held map = of(player.level().getServer()).held.get(player.getUUID());
        if (map != null) {
            map.sender().view(view);
        }
    }

    private void join(UUID id) {
        ExploredFile file = new ExploredFile(folder.resolve(id + ".dat"));
        CompletableFuture<Optional<ExploredMap>> read = CompletableFuture.supplyAsync(() -> read(id, file), disk);
        held.put(id, new Held(file, read, new AtomicBoolean(), new ExploredSender()));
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

    private void leave(UUID id) {
        Held map = held.remove(id);
        if (map != null) {
            save(id, map);
        }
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
