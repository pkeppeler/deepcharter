package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
 * Where wrecks lie in ground nobody has generated (#2420): the Prospectors' sites ({@link StructureSite#in}) and the
 * Badger's shrine ({@link BadgerShrine}). Each is placed from the world's seed, so none is loaded to find it. The
 * shrine's height is where its floor falls by the generator's noise, which the features that run before the shrine may
 * move by a few rows.
 */
public final class UnvisitedWrecks {
    /** Rows over the Quiet's lowest that {@code BadgerShrineFeature} looks for the floor in, and its fallback. */
    private static final int FLOOR_SEARCH = 40;

    private static final int FALLBACK_FLOOR = 6;

    /** One server's shrine floors, each pending until it is sampled. */
    private static Map<ResourceKey<Level>, CompletableFuture<Optional<Integer>>> floors = new HashMap<>();

    private UnvisitedWrecks() {}

    static void init() {
        SiteChunks.init();
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> floors = new HashMap<>());
    }

    /**
     * The places within {@code range} blocks of {@code from} where a Prospector will lie once its site's chunk is first
     * generated. A site whose chunk has been finished is left out, as its pod, if it still lies there, is the server's
     * to know; so is PROSPECTOR-0002's. A site whose chunk has not been read yet is left out too, until it has
     * ({@link SiteChunks}).
     */
    public static List<BlockPos> prospectors(ServerLevel level, BlockPos from, int range) {
        StructureKind kind = StructureKind.WRECK;
        Optional<BlockPos> conduit = Colony.plannedAnchor(level.getServer(), ColonyAnchor.CONDUIT);
        Optional<Band> band = bandWithin(level, kind.layer(), from, range);
        if (conduit.isEmpty() || band.isEmpty()) {
            return List.of();
        }
        int spacing = LayerTuning.DEFAULT.structureSpacing();
        Optional<StructureSite> famous = LayerStructures.prospector(level);
        List<BlockPos> wrecks = new ArrayList<>();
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
                    wrecks.add(site.origin());
                }
            }
        }
        return wrecks;
    }

    /**
     * The corner of blocks a Badger is centred on at the shrine of {@code level}, whether one lies there or not: its
     * column exact, its row a few off the floor. Empty until that is sampled, and for a level without the layer. Who
     * finds one there is {@code wreck/ShrineWreck}'s to say.
     */
    public static Optional<BlockPos> shrine(ServerLevel level) {
        ChunkPos chunk = BadgerShrine.chunk(level.getSeed());
        return LayerStructures.layerBands(level).stream()
                .filter(band -> band.layer() == BadgerShrine.LAYER)
                .findFirst()
                .flatMap(band -> shrineFloor(level, chunk, band))
                .map(floor -> BadgerShrine.at(chunk, 0, floor, 0));
    }

    /** The floor of {@code level}'s shrine, sampled once off the server thread; empty until it is. */
    private static Optional<Integer> shrineFloor(ServerLevel level, ChunkPos chunk, Band band) {
        CompletableFuture<Optional<Integer>> floor = floors.get(level.dimension());
        if (floor == null) {
            ChunkGenerator generator = level.getChunkSource().getGenerator();
            RandomState random = level.getChunkSource().randomState();
            LevelHeightAccessor heights = LevelHeightAccessor.create(level.getMinY(), level.getHeight());
            floors.put(
                    level.dimension(),
                    CompletableFuture.supplyAsync(
                                    () -> Optional.of(sampleFloor(generator, random, heights, chunk, band)),
                                    Util.backgroundExecutor())
                            .exceptionally(error -> {
                                DeepCharter.LOGGER.error("Could not sample the shrine's floor at {}", chunk, error);
                                // A few rows off is better than a shrine that no crew can find a Badger at.
                                return Optional.of(
                                        Zones.span(band, BadgerShrine.ZONE).low() + FALLBACK_FLOOR);
                            }));
            return Optional.empty();
        }
        return floor.getNow(Optional.empty());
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
