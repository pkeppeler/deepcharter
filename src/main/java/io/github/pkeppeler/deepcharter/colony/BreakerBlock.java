package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The breaker at the west gate (#2198, ADR 0204). The gate fuse put in it gives the town power for every charter.
 * {@link TextureProperties#ACTIVE} shows the fuse in and the lever up.
 */
final class BreakerBlock extends KitFacingBlock {
    BreakerBlock(Properties properties, VoxelShape north) {
        super(properties, north);
        registerDefaultState(defaultBlockState().setValue(TextureProperties.ACTIVE, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(TextureProperties.ACTIVE);
    }

    @Override
    protected InteractionResult useItemOn(
            ItemStack stack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hit) {
        if (!stack.is(TownFuse.ITEM)) {
            return InteractionResult.TRY_WITH_EMPTY_HAND;
        }
        if (player instanceof ServerPlayer serverPlayer) {
            insert(serverPlayer, stack, state, pos);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer serverPlayer) {
            TownPower power = TownPower.get(serverPlayer.level().getServer());
            // A fuse in the pack goes in without being in the hand: the box puts it in whatever slot is free.
            ItemStack carried = carriedFuse(serverPlayer);
            if (!power.isReadable()) {
                say(serverPlayer, TerminalRefusal.STATE_UNREADABLE.message());
            } else if (power.powered()) {
                say(serverPlayer, Component.translatable("message.deepcharter.power.on"));
            } else if (carried.isEmpty()) {
                say(serverPlayer, Component.translatable("message.deepcharter.power.no_fuse"));
            } else {
                insert(serverPlayer, carried, state, pos);
            }
        }
        return InteractionResult.SUCCESS;
    }

    /** Any fuse the player carries, renamed or in the off hand too: the same ones the box counts. */
    private static ItemStack carriedFuse(ServerPlayer player) {
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            if (inventory.getItem(slot).is(TownFuse.ITEM)) {
                return inventory.getItem(slot);
            }
        }
        return ItemStack.EMPTY;
    }

    private static void insert(ServerPlayer player, ItemStack fuse, BlockState state, BlockPos pos) {
        TownPower power = TownPower.get(player.level().getServer());
        if (!power.isReadable() || !Charters.isReadable(player.level().getServer())) {
            say(player, TerminalRefusal.STATE_UNREADABLE.message());
        } else if (power.powered()) {
            say(player, Component.translatable("message.deepcharter.power.on"));
        } else if (Charters.readableCharterOf(player.level().getServer(), player.getUUID())
                .isEmpty()) {
            say(player, Component.translatable("message.deepcharter.power.sign_on"));
        } else if (Terminals.powerOn(player)) {
            fuse.consume(1, player);
            // The lever goes up under the player's hand; the rest of the town follows from the next tick.
            player.level().setBlock(pos, state.setValue(TextureProperties.ACTIVE, true), Block.UPDATE_CLIENTS);
        }
    }

    private static void say(ServerPlayer player, Component line) {
        // action-bar: deepcharter.terminal.refusal.state_unreadable message.deepcharter.power.on
        // action-bar: message.deepcharter.power.no_fuse message.deepcharter.power.sign_on
        player.sendOverlayMessage(line);
        SoundPackets.playTo(player, DeepSound.UI_ERROR);
    }
}
