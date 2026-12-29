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
 * One of the items of the repair station. A right click uses it, and only the server decides what that does. An
 * operator fires an explosive, a flare or a decoy from the pod ({@link ChargeLauncher}, #923). A person
 * on foot sets an explosive by hand with a right click on a floor or a wall (#1656, {@link LooseCharges#setByHand}).
 */
public final class ConsumableItem extends Item {
    private final Consumable consumable;

    public ConsumableItem(Consumable consumable, Properties properties) {
        super(properties);
        this.consumable = consumable;
    }

    /** Which of the terminals' items it is. */
    public Consumable consumable() {
        return consumable;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!(player instanceof ServerPlayer server)) {
            return InteractionResult.PASS;
        }
        if (hand == InteractionHand.OFF_HAND
                && !server.getMainHandItem().isEmpty()
                && ChargeLauncher.fires(server, consumable)) {
            // The launcher is loaded from the main hand, and from the off hand only while that is empty: the panel's
            // rule, so nothing it does not show is fired.
            return InteractionResult.PASS;
        }
        ItemStack stack = server.getItemInHand(hand);
        InteractionResult onto = setOnto(server, stack);
        if (onto != InteractionResult.PASS) {
            return onto;
        }
        InteractionResult result = settle(server, stack, Consumables.use(server, consumable));
        if (result.consumesAction() && ChargeLauncher.fires(server, consumable)) {
            ChargeLauncher.reload(server);
        }
        return result;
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
        InteractionResult onto = setOnto(server, context.getItemInHand());
        if (onto != InteractionResult.PASS) {
            return onto;
        }
        BlockHitResult hit = new BlockHitResult(
                context.getClickLocation(), context.getClickedFace(), context.getClickedPos(), context.isInside());
        return settle(server, context.getItemInHand(), LooseCharges.setByHand(server, consumable, hit));
    }

    /** Sets an explosive on what a person on foot has before them that is no block; passes when nothing is. */
    private InteractionResult setOnto(ServerPlayer person, ItemStack stack) {
        if (person.isPassenger() || !LooseCharges.isLoose(consumable)) {
            return InteractionResult.PASS;
        }
        return switch (LooseCharges.IN_HAND.invoker().onUse(person)) {
            case NOTHING -> InteractionResult.PASS;
            case TAKES -> settle(person, stack, Optional.empty());
            case REFUSES -> InteractionResult.FAIL;
        };
    }

    /** Uses up one of {@code stack} after a use that worked, or shows the refusal and keeps it. */
    private static InteractionResult settle(ServerPlayer server, ItemStack stack, Optional<Component> refusal) {
        if (refusal.isPresent()) {
            // action-bar: message.deepcharter.repair.not_piloting message.deepcharter.repair.charge_hand_aim
            // action-bar: message.deepcharter.repair.not_your_pod
            // action-bar: message.deepcharter.repair.wreck message.deepcharter.repair.tank_full
            // action-bar: message.deepcharter.repair.hull_full message.deepcharter.repair.teleport_blocked
            // action-bar: message.deepcharter.repair.cargo_unreadable message.deepcharter.repair.charge_burning
            // action-bar: message.deepcharter.repair.charge_not_square message.deepcharter.repair.strongbox_unreadable
            // action-bar: message.deepcharter.repair.charge_no_company_rock
            // action-bar: message.deepcharter.repair.charge_opens_lava message.deepcharter.repair.charge_hull_low
            // action-bar: message.deepcharter.repair.charge_hull_low_sideways
            // action-bar: message.deepcharter.repair.charge_hull_low_loose
            // action-bar: message.deepcharter.repair.charge_hull_low_dropped message.deepcharter.repair.throw_from_seat
            // action-bar: message.deepcharter.repair.throw_or_fire_from_seat
            // action-bar: message.deepcharter.repair.charge_hand_ceiling
            // action-bar: message.deepcharter.repair.charge_no_company_rock_hand
            // action-bar: message.deepcharter.repair.charge_opens_lava_hand
            // action-bar: message.deepcharter.repair.charge_no_rock_hand message.deepcharter.suit.reserve_unreadable
            // action-bar: message.deepcharter.suit.full message.deepcharter.suit.refilling
            // action-bar: message.deepcharter.repair.launch_too_close message.deepcharter.repair.launch_roof
            // action-bar: message.deepcharter.repair.launch_no_target message.deepcharter.repair.launch_in_the_way
            // action-bar: message.deepcharter.repair.launch_no_floor message.deepcharter.repair.launch_no_footing
            // action-bar: message.deepcharter.repair.launch_unready
            // action-bar: message.deepcharter.repair.launch_no_floor_water
            // action-bar: message.deepcharter.repair.launch_no_target_water
            server.sendOverlayMessage(refusal.get());
            return InteractionResult.FAIL;
        }
        server.getCooldowns().addCooldown(stack, RepairTuning.DEFAULT.itemCooldownTicks());
        stack.consume(1, server);
        return InteractionResult.SUCCESS;
    }
}
