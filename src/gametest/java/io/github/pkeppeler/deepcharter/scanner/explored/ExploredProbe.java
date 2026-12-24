package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

/** An explored map with no player and no running clock, for the tests in other packages. */
public final class ExploredProbe {
    private final ServerLevel level;
    private final ExploredMap map;
    private ExploredSender sender = new ExploredSender();

    private ExploredProbe(ServerLevel level, ExploredMap map) {
        this.level = level;
        this.map = map;
    }

    public static ExploredProbe holding(ServerLevel level, int maxBytes) {
        return new ExploredProbe(level, new ExploredMap(new ReadingTable(), maxBytes));
    }

    public static ExploredProbe empty(ServerLevel level) {
        return holding(level, ExploredMap.MAX_BYTES);
    }

    /** Puts {@code dug} in the map of {@code player}, who is in play, as space they have been in. */
    public static void dug(ServerPlayer player, Iterable<BlockPos> dug) {
        ExploredMap map = ExploredMaps.readable(player.level().getServer(), player.getUUID())
                .orElseThrow();
        for (BlockPos pos : dug) {
            map.remember(
                    player.level().dimension(),
                    pos,
                    Reading.VISITED,
                    player.level().getGameTime());
        }
    }

    /** Lava as a scanner that tells it apart shows it. */
    public static Reading lava() {
        return Reading.LAVA;
    }

    /** Puts {@code blocks} in the map of {@code player}, who is in play, as {@code reading}. */
    public static void shown(ServerPlayer player, Iterable<BlockPos> blocks, Reading reading) {
        ExploredMap map = ExploredMaps.readable(player.level().getServer(), player.getUUID())
                .orElseThrow();
        for (BlockPos pos : blocks) {
            map.remember(
                    player.level().dimension(), pos, reading, player.level().getGameTime());
        }
    }

    /** Reads the map saved at {@code file}. */
    public static ExploredProbe read(ServerLevel level, Path file) throws IOException {
        return new ExploredProbe(
                level, new ExploredFile(file).read(level.registryAccess().lookupOrThrow(Registries.BLOCK)));
    }

    /** Writes what changed since the last call to {@code file}, which held the rest. */
    public void write(Path file) throws IOException {
        ExploredFile saved = new ExploredFile(file);
        saved.read(level.registryAccess().lookupOrThrow(Registries.BLOCK));
        saved.write(map.takeChanges());
    }

    public void remember(ScanSlice slice, Set<BlockPos> echoes, long gameTime) {
        map.remember(new LoadedChunks(level), slice, echoes, false, _ -> false, gameTime);
    }

    /** Looks round from {@code player}'s eyes for {@code ticks} ticks. */
    public void look(ServerPlayer player, int ticks) {
        ExploredSight sight = new ExploredSight();
        for (int tick = 0; tick < ticks; tick++) {
            sight.look(map, player, tick);
        }
    }

    public void stoodIn(BlockPos pos, long gameTime) {
        map.remember(level.dimension(), pos, Reading.VISITED, gameTime);
    }

    public void sawRock(BlockPos pos, long gameTime) {
        map.remember(
                level.dimension(), pos, new Reading(Reading.Kind.ROCK, Blocks.STONE.defaultBlockState()), gameTime);
    }

    /** Ticks the map until every cube is packed, as a player who has gone elsewhere leaves it. */
    public void packAll(long gameTime) {
        for (int i = 0; i < map.sections() + 1; i++) {
            map.tick(gameTime);
        }
    }

    /** This tick's payload to the client of a player at {@code at} in {@code in}, whose view is open. */
    public Optional<ExploredCubesPayload> send(ResourceKey<Level> in, BlockPos at) {
        return sender.next(in, at, map);
    }

    /** A new login: the client has forgotten what it was sent. */
    public void relog() {
        sender = new ExploredSender();
    }

    public Optional<Reading> at(BlockPos pos) {
        return map.at(level.dimension(), pos);
    }

    public int sections() {
        return map.sections();
    }

    public long packedBytes() {
        return map.packedBytes();
    }

    public static byte[] packed(short[] cells) {
        return ExploredSection.pack(cells);
    }

    public static short[] repacked(short[] cells) {
        return ExploredSection.unpack(packed(cells));
    }
}
