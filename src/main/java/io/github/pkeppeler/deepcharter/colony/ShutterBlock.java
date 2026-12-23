package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The roller shutter in a shut building's doorway (#2205). Using it says what the building needs and where that is.
 * {@link TownLights} stands it and takes it away. Someone it shut in, who was inside a colony built before it, is let
 * out by using it from the inside.
 */
final class ShutterBlock extends KitFacingBlock {
    ShutterBlock(Properties properties, VoxelShape north) {
        super(properties, north);
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer serverPlayer) {
            Optional<Building> building =
                    TownLights.buildingWithDoor(serverPlayer.level().getServer(), pos);
            building.ifPresent(found -> {
                letOut(serverPlayer, pos, state.getValue(HorizontalDirectionalBlock.FACING));
                // action-bar: message.deepcharter.building.*.shut message.deepcharter.building.*.carried
                // action-bar: message.deepcharter.power.town_dark message.deepcharter.building.*.sold
                // action-bar: message.deepcharter.building.pay_office.shut.*
                serverPlayer.sendOverlayMessage(Buildings.doorLine(serverPlayer, found));
                SoundPackets.playTo(serverPlayer, DeepSound.UI_ERROR);
            });
        }
        return InteractionResult.SUCCESS;
    }

    /** Moves a player who stands behind the shutter to the cell in front of it, at the door's foot. */
    private static void letOut(ServerPlayer player, BlockPos door, Direction facing) {
        BlockPos out = door.relative(facing);
        double behind = (player.getX() - (door.getX() + 0.5)) * facing.getStepX()
                + (player.getZ() - (door.getZ() + 0.5)) * facing.getStepZ();
        if (behind < 0) {
            int foot = player.level().getBlockState(door.below()).is(ColonyKit.SHUTTER) ? door.getY() - 1 : door.getY();
            player.teleportTo(out.getX() + 0.5, foot, out.getZ() + 0.5);
        }
    }
}
