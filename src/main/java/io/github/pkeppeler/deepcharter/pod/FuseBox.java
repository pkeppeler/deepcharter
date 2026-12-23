package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.FuseFinds;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.BlockReadouts;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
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
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * The claim's fuse box (#2206, ADR 0215): what a {@link FuseFinds.Where.Dig} find looks like to a pod. Worldgen
 * cannot place a fixed one, because a pod bores wherever its pilot likes, so the drill uncovers it: a pod that bores
 * down in a building's zone while its fuse {@link FuseFinds#isDue is due}, piloted by someone with no such fuse, gets
 * a lit box in the wall of its own bore, at the pilot's eye row, on the side it faces. The next slab it bores fetches
 * the fuse into the pilot's pack, so a pilot who only holds the drill has it one slab later. A box drilled or used
 * also gives it.
 *
 * <p>The fuse turns up only when it reaches a pack, so a box left behind (the pilot stops, dies or logs off) loses
 * nothing: anyone may use it, and the next slab bored in the zone uncovers another. A box whose fuse has turned up
 * since is empty.
 */
public final class FuseBox {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "fuse_box");

    /** Whose fuse a box holds, saved by the building's id: a building that is renamed keeps its old id. */
    public static final EnumProperty<Building> BUILDING = EnumProperty.create("building", Building.class);

    private static final int LIGHT = 11;

    public static final Block BLOCK;

    static {
        ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, ID);
        BLOCK = Registry.register(
                BuiltInRegistries.BLOCK,
                key,
                new Box(BlockBehaviour.Properties.of()
                        .setId(key)
                        // Softer than any rock, so a box in a slab never slows its bore.
                        .strength(0.5F, 6.0F)
                        .lightLevel(state -> LIGHT)
                        .sound(SoundType.METAL)
                        // A broken box drops nothing: the fuse it did not give is still due.
                        .noLootTable()));
    }

    private FuseBox() {}

    static void init() {
        PodEvents.BORED.register(pod -> bored(pod, FuseFinds::where));
        BlockReadouts.SHARED.addHint((state, level, pos, viewer) -> state.is(BLOCK)
                ? Optional.of(Component.translatable(
                        "hint.deepcharter.take_building_fuse",
                        state.getValue(BUILDING).title()))
                : Optional.empty());
    }

    /** After a slab is bored: fetch a box beside the bore, or else uncover one if this pilot is due a fuse here. */
    // test-seam: FuseBoxTest gives a second building a place of its own
    public static void bored(PodEntity pod, Function<Building, Optional<FuseFinds.Where>> places) {
        if (!(pod.level() instanceof ServerLevel level)
                || !(pod.getControllingPassenger() instanceof ServerPlayer pilot)
                || !mayFind(pilot)) {
            return;
        }
        PodFootprint foot = PodFootprint.of(pod);
        // The row a down bore just cut, under the pod, which has not fallen into it yet.
        int row = Mth.ceil(pod.getY() - PodFootprint.EPSILON) - 1;
        Optional<BlockPos> beside = boxBeside(level, foot, row);
        if (beside.isPresent()) {
            // A pilot whose pack is full keeps the box in the wall, and gets no second one.
            Building building = level.getBlockState(beside.get()).getValue(BUILDING);
            if (FuseFinds.isDue(level.getServer(), building) && !hasSlot(pilot)) {
                tellNoSlot(pilot, building);
            } else {
                take(pilot, level, beside.get());
            }
        } else if (pod.drillDirection() == Direction.DOWN) {
            Zones.of(level, row)
                    .flatMap(zone -> FuseFinds.due(
                            level.getServer(), new FuseFinds.Where.Dig(zone.layer(), zone.index()), places))
                    .filter(building -> !pilot.getInventory().contains(stack -> stack.is(building.fuse())))
                    .ifPresent(building -> {
                        if (hasSlot(pilot)) {
                            uncover(level, pod, foot, row, building);
                        } else {
                            tellNoSlot(pilot, building);
                        }
                    });
        }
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
    private static void uncover(ServerLevel level, PodEntity pod, PodFootprint foot, int row, Building building) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        Direction facing = PodSteering.nearestCardinal(pod);
        Direction side = facing;
        do {
            // The row over the one just cut: at the pilot's eye once the pod has settled.
            for (BlockPos pos : wall(foot, row + 1, side)) {
                if (blocks.canChange(pos) && blocks.getBlockState(pos).is(SlagBrick.WASTE_ROCK)) {
                    level.setBlockAndUpdate(pos, BLOCK.defaultBlockState().setValue(BUILDING, building));
                    level.playSound(null, pos, DeepSound.FUSE_FIND.event(), SoundSource.BLOCKS, 1.0F, 1.0F);
                    for (Entity rider : pod.getPassengers()) {
                        if (rider instanceof ServerPlayer crew) {
                            crew.sendOverlayMessage(Component.translatable("deepcharter.pod.fuse_box.uncovered"));
                        }
                    }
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

    /*
     * A creative or spectating player finds nothing: a creative pack takes a fuse and throws it away.
     */
    private static boolean mayFind(ServerPlayer player) {
        return !player.isCreative() && !player.isSpectator();
    }

    private static boolean hasSlot(ServerPlayer player) {
        return player.getInventory().getFreeSlot() >= 0;
    }

    /* Says once, for each building, what keeps the fuse out of a full pack. */
    private static void tellNoSlot(ServerPlayer player, Building building) {
        Identifier mark = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/fuse_pack_full/" + building.id());
        if (ReadMarks.isReadable(player) && !ReadMarks.isRead(player, mark)) {
            ReadMarks.mark(player, mark);
            player.sendSystemMessage(Component.translatable("deepcharter.pod.fuse_box.free_a_slot"));
        }
    }

    /**
     * The drill has bored the box at {@code pos}, a cell of the slab: its fuse goes into {@code player}'s pack if it
     * can. The caller breaks the box with the rest of the slab. A fuse that was not taken stays due.
     */
    static void drilledOut(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (!mayFind(player)) {
            return;
        }
        Building building = level.getBlockState(pos).getValue(BUILDING);
        if (!FuseFinds.isDue(level.getServer(), building)) {
            player.sendOverlayMessage(Component.translatable("deepcharter.pod.fuse_box.empty"));
        } else if (!FuseFinds.collect(player, building)) {
            tellNoSlot(player, building);
        }
    }

    /**
     * The fuse of the box at {@code pos}, in a wall, into {@code player}'s pack, and rock back where the box was, so
     * the wall is whole. An empty box goes the same way and gives nothing. The box stays when the pack has no room.
     */
    static void take(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (!mayFind(player)) {
            return;
        }
        Building building = level.getBlockState(pos).getValue(BUILDING);
        if (!FuseFinds.isDue(level.getServer(), building)) {
            player.sendOverlayMessage(Component.translatable("deepcharter.pod.fuse_box.empty"));
        } else if (!FuseFinds.collect(player, building)) {
            player.sendOverlayMessage(Component.translatable("deepcharter.pod.fuse_box.no_room"));
            return;
        }
        level.setBlockAndUpdate(pos, rockBy(level, pos));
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
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(BUILDING);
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
