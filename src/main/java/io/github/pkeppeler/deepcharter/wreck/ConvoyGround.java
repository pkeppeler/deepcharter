package io.github.pkeppeler.deepcharter.wreck;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.ConvoyNine;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LymphiumNodeBlock;
import io.github.pkeppeler.deepcharter.layer.RoomSeal;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.LymphiumNodeFeature;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The ground Convoy Nine needs (#2550) in a world whose layer 4 was generated before there was one. Its features never
 * ran there, so the head's column can be rock from top to bottom, or water. Without a node, or without room for the
 * Hauler, every crew of that world would be locked out of it.
 */
final class ConvoyGround {
    /** Water kept each way round a node that is set in rock, and over it. */
    private static final int NODE_ROOM = 1;

    private ConvoyGround() {}

    /** Sets the Lymphium node where it should be when somebody is near its place and it is not there. */
    static void mendNode(ServerLevel level, List<ServerPlayer> players) {
        Zones.Span basin = Zones.span(ConvoyNine.band(level).orElseThrow(), ConvoyNine.BASIN_ZONE);
        if (players.stream().noneMatch(player -> player.getY() >= basin.low() && player.getY() <= basin.high())) {
            return;
        }
        BlockPos place = ConvoyNine.head(level, basin.low());
        double near = WreckTuning.DEFAULT.convoyUnseen();
        if (!LoadedBlocks.isLoaded(level, place)
                || !level.areEntitiesLoaded(ChunkPos.containing(place).pack())
                || players.stream()
                        .noneMatch(player -> player.position()
                                .closerThan(Vec3.atBottomCenterOf(place.atY(player.getBlockY())), near))) {
            return;
        }
        int lowest = basin.low() + LymphiumNodeFeature.OVER_FLOOR + 1;
        Optional<BlockPos> floor = Optional.empty();
        for (int y = basin.high(); y >= lowest; y--) {
            BlockPos at = place.atY(y);
            if (level.getBlockState(at).is(LayerBlocks.LYMPHIUM_NODE)) {
                return;
            }
            if (level.getBlockState(at).is(Blocks.WATER)
                    && level.getBlockState(at.below()).is(LayerBlocks.GROUND)) {
                floor = Optional.of(at);
            }
        }
        BlockPos node = floor.orElseGet(() -> place.atY(lowest));
        BlockPos from = node.offset(-NODE_ROOM, 0, -NODE_ROOM);
        BlockPos to = node.offset(NODE_ROOM, 2 * NODE_ROOM, NODE_ROOM);
        // entity-query: who is in the way now, in the one chunk checked above; it waits for them to move
        if (!level.getEntities(null, AABB.encapsulatingFullBlocks(from, to)).isEmpty()) {
            return;
        }
        if (floor.isEmpty()) {
            open(level, from, to);
        }
        level.setBlock(node, LymphiumNodeBlock.underWater(), Block.UPDATE_ALL);
        DeepCharter.LOGGER.info(
                "Set the Lymphium node at {} in {}, whose Basin had none{}",
                node.toShortString(),
                level.dimension().identifier(),
                floor.isEmpty() ? " and no floor for one there" : "");
    }

    /**
     * Makes a box of still water in what worldgen leaves in the layer, ores, gas and company rock included, with a
     * floor under it. A block that a player set stays. Lava and gas in the shell are sealed first.
     */
    static void open(ServerLevel level, BlockPos from, BlockPos to) {
        for (BlockPos at : BlockPos.betweenClosed(from.offset(-1, -1, -1), to.offset(1, 1, 1))) {
            BlockState state = level.getBlockState(at);
            boolean floor = at.getY() == from.getY() - 1
                    && at.getX() >= from.getX()
                    && at.getX() <= to.getX()
                    && at.getZ() >= from.getZ()
                    && at.getZ() <= to.getZ();
            if (floor
                    ? state.getCollisionShape(level, at).isEmpty()
                    : RoomSeal.needsSealing(state) && !state.is(Blocks.WATER)) {
                level.setBlock(
                        at.immutable(), LayerBlocks.groundOf(level, at.getY()).defaultBlockState(), Block.UPDATE_ALL);
            }
        }
        for (BlockPos at : BlockPos.betweenClosed(from, to)) {
            BlockState state = level.getBlockState(at);
            if (!state.is(Blocks.WATER) && isWorldgens(state)) {
                level.setBlock(at.immutable(), Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
    }

    /** The zones' fill sets company rock too, which is not in {@code natural_rock}: the drill bites it slowly. */
    private static boolean isWorldgens(BlockState state) {
        return state.isAir()
                || state.liquid()
                || state.is(HazardBlocks.NATURAL_ROCK)
                || state.is(HazardBlocks.COMPANY_ROCK);
    }
}
