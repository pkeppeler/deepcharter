package io.github.pkeppeler.deepcharter.handbook.placed;

import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredMaps;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/**
 * What everybody who ever played in the world has explored of the layers the placed Notes are in (#2760). Those in play
 * are asked block by block; the maps of the rest are read once, one at a time and off the server thread, and known by
 * their cubes, but for the very blocks they have been in below MOLE-0117. Server thread only.
 */
final class Explorers {
    private final ServerLevel level;
    private @Nullable CompletableFuture<Set<UUID>> everybody;
    /** Whose saved maps are still to be read. */
    private final Set<UUID> unread = new LinkedHashSet<>();

    private @Nullable UUID readingOf;
    private @Nullable CompletableFuture<Optional<ExploredMaps.Trail>> reading;

    private final Set<UUID> unreadable = new HashSet<>();
    private final Set<Long> seen = new HashSet<>();
    private final Set<Long> been = new HashSet<>();
    private final Set<Long> under = new LongOpenHashSet();

    Explorers(ServerLevel level) {
        this.level = level;
    }

    /** {@code player} leaves: what they explored in this session is read from their file. */
    void left(UUID player) {
        unread.add(player);
    }

    /** Goes on with the reading; whether everybody's map has been read. */
    boolean isReady() {
        MinecraftServer server = level.getServer();
        if (everybody == null) {
            everybody = ExploredMaps.everybody(server);
        }
        if (!everybody.isDone() || (reading != null && !reading.isDone()) || ExploredMaps.isReading(server)) {
            return false;
        }
        unread.addAll(everybody.join());
        everybody = CompletableFuture.completedFuture(Set.of());
        if (reading != null && readingOf != null) {
            Optional<ExploredMaps.Trail> trail = reading.join();
            if (trail.isEmpty()) {
                unreadable.add(readingOf);
            } else {
                seen.addAll(trail.get().seen());
                been.addAll(trail.get().been());
                under.addAll(trail.get().at());
            }
            reading = null;
        }
        Set<UUID> now = server.getPlayerList().getPlayers().stream()
                .map(ServerPlayer::getUUID)
                .collect(Collectors.toSet());
        // Whoever is in play is asked for what they know now, and stays to be read once they have left.
        Optional<UUID> next = unread.stream().filter(id -> !now.contains(id)).findFirst();
        if (next.isEmpty()) {
            return true;
        }
        unread.remove(next.get());
        readingOf = next.get();
        Band top = band(PlacedNote.MEMO.layer());
        Band deep = band(PlacedNote.MOLE.layer());
        Band bottom = band(PlacedNote.PRINTOUT.layer());
        reading = ExploredMaps.knownTrail(
                level,
                next.get(),
                bottom.minY(),
                top.maxY(),
                deep.minY(),
                PlacedNote.MOLE.rows(deep).high());
        return false;
    }

    private Band band(int layer) {
        return LayerChain.campaignLayers(level).get(layer - 1);
    }

    /** Whether one of {@code members} has a map that cannot be read: nobody knows then what they know. */
    boolean isAnyUnreadable(Collection<UUID> members) {
        MinecraftServer server = level.getServer();
        return !Collections.disjoint(unreadable, members)
                || server.getPlayerList().getPlayers().stream()
                        .map(ServerPlayer::getUUID)
                        .anyMatch(id -> members.contains(id)
                                && ExploredMaps.readable(server, id).isEmpty());
    }

    /** Whether anybody has seen {@code at}, by eye or on a scanner, or been there. */
    boolean haveSeen(BlockPos at) {
        MinecraftServer server = level.getServer();
        return seen.contains(SectionPos.asLong(at))
                || server.getPlayerList().getPlayers().stream()
                        .flatMap(player -> ExploredMaps.readable(server, player.getUUID()).stream())
                        .anyMatch(map -> map.at(level.dimension(), at).isPresent());
    }

    /** Whether anybody has been within {@code blocks} of {@code at}, or dug there. */
    boolean haveBeenNear(BlockPos at, int blocks) {
        if (!Collections.disjoint(been, ExploredMaps.cubes(new AABB(at).inflate(blocks)))) {
            return true;
        }
        Set<Long> near = new HashSet<>();
        int rows = blocks / 2;
        for (BlockPos one :
                BlockPos.betweenClosed(at.offset(-blocks, -rows, -blocks), at.offset(blocks, rows, blocks))) {
            near.add(one.asLong());
        }
        return ExploredMaps.anyoneHasBeenAt(level, near);
    }

    /** Whether anybody has been in, or dug, one of {@code cells}, all of them under MOLE-0117. */
    boolean haveBeenIn(List<BlockPos> cells) {
        Set<Long> at = cells.stream().map(BlockPos::asLong).collect(Collectors.toSet());
        return at.stream().anyMatch(under::contains) || ExploredMaps.anyoneHasBeenAt(level, at);
    }
}
