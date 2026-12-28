package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.layer.ReadsLight;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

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

    /**
     * Scans all round {@code origin} as the best scanner does, in one go, and answers what it cost in the units of the
     * recorder's budget.
     */
    public int scanAllRound(BlockPos origin, Set<BlockPos> echoes, long gameTime) {
        BoxScan scan = new BoxScan(level.dimension(), origin, ComponentTrack.SCANNER.maxTier());
        return scan.goOn(map, new LoadedChunks(level), echoes, Integer.MAX_VALUE, gameTime);
    }

    /** Whether a scan of the pod {@code player} rode is on its way into their map. */
    public static boolean isScanning(ServerPlayer player) {
        return ExploredRecorder.isScanning(player);
    }

    /** Whether that scan is one all round the pod, not of sheets. */
    public static boolean isScanningAllRound(ServerPlayer player) {
        return isScanning(player)
                && field(last(player), "scan") instanceof Optional<?> scan
                && scan.orElse(null) instanceof BoxScan;
    }

    /** Which turn of all the scans all round was the last that {@code player}'s had, 0 before the first. */
    public static long boxTurn(ServerPlayer player) {
        return isScanning(player) ? (Long) field(last(player), "boxTurn") : 0;
    }

    /** What the recorder keeps of {@code player}, which only a test asks for: hence by reflection. */
    private static Object last(ServerPlayer player) {
        try {
            Field all = ExploredRecorder.class.getDeclaredField("LAST");
            all.setAccessible(true);
            return Objects.requireNonNull(((Map<?, ?>) all.get(null)).get(player), "a player who is scanning");
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("could not read the recorder", failure);
        }
    }

    private static Object field(Object of, String name) {
        try {
            Field field = of.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(of);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("could not read " + name, failure);
        }
    }

    /** The cells of sheets that every player's scan read in the last tick. */
    public static int sheetCells() {
        return ExploredRecorder.work().cells();
    }

    /** What every scan all round cost in the last tick, in the units of the recorder's budget. */
    public static int boxCost() {
        return ExploredRecorder.work().boxes();
    }

    /** Looks round from {@code player}'s eyes for {@code ticks} ticks. */
    @ReadsLight
    public void lookRound(ServerPlayer player, int ticks) {
        ExploredSight sight = new ExploredSight();
        for (int tick = 0; tick < ticks; tick++) {
            sight.look(map, player, tick);
        }
    }

    public void stoodIn(BlockPos pos, long gameTime) {
        map.remember(level.dimension(), pos, Reading.VISITED, gameTime);
    }

    public void saw(BlockPos pos, Reading reading, long gameTime) {
        map.remember(level.dimension(), pos, reading, gameTime);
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
