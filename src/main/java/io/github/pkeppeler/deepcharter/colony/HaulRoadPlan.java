package io.github.pkeppeler.deepcharter.colony;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * The layout file's {@code haul_road} (tools/colony/road.py writes it): what {@link ColonyBuilder} builds west of the
 * pad
 * in a new world. Every position is an offset from the pad's centre.
 *
 * @param road  the road's paving, laid past the pad as {@link ColonyRoad} says
 * @param areas the boxes of columns levelled to the pad's height, the land round them sloped to meet them; their Y is
 *              ignored
 */
public record HaulRoadPlan(
        ColonyRoad road, List<Box> areas, List<ColonyLayout.Piece> pieces, Box pit, Box vein, HaulRoad stops) {

    /** A box of blocks by two corners, both inside it. */
    public record Box(BlockPos from, BlockPos to) {
        private static final Codec<Box> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        BlockPos.CODEC.fieldOf("from").forGetter(Box::from),
                        BlockPos.CODEC.fieldOf("to").forGetter(Box::to))
                .apply(instance, Box::new));

        /** The box in the world, its offsets counted from {@code centre}. */
        BoundingBox at(BlockPos centre) {
            return BoundingBox.fromCorners(centre.offset(from), centre.offset(to));
        }
    }

    /** The stops as the file writes them: offsets, and no pit or vein box, which the file gives apart. */
    private record Stops(
            HaulRoad.Spot roadHead,
            List<HaulRoad.Spot> spawnSpots,
            HaulRoad.Spot terminal,
            HaulRoad.Spot hauler,
            List<HaulRoad.Spot> stalls,
            BlockPos shaft,
            BlockPos vein,
            List<BlockPos> lamps) {
        private static final Codec<Stops> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        HaulRoad.Spot.CODEC.fieldOf("road_head").forGetter(Stops::roadHead),
                        HaulRoad.Spot.CODEC.listOf().fieldOf("spawn_spots").forGetter(Stops::spawnSpots),
                        HaulRoad.Spot.CODEC.fieldOf("terminal").forGetter(Stops::terminal),
                        HaulRoad.Spot.CODEC.fieldOf("hauler").forGetter(Stops::hauler),
                        HaulRoad.Spot.CODEC.listOf().fieldOf("stalls").forGetter(Stops::stalls),
                        BlockPos.CODEC.fieldOf("shaft").forGetter(Stops::shaft),
                        BlockPos.CODEC.fieldOf("vein").forGetter(Stops::vein),
                        BlockPos.CODEC.listOf().fieldOf("lamps").forGetter(Stops::lamps))
                .apply(instance, Stops::new));
    }

    static final Codec<HaulRoadPlan> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    ColonyRoad.CODEC.fieldOf("road").forGetter(HaulRoadPlan::road),
                    Box.CODEC.listOf().fieldOf("areas").forGetter(HaulRoadPlan::areas),
                    ColonyLayout.Piece.CODEC.listOf().fieldOf("pieces").forGetter(HaulRoadPlan::pieces),
                    Box.CODEC.fieldOf("pit").forGetter(HaulRoadPlan::pit),
                    Box.CODEC.fieldOf("vein").forGetter(HaulRoadPlan::vein),
                    Stops.CODEC.fieldOf("stops").forGetter(plan -> stopsOf(plan.stops())))
            .apply(
                    instance,
                    (road, areas, pieces, pit, vein, stops) -> new HaulRoadPlan(
                            road,
                            areas,
                            pieces,
                            pit,
                            vein,
                            new HaulRoad(
                                    stops.roadHead(),
                                    stops.spawnSpots(),
                                    stops.terminal(),
                                    stops.hauler(),
                                    stops.stalls(),
                                    stops.shaft(),
                                    stops.vein(),
                                    pit.at(BlockPos.ZERO),
                                    vein.at(BlockPos.ZERO),
                                    stops.lamps()))));

    public HaulRoadPlan {
        areas = List.copyOf(areas);
        pieces = List.copyOf(pieces);
    }

    private static Stops stopsOf(HaulRoad road) {
        return new Stops(
                road.roadHead(),
                road.spawnSpots(),
                road.terminal(),
                road.hauler(),
                road.stalls(),
                road.shaft(),
                road.vein(),
                road.lamps());
    }

    /** The stops in the world, for a pad centred at {@code centre}. */
    HaulRoad stopsAt(BlockPos centre) {
        return new HaulRoad(
                stops.roadHead().offset(centre),
                stops.spawnSpots().stream().map(spot -> spot.offset(centre)).toList(),
                stops.terminal().offset(centre),
                stops.hauler().offset(centre),
                stops.stalls().stream().map(spot -> spot.offset(centre)).toList(),
                centre.offset(stops.shaft()),
                centre.offset(stops.vein()),
                pit.at(centre),
                vein.at(centre),
                stops.lamps().stream().map(centre::offset).toList());
    }
}
