package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.fuel.FuelCan;
import io.github.pkeppeler.deepcharter.hangar.SpareFuel;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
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
 * until the town has power.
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
            say(player, TerminalRefusal.STATE_UNREADABLE.message(), DeepSound.UI_ERROR);
            return;
        }
        if (power.powered()) {
            player.level().setBlock(pos, state.setValue(TextureProperties.ACTIVE, false), Block.UPDATE_CLIENTS);
        }
        boolean supplies = !data.get().supplied(player.getUUID());
        boolean fuse = !power.powered() && !player.getInventory().contains(stack -> stack.is(TownFuse.ITEM));
        // The way back from a lost can (#2201): without it a nearly dry Mole and no money end the road there.
        // The can is kept once poured (#2275), so one with room is filled again and only a player with none that can be
        // read gets one (#2372).
        Optional<ItemStack> worn = FuelCan.toFill(player);
        boolean due = !supplies
                && (worn.isPresent() || !FuelCan.carriesReadableOne(player))
                && SpareFuel.mayReplaceCan(player.level().getServer(), player);
        long wait = due ? SpareFuel.minutesToNextCan(player) : 0;
        boolean replacement = due && wait == 0;
        if (!supplies && !replacement && !fuse) {
            Component line = wait > 0
                    ? Component.translatable("message.deepcharter.haul_road.can_wait", wait)
                    : Component.translatable("message.deepcharter.haul_road.already");
            say(player, line, DeepSound.UI_ERROR);
            return;
        }
        List<ItemStack> share = new ArrayList<>();
        if (supplies) {
            share.add(FuelCan.full());
            share.add(new ItemStack(Items.LANTERN));
        }
        if (replacement && worn.isEmpty()) {
            share.add(FuelCan.full());
        }
        if (fuse) {
            share.add(new ItemStack(TownFuse.ITEM));
        }
        if (freeSlots(player.getInventory()) < share.size()) {
            int toFree = share.size() - freeSlots(player.getInventory());
            say(player, Component.translatable("message.deepcharter.haul_road.pack_full", toFree), DeepSound.UI_ERROR);
            return;
        }
        if (replacement) {
            worn.ifPresent(FuelCan::topUp);
        }
        share.forEach(player.getInventory()::add);
        // The line below says why the can slows them. The long chat line on fuel's weight would cover it.
        OreEncumbrance.givenByTheCompany(player, ItemStack.EMPTY);
        String line = "message.deepcharter.haul_road.took_fuse";
        if (supplies) {
            data.get().supply(player.getUUID());
            HaulShare.send(player);
            line = fuse ? "message.deepcharter.haul_road.supplied" : "message.deepcharter.haul_road.supplied_no_fuse";
        } else if (replacement) {
            String given = worn.isEmpty() ? "refilled" : "topped_up";
            line = "message.deepcharter.haul_road." + given + (fuse ? "_fuse" : "");
        }
        if (replacement) {
            SpareFuel.replacedCan(player);
        }
        say(player, Component.translatable(line), DeepSound.UI_CONFIRM);
    }

    private static int freeSlots(Inventory inventory) {
        return (int) inventory.getNonEquipmentItems().stream()
                .filter(ItemStack::isEmpty)
                .count();
    }

    private static void say(ServerPlayer player, Component line, DeepSound sound) {
        // action-bar: deepcharter.terminal.refusal.state_unreadable message.deepcharter.haul_road.already
        // action-bar: message.deepcharter.haul_road.pack_full message.deepcharter.haul_road.supplied
        // action-bar: message.deepcharter.haul_road.supplied_no_fuse message.deepcharter.haul_road.took_fuse
        // action-bar: message.deepcharter.haul_road.refilled message.deepcharter.haul_road.refilled_fuse
        // action-bar: message.deepcharter.haul_road.topped_up message.deepcharter.haul_road.topped_up_fuse
        // action-bar: message.deepcharter.haul_road.can_wait
        player.sendOverlayMessage(line);
        SoundPackets.playTo(player, sound);
    }
}
