package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.creature.greatlistener.GreatListener;
import io.github.pkeppeler.deepcharter.pod.DrillProof;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The Nervium node on the floor of the Great Listener's lair (#929): the one place in a world that gives {@link
 * LayerItems#NERVIUM}. As the Lymphium's, nothing breaks it and it never runs dry: it gives one to anyone who carries
 * none, once their charter has driven off what guards it.
 */
public final class NerviumNodeBlock extends Block implements DrillProof {
    private static final VoxelShape SHAPE = Block.box(2, 0, 2, 14, 14, 14);

    NerviumNodeBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public boolean drillProof(BlockGetter level, BlockPos pos) {
        return true;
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
        Inventory inventory = player.getInventory();
        String line;
        if (inventory.contains(stack -> stack.is(LayerItems.NERVIUM))) {
            line = "carried";
        } else if (inventory.getFreeSlot() < 0) {
            line = "pack_full";
        } else if (GreatListener.guards(player)) {
            // It says why itself.
            SoundPackets.playTo(player, DeepSound.UI_ERROR);
            return;
        } else {
            inventory.add(new ItemStack(LayerItems.NERVIUM));
            line = "taken";
        }
        // action-bar: message.deepcharter.nervium.*
        player.sendOverlayMessage(Component.translatable("message.deepcharter.nervium." + line));
        SoundPackets.playTo(player, line.equals("taken") ? DeepSound.UI_CONFIRM : DeepSound.UI_ERROR);
    }
}
