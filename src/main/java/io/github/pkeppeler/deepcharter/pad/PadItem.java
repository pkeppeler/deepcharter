package io.github.pkeppeler.deepcharter.pad;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;

/** The pad plate as an item: it goes down only where {@link PadPlates} allows. */
final class PadItem extends BlockItem {
    PadItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public InteractionResult place(BlockPlaceContext context) {
        if (!(context.getPlayer() instanceof ServerPlayer player)) {
            // The server decides; a plate the client drew ahead would only flash and go.
            return InteractionResult.SUCCESS;
        }
        var refusal = PadPlates.refusal(player, context.getClickedPos());
        if (refusal.isPresent()) {
            // action-bar: message.deepcharter.pad.plate.*
            player.sendOverlayMessage(refusal.get());
            return InteractionResult.FAIL;
        }
        InteractionResult result = super.place(context);
        if (result.consumesAction()) {
            PadPlates.record(player, context.getClickedPos());
            player.sendOverlayMessage(Component.translatable("message.deepcharter.pad.plate.paired"));
        }
        return result;
    }
}
