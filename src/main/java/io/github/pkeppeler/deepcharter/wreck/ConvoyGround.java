package io.github.pkeppeler.deepcharter.wreck;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.ConvoyNine;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LymphiumNodeBlock;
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
     * Makes a box of still water in what worldgen leaves in the layer, ores, gas and Densestone included, with a floor
     * under it. It goes by the kind of block, not by who set it; any other block stays. Lava and gas in the shell are
     * sealed first, and lava in the box turns to rock before any water comes near it: the two make obsidian, which
     * would stay in the way.
     */
    static void open(ServerLevel level, BlockPos from, BlockPos to) {
        AABB box = AABB.encapsulatingFullBlocks(from, to);
        AABB floor = box.move(0, -1, 0).setMaxY(from.getY());
        for (BlockPos at : BlockPos.betweenClosed(from.offset(-1, -1, -1), to.offset(1, 1, 1))) {
            BlockState state = level.getBlockState(at);
            Vec3 middle = Vec3.atCenterOf(at);
            boolean open = floor.contains(middle) && (state.isAir() || state.is(Blocks.WATER));
            boolean gasBeside = !box.contains(middle) && state.is(HazardBlocks.GAS_POCKET);
            if (open || gasBeside || state.is(Blocks.LAVA)) {
                level.setBlock(
                        at.immutable(), LayerBlocks.groundOf(level, at.getY()).defaultBlockState(), Block.UPDATE_ALL);
            }
        }
        for (BlockPos at : BlockPos.betweenClosed(from, to)) {
            BlockState state = level.getBlockState(at);
            if (isWorldgens(state)) {
                level.setBlock(at.immutable(), Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
    }

    /**
     * Company rock and obsidian are not in {@code natural_rock}, but the world sets both here: the zones' fill the
     * first, and its lava the second wherever the flood reaches it.
     */
    private static boolean isWorldgens(BlockState state) {
        return state.isAir()
                || state.is(HazardBlocks.NATURAL_ROCK)
                || state.is(HazardBlocks.COMPANY_ROCK)
                || state.is(Blocks.OBSIDIAN);
    }
}
