package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A Company breaker. The one at the west gate (#2198, ADR 0204) takes the gate fuse and gives the town power; the one
 * by a {@link Building}'s door (#2205) takes that building's fuse and wakes it. Both work once per world, for every
 * charter. {@link TextureProperties#ACTIVE} shows the fuse in and the lever up.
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
        // Any fuse at all is handled by the breaker it is used on, so that the wrong one says what this one needs.
        if (!TownFuse.isFuse(stack)) {
            return InteractionResult.TRY_WITH_EMPTY_HAND;
        }
        if (player instanceof ServerPlayer serverPlayer) {
            Optional<Building> building =
                    TownLights.buildingWithBreaker(serverPlayer.level().getServer(), pos);
            // The right fuse in the other hand or the pack goes in, whichever fuse was clicked with.
            Item needed = building.map(Building::fuse).orElse(TownFuse.ITEM);
            ItemStack right = stack.is(needed) ? stack : carriedFuse(serverPlayer, needed);
            if (building.isPresent()) {
                wake(serverPlayer, building.get(), right, state, pos);
            } else if (!right.isEmpty()) {
                insert(serverPlayer, right, state, pos);
            } else {
                say(serverPlayer, Component.translatable("message.deepcharter.power.wrong_fuse"));
            }
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer serverPlayer) {
            Optional<Building> building =
                    TownLights.buildingWithBreaker(serverPlayer.level().getServer(), pos);
            if (building.isPresent()) {
                wake(
                        serverPlayer,
                        building.get(),
                        carriedFuse(serverPlayer, building.get().fuse()),
                        state,
                        pos);
                return InteractionResult.SUCCESS;
            }
            TownPower power = TownPower.get(serverPlayer.level().getServer());
            // A fuse in the pack goes in without being in the hand: the box puts it in whatever slot is free.
            ItemStack carried = carriedFuse(serverPlayer, TownFuse.ITEM);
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

    /** A fuse of this kind the player carries, renamed or in the off hand too. */
    private static ItemStack carriedFuse(ServerPlayer player, Item fuse) {
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            if (inventory.getItem(slot).is(fuse)) {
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

    /**
     * Puts {@code fuse} in {@code building}'s breaker. It is used up only when it wakes the building, so a second copy
     * stays in the pack, and an empty stack says what the breaker needs.
     */
    private static void wake(ServerPlayer player, Building building, ItemStack fuse, BlockState state, BlockPos pos) {
        MinecraftServer server = player.level().getServer();
        TownPower town = TownPower.get(server);
        if (!town.isReadable() || !Buildings.isReadable(server) || !Charters.isReadable(server)) {
            say(player, TerminalRefusal.STATE_UNREADABLE.message());
        } else if (Buildings.isAwake(server, building)) {
            say(player, Component.translatable("message.deepcharter.power.building_on"));
        } else if (!town.powered() || !fuse.is(building.fuse())) {
            say(player, Buildings.doorLine(player, building));
        } else if (Charters.readableCharterOf(server, player.getUUID()).isEmpty()) {
            say(player, Component.translatable("message.deepcharter.power.sign_on"));
        } else if (Buildings.wake(player, building)) {
            fuse.consume(1, player);
            // The lever goes up under the player's hand, as the gate's does.
            player.level().setBlock(pos, state.setValue(TextureProperties.ACTIVE, true), Block.UPDATE_CLIENTS);
        }
    }

    private static void say(ServerPlayer player, Component line) {
        // action-bar: deepcharter.terminal.refusal.state_unreadable message.deepcharter.power.on
        // action-bar: message.deepcharter.power.no_fuse message.deepcharter.power.sign_on
        // action-bar: message.deepcharter.power.wrong_fuse message.deepcharter.power.building_on
        // action-bar: message.deepcharter.power.town_dark message.deepcharter.building.*.shut
        // action-bar: message.deepcharter.building.*.carried message.deepcharter.building.personnel_office.sold
        player.sendOverlayMessage(line);
        SoundPackets.playTo(player, DeepSound.UI_ERROR);
    }
}
