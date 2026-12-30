package io.github.pkeppeler.deepcharter.handbook.placed;

import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredMaps;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/**
 * What everybody who ever played in the world has explored of the layers the placed Notes are in (#2760). Those in play
 * are asked block by block; the maps of the rest are read off the server thread, and again after whoever it is has
 * played, and known by their cubes, but for the very blocks they have been in below MOLE-0117. Server thread only.
 */
final class Explorers {
    /** Maps read at a time: who logs in has theirs read by the same thread. */
    private static final int AT_A_TIME = 16;

    private final ServerLevel level;
    private @Nullable CompletableFuture<Set<UUID>> everybody;
    /** Whose saved maps are still to be read. */
    private final Set<UUID> unread = new LinkedHashSet<>();

    /** The maps that are being read now. */
    private final Map<UUID, CompletableFuture<Optional<ExploredMaps.Trail>>> reading = new LinkedHashMap<>();

    private final Set<UUID> unreadable = new HashSet<>();
    /** What each of them knew. They are asked one by one: put into one set, a large map would hold up the tick. */
    private final Map<UUID, ExploredMaps.Trail> trails = new HashMap<>();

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
        if (!everybody.isDone()
                || !reading.values().stream().allMatch(CompletableFuture::isDone)
                || ExploredMaps.isReading(server)) {
            return false;
        }
        unread.addAll(everybody.join());
        everybody = CompletableFuture.completedFuture(Set.of());
        reading.forEach((id, read) -> read.join()
                .ifPresentOrElse(
                        trail -> {
                            if (!trail.seen().isEmpty()) {
                                trails.put(id, trail);
                            }
                        },
                        () -> unreadable.add(id)));
        reading.clear();
        Set<UUID> now = server.getPlayerList().getPlayers().stream()
                .map(ServerPlayer::getUUID)
                .collect(Collectors.toSet());
        // Whoever is in play is asked for what they know now, and stays to be read once they have left.
        List<UUID> next =
                unread.stream().filter(id -> !now.contains(id)).limit(AT_A_TIME).toList();
        Band top = band(PlacedNote.MEMO.layer());
        Band deep = band(PlacedNote.MOLE.layer());
        Band bottom = band(PlacedNote.PRINTOUT.layer());
        for (UUID id : next) {
            unread.remove(id);
            reading.put(
                    id,
                    ExploredMaps.knownTrail(
                            level,
                            id,
                            bottom.minY(),
                            top.maxY(),
                            deep.minY(),
                            PlacedNote.MOLE.rows(deep).high()));
        }
        return next.isEmpty();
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
        long cube = SectionPos.asLong(at);
        return trails.values().stream().anyMatch(trail -> trail.seen().contains(cube))
                || server.getPlayerList().getPlayers().stream()
                        .flatMap(player -> ExploredMaps.readable(server, player.getUUID()).stream())
                        .anyMatch(map -> map.at(level.dimension(), at).isPresent());
    }

    /** Whether anybody has been within {@code blocks} of {@code at}, or dug there. */
    boolean haveBeenNear(BlockPos at, int blocks) {
        int rows = blocks / 2;
        Set<Long> cubes = ExploredMaps.cubes(new AABB(at).inflate(blocks));
        return trails.values().stream().anyMatch(trail -> cubes.stream().anyMatch(trail.been()::contains))
                || ExploredMaps.anyoneHasBeenWithin(
                        level,
                        BoundingBox.fromCorners(at.offset(-blocks, -rows, -blocks), at.offset(blocks, rows, blocks)));
    }

    /** Whether anybody has been in, or dug, a cell of {@code box}, all of it under MOLE-0117. */
    boolean haveBeenIn(BoundingBox box) {
        return trails.values().stream().anyMatch(trail -> isAnyIn(trail.at(), box))
                || ExploredMaps.anyoneHasBeenWithin(level, box);
    }

    /** Goes through the fewer of the two: a trail may be a million cells, and {@code box} is over a thousand. */
    private static boolean isAnyIn(Set<Long> cells, BoundingBox box) {
        return cells.size() < box.getXSpan() * box.getYSpan() * box.getZSpan()
                ? cells.stream().anyMatch(at -> box.isInside(BlockPos.of(at)))
                : BlockPos.betweenClosedStream(box).anyMatch(at -> cells.contains(at.asLong()));
    }
}
