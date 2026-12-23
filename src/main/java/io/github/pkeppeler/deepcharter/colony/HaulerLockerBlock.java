package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.hangar.SpareFuel;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The broken-down hauler's toolbox (#2200). Each player takes a fuel can and a lantern from it once, however many came
 * before them. While the town has no power it also gives the gate fuse to anyone who carries none, as the box at the
 * breaker does, so a fuse that is lost strands nobody. {@link TextureProperties#ACTIVE} shows the fuse lying in it,
 * until someone opens it with the town's power on.
 */
final class HaulerLockerBlock extends KitFacingBlock {
    HaulerLockerBlock(Properties properties, VoxelShape north) {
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
            take(serverPlayer, state, pos);
        }
        return InteractionResult.SUCCESS;
    }

    private static void take(ServerPlayer player, BlockState state, BlockPos pos) {
        Optional<HaulRoadData> data = HaulRoadData.readable(player.level().getServer());
        TownPower power = TownPower.get(player.level().getServer());
        if (data.isEmpty() || !power.isReadable()) {
            say(player, TerminalRefusal.STATE_UNREADABLE.translationKey(), DeepSound.UI_ERROR);
            return;
        }
        if (power.powered()) {
            player.level().setBlock(pos, state.setValue(TextureProperties.ACTIVE, false), Block.UPDATE_CLIENTS);
        }
        if (data.get().supplied(player.getUUID()) && refill(player)) {
            say(player, "message.deepcharter.haul_road.refilled", DeepSound.UI_CONFIRM);
            return;
        }
        boolean supplies = !data.get().supplied(player.getUUID());
        boolean fuse = !power.powered() && !player.getInventory().contains(stack -> stack.is(TownFuse.ITEM));
        if (!supplies && !fuse) {
            say(player, "message.deepcharter.haul_road.already", DeepSound.UI_ERROR);
            return;
        }
        List<ItemStack> share = new ArrayList<>();
        if (supplies) {
            share.add(new ItemStack(FuelRegistry.FUEL_CAN));
            share.add(new ItemStack(Items.LANTERN));
        }
        if (fuse) {
            share.add(new ItemStack(TownFuse.ITEM));
        }
        if (freeSlots(player.getInventory()) < share.size()) {
            say(player, "message.deepcharter.haul_road.pack_full", DeepSound.UI_ERROR);
            return;
        }
        share.forEach(player.getInventory()::add);
        String line = "message.deepcharter.haul_road.took_fuse";
        if (supplies) {
            data.get().supply(player.getUUID());
            line = fuse ? "message.deepcharter.haul_road.supplied" : "message.deepcharter.haul_road.supplied_no_fuse";
        }
        say(player, line, DeepSound.UI_CONFIRM);
    }

    /**
     * The way back from a lost can (#2201): while a player's Mole from the motor pool has never been fuelled, one who
     * carries no can is given another, since a nearly dry Mole and no money would otherwise end the road there.
     */
    private static boolean refill(ServerPlayer player) {
        return SpareFuel.neverFuelled(player)
                && !player.getInventory().contains(stack -> stack.is(FuelRegistry.FUEL_CAN))
                && player.getInventory().add(new ItemStack(FuelRegistry.FUEL_CAN));
    }

    private static int freeSlots(Inventory inventory) {
        return (int) inventory.getNonEquipmentItems().stream()
                .filter(ItemStack::isEmpty)
                .count();
    }

    private static void say(ServerPlayer player, String key, DeepSound sound) {
        // action-bar: deepcharter.terminal.refusal.state_unreadable message.deepcharter.haul_road.already
        // action-bar: message.deepcharter.haul_road.pack_full message.deepcharter.haul_road.supplied
        // action-bar: message.deepcharter.haul_road.supplied_no_fuse message.deepcharter.haul_road.took_fuse
        // action-bar: message.deepcharter.haul_road.refilled
        player.sendOverlayMessage(Component.translatable(key));
        SoundPackets.playTo(player, sound);
    }
}
