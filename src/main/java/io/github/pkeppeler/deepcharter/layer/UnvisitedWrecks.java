package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/**
 * The Prospector wrecks of sites in ground nobody has generated (#2420). A site is drawn from the world's seed
 * ({@link StructureSite#in}), so its place is known without loading it.
 */
public final class UnvisitedWrecks {
    private UnvisitedWrecks() {}

    static void init() {
        SiteChunks.init();
    }

    /**
     * The places within {@code range} blocks of {@code from} where a wreck will lie once its site's chunk is first
     * generated. A site whose chunk has been finished is left out, as its pod, if it still lies there, is the server's
     * to know; so is PROSPECTOR-0002's. A site whose chunk has not been read yet is left out too, until it has
     * ({@link SiteChunks}).
     */
    public static List<BlockPos> within(ServerLevel level, BlockPos from, int range) {
        StructureKind kind = StructureKind.WRECK;
        Optional<BlockPos> conduit = Colony.plannedAnchor(level.getServer(), ColonyAnchor.CONDUIT);
        Optional<Band> band = LayerStructures.layerBands(level).stream()
                .filter(found -> found.layer() == kind.layer())
                .findFirst();
        if (conduit.isEmpty()
                || band.isEmpty()
                || from.getY() + range < band.get().minY()
                || from.getY() - range > band.get().maxY()) {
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
}
