package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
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

    /** Columns of the clearing skipped each way: a noise column costs the server thread a few ms. */
    private static final int FLOOR_SAMPLE_STEP = 2;

    /** The shrine's floor in each level that was asked: the noise does not change while the server runs. */
    private static final Map<ResourceKey<Level>, Integer> SHRINE_FLOORS = new HashMap<>();

    private UnvisitedWrecks() {}

    static void init() {
        SiteChunks.init();
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> SHRINE_FLOORS.clear());
    }

    /**
     * The places within {@code range} blocks of {@code from} where a wreck will lie once its site's chunk is first
     * generated. A site whose chunk has been finished is left out, as its pod, if it still lies there, is the server's
     * to know; so is PROSPECTOR-0002's. A site whose chunk has not been read yet is left out too, until it has
     * ({@link SiteChunks}).
     */
    public static List<BlockPos> within(ServerLevel level, BlockPos from, int range) {
        List<BlockPos> wrecks = new ArrayList<>(prospectors(level, from, range));
        shrine(level, from, range).ifPresent(wrecks::add);
        return wrecks;
    }

    private static List<BlockPos> prospectors(ServerLevel level, BlockPos from, int range) {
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
        int floor = SHRINE_FLOORS.computeIfAbsent(level.dimension(), key -> floor(level, chunk, band.get()));
        BlockPos wreck = BadgerShrine.at(chunk, 0, floor, 0);
        return wreck.distSqr(from) <= (double) range * range ? Optional.of(wreck) : Optional.empty();
    }

    /**
     * {@code BadgerShrineFeature}'s floor rule over the noise columns of the clearing: the middle of the rows where
     * they first meet open air over rock. A test holds it to the floor the feature lays.
     */
    private static int floor(ServerLevel level, ChunkPos chunk, Band band) {
        Zones.Span quiet = Zones.span(band, BadgerShrine.ZONE);
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        RandomState random = level.getChunkSource().randomState();
        List<Integer> floors = new ArrayList<>();
        for (int u = -4; u < 4; u += FLOOR_SAMPLE_STEP) {
            for (int v = -4; v < 4; v += FLOOR_SAMPLE_STEP) {
                BlockPos at = BadgerShrine.at(chunk, u, 0, v);
                NoiseColumn column = generator.getBaseColumn(at.getX(), at.getZ(), level, random);
                for (int y = quiet.low() + 1; y <= Math.min(quiet.high(), quiet.low() + FLOOR_SEARCH); y++) {
                    if (column.getBlock(y).isAir() && !column.getBlock(y - 1).isAir()) {
                        floors.add(y);
                        break;
                    }
                }
            }
        }
        if (floors.isEmpty()) {
            return quiet.low() + FALLBACK_FLOOR;
        }
        floors.sort(Integer::compare);
        return floors.get(floors.size() / 2);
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
