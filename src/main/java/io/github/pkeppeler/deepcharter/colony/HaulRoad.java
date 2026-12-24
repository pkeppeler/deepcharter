package io.github.pkeppeler.deepcharter.colony;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Where the Haul Road's stops are (#2200): the one answer for every other feature, so none holds coordinates of its
 * own. The road runs west from the colony, level at the pad's height, and a traveller walking toward town meets the
 * road head, the hauler and the dead dig site in that order. Every position is a block of the overworld.
 *
 * <p>Only a world whose colony was built with the road has one: {@link #of} is empty in an older world, before the
 * colony is built, and when the road's saved data is unreadable. The positions are saved when it is built, so a data
 * pack that changes the layout later moves nothing.
 *
 * @param roadHead   the middle of the road at its far end, the block a player's feet are in, facing the town
 * @param spawnSpots eight spots by the road head where players stand, each a feet block and the way to face; no two
 *                   share a block
 * @param terminal   the road head's contract terminal: the block its lower half is in and the way its screen faces
 * @param hauler     the broken-down hauler's toolbox: its block and the way its front faces
 * @param stalls     the motor pool's eight bays, west to east: each the feet block at the middle of the bay, which a
 *                   two-wide pod stands at with room on every side, and the way it faces, out of the bay
 * @param shaft      the old shaft: a feet block at the middle of its mouth, at road level
 * @param vein       a block of the vein's top, under {@code shaft}, at the floor of the pit
 * @param pit        the open air of the old shaft
 * @param veinBox    the vein's ore, under the pit's floor
 * @param lamps      the road's lamps, which stay dark until a signed-on player comes up to them
 * @param end        the middle of the road at its last column before the colony's pad
 */
public record HaulRoad(
        Spot roadHead,
        List<Spot> spawnSpots,
        Spot terminal,
        Spot hauler,
        List<Spot> stalls,
        BlockPos shaft,
        BlockPos vein,
        BoundingBox pit,
        BoundingBox veinBox,
        List<BlockPos> lamps,
        BlockPos end) {

    /** A place and the way whatever stands there faces. */
    public record Spot(BlockPos pos, Direction facing) {
        static final Codec<Spot> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        BlockPos.CODEC.fieldOf("at").forGetter(Spot::pos),
                        Direction.CODEC.fieldOf("facing").forGetter(Spot::facing))
                .apply(instance, Spot::new));

        /** This spot, moved by {@code by}. */
        Spot offset(BlockPos by) {
            return new Spot(by.offset(pos), facing);
        }
    }

    /** The road's columns either side of its middle. */
    private static final int HALF_WIDTH = 2;

    static final Codec<HaulRoad> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Spot.CODEC.fieldOf("road_head").forGetter(HaulRoad::roadHead),
                    Spot.CODEC.listOf().fieldOf("spawn_spots").forGetter(HaulRoad::spawnSpots),
                    Spot.CODEC.fieldOf("terminal").forGetter(HaulRoad::terminal),
                    Spot.CODEC.fieldOf("hauler").forGetter(HaulRoad::hauler),
                    Spot.CODEC.listOf().fieldOf("stalls").forGetter(HaulRoad::stalls),
                    BlockPos.CODEC.fieldOf("shaft").forGetter(HaulRoad::shaft),
                    BlockPos.CODEC.fieldOf("vein").forGetter(HaulRoad::vein),
                    BoundingBox.CODEC.fieldOf("pit").forGetter(HaulRoad::pit),
                    BoundingBox.CODEC.fieldOf("vein_box").forGetter(HaulRoad::veinBox),
                    BlockPos.CODEC.listOf().fieldOf("lamps").forGetter(HaulRoad::lamps),
                    BlockPos.CODEC.fieldOf("end").forGetter(HaulRoad::end))
            .apply(instance, HaulRoad::new));

    public HaulRoad {
        spawnSpots = List.copyOf(spawnSpots);
        stalls = List.copyOf(stalls);
        lamps = List.copyOf(lamps);
    }

    /**
     * Whether the column of {@code pos} is one of the road's own, between its head and the town: nothing may stand
     * there.
     */
    public boolean onRoad(BlockPos pos) {
        return pos.getX() >= roadHead.pos().getX()
                && pos.getX() <= end.getX()
                && Math.abs(pos.getZ() - roadHead.pos().getZ()) <= HALF_WIDTH;
    }

    /** Records that {@code player} has been down the road: the hauler and the vein have nothing more for them. */
    public static void walkedBy(MinecraftServer server, UUID player) {
        HaulRoadData.readable(server).ifPresent(data -> {
            data.supply(player);
            data.fillVeinFor(player);
        });
    }

    /** The world's Haul Road, or empty where there is none to answer for. Call on the server thread. */
    public static Optional<HaulRoad> of(MinecraftServer server) {
        return HaulRoadData.readable(server).flatMap(HaulRoadData::road);
    }
}
