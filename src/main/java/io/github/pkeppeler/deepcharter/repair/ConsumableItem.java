package io.github.pkeppeler.deepcharter.repair;

import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;

/**
 * One of the items of the repair station. A right click uses it, and only the server decides what that does. A person
 * on foot sets an explosive by hand with a right click on a floor or a wall (#1656, {@link LooseCharges#setByHand}).
 */
public final class ConsumableItem extends Item {
    private final Consumable consumable;

    public ConsumableItem(Consumable consumable, Properties properties) {
        super(properties);
        this.consumable = consumable;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!(player instanceof ServerPlayer server)) {
            return InteractionResult.PASS;
        }
        return settle(server, server.getItemInHand(hand), Consumables.use(server, consumable));
    }

    /**
     * On foot, an explosive aimed at a block face is set there by hand. The client takes the click too, so that it does
     * not go on to send a plain use that the server would refuse as aimed at nothing.
     */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || player.isPassenger() || !LooseCharges.isLoose(consumable)) {
            return InteractionResult.PASS;
        }
        if (!(player instanceof ServerPlayer server)) {
            return InteractionResult.SUCCESS;
        }
        BlockHitResult hit = new BlockHitResult(
                context.getClickLocation(), context.getClickedFace(), context.getClickedPos(), context.isInside());
        return settle(server, context.getItemInHand(), LooseCharges.setByHand(server, consumable, hit));
    }

    /** Uses up one of {@code stack} after a use that worked, or shows the refusal and keeps it. */
    private static InteractionResult settle(ServerPlayer server, ItemStack stack, Optional<Component> refusal) {
        if (refusal.isPresent()) {
            server.sendOverlayMessage(refusal.get());
            return InteractionResult.FAIL;
        }
        server.getCooldowns().addCooldown(stack, RepairTuning.DEFAULT.itemCooldownTicks());
        stack.consume(1, server);
        return InteractionResult.SUCCESS;
    }
}
