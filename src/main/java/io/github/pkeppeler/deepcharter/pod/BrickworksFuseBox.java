package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.layer.BlockReadouts;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jspecify.annotations.Nullable;

/**
 * Where the Brickworks' fuse is found (#2206, ADR 0215): the claim's fuse box, lit, in the rock of the Deep Claim,
 * where lava starts. Worldgen cannot place it, because a pod bores wherever its pilot likes, so the drill uncovers
 * it: while the Brickworks is shut, a pod that bores down into the Deep Claim, piloted by someone with no such
 * fuse, gets a box in the wall of its own bore, on the side it faces. The next slab it bores fetches the fuse into
 * the pilot's pack, so a pilot who only holds the drill has it one slab later. A box drilled or used also gives
 * it. There is no saved state: a pilot who has lost the fuse is shown another box by the next slab, and the
 * upgrade terminal sells one.
 */
public final class BrickworksFuseBox {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "brickworks_fuse_box");

    /** The layer whose bottom zone, where lava starts, holds the box. */
    private static final int LAYER = 1;

    private static final int LIGHT = 11;

    public static final Block BLOCK;

    static {
        ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, ID);
        BLOCK = Registry.register(
                BuiltInRegistries.BLOCK,
                key,
                new Box(BlockBehaviour.Properties.of()
                        .setId(key)
                        .strength(1.5F, 6.0F)
                        .lightLevel(state -> LIGHT)
                        .sound(SoundType.METAL)));
    }

    private BrickworksFuseBox() {}

    static void init() {
        PodEvents.BORED.register(BrickworksFuseBox::onBored);
        BlockReadouts.SHARED.addHint((state, level, pos, viewer) ->
                state.is(BLOCK) ? Optional.of(Component.translatable("hint.deepcharter.take_fuse")) : Optional.empty());
    }

    /** After a slab is bored: fetch a box beside the bore, or else uncover one if this pilot needs the fuse. */
    private static void onBored(PodEntity pod) {
        if (!(pod.level() instanceof ServerLevel level)
                || !(pod.getControllingPassenger() instanceof ServerPlayer pilot)) {
            return;
        }
        PodFootprint foot = PodFootprint.of(pod);
        // The row a down bore just cut, under the pod, which has not fallen into it yet.
        int row = Mth.ceil(pod.getY() - PodFootprint.EPSILON) - 1;
        Optional<BlockPos> beside = boxBeside(level, foot, row);
        if (beside.isPresent()) {
            // A pilot whose pack is full keeps the box in the wall, and gets no second one.
            take(pilot, level, beside.get());
        } else if (pod.drillDirection() == Direction.DOWN && needs(level, pilot, row)) {
            uncover(level, pod, pilot, foot, row);
        }
    }

    private static boolean needs(ServerLevel level, ServerPlayer pilot, int row) {
        return Zones.of(level, row)
                        .filter(zone -> zone.layer() == LAYER && zone.index() == Zones.count(LAYER) - 1)
                        .isPresent()
                && Buildings.isReadable(level.getServer())
                && !Buildings.isAwake(level.getServer(), Building.BRICKWORKS)
                && !pilot.getInventory().contains(stack -> stack.is(Building.BRICKWORKS.fuse()));
    }

    /** A box in the walls round the bore, from the row just cut up to the pod's own. */
    private static Optional<BlockPos> boxBeside(ServerLevel level, PodFootprint foot, int row) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        BlockPos from = new BlockPos(foot.lowX() - 1, row, foot.lowZ() - 1);
        BlockPos to = new BlockPos(foot.lowX() + foot.width(), row + foot.height() + 1, foot.lowZ() + foot.width());
        for (BlockPos pos : BlockPos.betweenClosed(from, to)) {
            if (blocks.getBlockState(pos).is(BLOCK)) {
                return Optional.of(pos.immutable());
            }
        }
        return Optional.empty();
    }

    /** Puts a box in the first rock cell of the wall, trying the side the pod faces first. */
    private static void uncover(ServerLevel level, PodEntity pod, ServerPlayer pilot, PodFootprint foot, int row) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        Direction facing = PodSteering.nearestCardinal(pod);
        Direction side = facing;
        do {
            // The row over the one just cut: at the pilot's eye once the pod has settled.
            for (BlockPos pos : wall(foot, row + 1, side)) {
                if (blocks.canChange(pos) && blocks.getBlockState(pos).is(SlagBrick.WASTE_ROCK)) {
                    level.setBlockAndUpdate(pos, BLOCK.defaultBlockState());
                    SoundPackets.playTo(pilot, DeepSound.UI_CONFIRM);
                    pilot.sendSystemMessage(Component.translatable("deepcharter.pod.fuse_box.uncovered"));
                    return;
                }
            }
            side = side.getClockWise();
        } while (side != facing);
    }

    /** The cells just outside the footprint on {@code side}, in the row {@code row}. */
    private static List<BlockPos> wall(PodFootprint foot, int row, Direction side) {
        boolean alongX = side.getAxis() == Direction.Axis.X;
        boolean positive = side.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        int along = alongX ? foot.lowX() : foot.lowZ();
        int front = positive ? along + foot.width() : along - 1;
        int lateral = alongX ? foot.lowZ() : foot.lowX();
        List<BlockPos> cells = new ArrayList<>();
        for (int across = lateral; across < lateral + foot.width(); across++) {
            cells.add(alongX ? new BlockPos(front, row, across) : new BlockPos(across, row, front));
        }
        return cells;
    }

    /**
     * The fuse of the box at {@code pos} into {@code player}'s pack, and rock back where the box was, so the wall
     * is whole. False, leaving the box, when the pack has no room.
     */
    static boolean take(@Nullable ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (player == null) {
            return false;
        }
        if (!player.getInventory().add(new ItemStack(Building.BRICKWORKS.fuse()))) {
            player.sendOverlayMessage(Component.translatable("deepcharter.pod.fuse_box.no_room"));
            return false;
        }
        level.setBlockAndUpdate(pos, rockBy(level, pos));
        SoundPackets.playTo(player, DeepSound.UI_CONFIRM);
        player.sendSystemMessage(Component.translatable("deepcharter.pod.fuse_box.taken"));
        return true;
    }

    /** The rock under or over {@code pos}, the layer's own, or stone where neither is rock. */
    private static BlockState rockBy(ServerLevel level, BlockPos pos) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        for (BlockPos near : List.of(pos.below(), pos.above())) {
            BlockState state = blocks.getBlockState(near);
            if (state.is(SlagBrick.WASTE_ROCK)) {
                return state;
            }
        }
        return Blocks.STONE.defaultBlockState();
    }

    private static final class Box extends Block {
        Box(Properties properties) {
            super(properties);
        }

        @Override
        protected InteractionResult useWithoutItem(
                BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (player instanceof ServerPlayer serverPlayer) {
                take(serverPlayer, serverPlayer.level(), pos);
            }
            return InteractionResult.SUCCESS;
        }
    }
}
