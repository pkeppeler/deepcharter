package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * The wrecks of sites in ground nobody has generated (#2420): the Prospectors' ({@link StructureSite#in}) and the
 * Badger's ({@link BadgerShrine}). Each is placed from the world's seed, so none is loaded to find it. The Badger's
 * height is where its shrine's floor will fall by the generator's noise, which the features that run before the shrine
 * may move by a few rows.
 */
public final class UnvisitedWrecks {
    /** Rows over the Quiet's lowest that {@code BadgerShrineFeature} looks for the floor in, and its fallback. */
    private static final int FLOOR_SEARCH = 40;

    private static final int FALLBACK_FLOOR = 6;

    /** One server's shrine floors: the noise does not change while it runs. A sample that ends late writes into the old one. */
    private static final class Floors {
        final Map<ResourceKey<Level>, Integer> found = new HashMap<>();
        final Set<ResourceKey<Level>> sampling = new HashSet<>();
    }

    private static Floors floors = new Floors();

    private UnvisitedWrecks() {}

    static void init() {
        SiteChunks.init();
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> floors = new Floors());
    }

    /** Where a wreck will lie, and on which chassis. */
    public record Site(BlockPos at, Chassis chassis) {}

    /**
     * The places within {@code range} blocks of {@code from} where a wreck will lie once its site's chunk is first
     * generated. A site whose chunk has been finished is left out, as its pod, if it still lies there, is the server's
     * to know; so is PROSPECTOR-0002's. A site whose chunk has not been read yet is left out too, until it has
     * ({@link SiteChunks}).
     */
    public static List<Site> within(ServerLevel level, BlockPos from, int range) {
        List<Site> wrecks = new ArrayList<>(prospectors(level, from, range));
        shrine(level, from, range).ifPresent(at -> wrecks.add(new Site(at, Chassis.BADGER)));
        return wrecks;
    }

    private static List<Site> prospectors(ServerLevel level, BlockPos from, int range) {
        StructureKind kind = StructureKind.WRECK;
        Optional<BlockPos> conduit = Colony.plannedAnchor(level.getServer(), ColonyAnchor.CONDUIT);
        Optional<Band> band = bandWithin(level, kind.layer(), from, range);
        if (conduit.isEmpty() || band.isEmpty()) {
            return List.of();
        }
        int spacing = LayerTuning.DEFAULT.structureSpacing();
        Optional<StructureSite> famous = LayerStructures.prospector(level);
        List<Site> wrecks = new ArrayList<>();
        for (int cellX = Math.floorDiv(from.getX() - range, spacing);
                cellX <= Math.floorDiv(from.getX() + range, spacing);
                cellX++) {
            for (int cellZ = Math.floorDiv(from.getZ() - range, spacing);
                    cellZ <= Math.floorDiv(from.getZ() + range, spacing);
                    cellZ++) {
                StructureSite site = StructureSite.in(
                        level.getSeed(), kind, band.get().minY(), band.get().height(), cellX, cellZ, conduit.get());
                if (site.origin().distSqr(from) <= (double) range * range
                        && !famous.filter(site::equals).isPresent()
                        && SiteChunks.isFinished(level, ChunkPos.containing(site.origin()))
                                .equals(Optional.of(false))) {
                    wrecks.add(new Site(site.origin(), Chassis.PROSPECTOR));
                }
            }
        }
        return wrecks;
    }

    private static Optional<BlockPos> shrine(ServerLevel level, BlockPos from, int range) {
        Optional<Band> band = bandWithin(level, BadgerShrine.LAYER, from, range);
        if (band.isEmpty()) {
            return Optional.empty();
        }
        ChunkPos chunk = BadgerShrine.chunk(level.getSeed());
        // The distance on the map first: the floor is worth working out only for a shrine that can be in reach.
        BlockPos column = BadgerShrine.at(chunk, 0, from.getY(), 0);
        if (column.distSqr(from) > (double) range * range
                || !SiteChunks.isFinished(level, chunk).equals(Optional.of(false))) {
            return Optional.empty();
        }
        return shrineFloor(level, chunk, band.get())
                .map(floor -> BadgerShrine.at(chunk, 0, floor, 0))
                .filter(wreck -> wreck.distSqr(from) <= (double) range * range);
    }

    /** The floor of {@code level}'s shrine, sampled once off the server thread; empty until it is. */
    private static Optional<Integer> shrineFloor(ServerLevel level, ChunkPos chunk, Band band) {
        Floors now = floors;
        ResourceKey<Level> dimension = level.dimension();
        Integer known = now.found.get(dimension);
        if (known == null && now.sampling.add(dimension)) {
            ChunkGenerator generator = level.getChunkSource().getGenerator();
            RandomState random = level.getChunkSource().randomState();
            LevelHeightAccessor heights = LevelHeightAccessor.create(level.getMinY(), level.getHeight());
            var _ = CompletableFuture.supplyAsync(
                            () -> sampleFloor(generator, random, heights, chunk, band), Util.backgroundExecutor())
                    .whenCompleteAsync(
                            (floor, error) -> {
                                if (error != null) {
                                    DeepCharter.LOGGER.error("Could not sample the shrine's floor at {}", chunk, error);
                                    return;
                                }
                                now.found.put(dimension, floor);
                            },
                            level.getServer());
        }
        return Optional.ofNullable(known);
    }

    /**
     * {@code BadgerShrineFeature}'s floor rule over the noise columns of the clearing: the middle of the rows where
     * they first meet open air over rock. A test holds it to the floor the feature lays.
     */
    private static int sampleFloor(
            ChunkGenerator generator, RandomState random, LevelHeightAccessor heights, ChunkPos chunk, Band band) {
        Zones.Span quiet = Zones.span(band, BadgerShrine.ZONE);
        List<Integer> open = new ArrayList<>();
        for (int u = -4; u < 4; u++) {
            for (int v = -4; v < 4; v++) {
                BlockPos at = BadgerShrine.at(chunk, u, 0, v);
                NoiseColumn column = generator.getBaseColumn(at.getX(), at.getZ(), heights, random);
                for (int y = quiet.low() + 1; y <= Math.min(quiet.high(), quiet.low() + FLOOR_SEARCH); y++) {
                    if (column.getBlock(y).isAir() && !column.getBlock(y - 1).isAir()) {
                        open.add(y);
                        break;
                    }
                }
            }
        }
        if (open.isEmpty()) {
            return quiet.low() + FALLBACK_FLOOR;
        }
        open.sort(Integer::compare);
        return open.get(open.size() / 2);
    }

    /** The band of {@code layer} in {@code level}, if some of it lies within {@code range} rows of {@code from}. */
    private static Optional<Band> bandWithin(ServerLevel level, int layer, BlockPos from, int range) {
        return LayerStructures.layerBands(level).stream()
                .filter(band -> band.layer() == layer
                        && from.getY() + range >= band.minY()
                        && from.getY() - range <= band.maxY())
                .findFirst();
    }
}
