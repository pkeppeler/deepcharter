package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The fuse box beside the breaker, where the gate fuse lies until the Haul Road exists (#2198). While the town has no
 * power it hands a fuse to anyone who carries none, so a fuse that is destroyed or carried off never strands the town.
 * {@link TextureProperties#ACTIVE} shows the spare lying in it.
 */
final class FuseRackBlock extends KitFacingBlock {
    FuseRackBlock(Properties properties, VoxelShape north) {
        super(properties, north);
        registerDefaultState(defaultBlockState().setValue(TextureProperties.ACTIVE, true));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(TextureProperties.ACTIVE);
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer serverPlayer) {
            take(serverPlayer);
        }
        return InteractionResult.SUCCESS;
    }

    private static void take(ServerPlayer player) {
        TownPower power = TownPower.get(player.level().getServer());
        String line;
        if (!power.isReadable()) {
            line = TerminalRefusal.STATE_UNREADABLE.translationKey();
        } else if (power.powered()) {
            line = "message.deepcharter.power.rack_empty";
        } else if (player.getInventory().contains(stack -> stack.is(TownFuse.ITEM))) {
            line = "message.deepcharter.power.carrying";
        } else if (player.getInventory().add(new ItemStack(TownFuse.ITEM))) {
            line = "message.deepcharter.power.took";
        } else {
            line = "message.deepcharter.power.pack_full";
        }
        // action-bar: deepcharter.terminal.refusal.state_unreadable message.deepcharter.power.rack_empty
        // action-bar: message.deepcharter.power.carrying message.deepcharter.power.took
        // action-bar: message.deepcharter.power.pack_full
        player.sendOverlayMessage(Component.translatable(line));
        SoundPackets.playTo(
                player, line.equals("message.deepcharter.power.took") ? DeepSound.UI_CONFIRM : DeepSound.UI_ERROR);
    }
}
