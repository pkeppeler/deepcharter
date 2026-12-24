package io.github.pkeppeler.deepcharter.fuel;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** The can's item: a bar under the icon shows how full it is, and a full can has none, as a new tool has none. */
final class FuelCanItem extends Item {
    private static final int BAR_WIDTH = 13;
    /** The amber of the cockpit's fuel gauge. */
    private static final int BAR_COLOUR = 0xE0A030;

    FuelCanItem(Properties properties) {
        super(properties);
    }

    /** From a pod's seat the can reaches no filler cap, and the line says how to use it. */
    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        return FuelCan.useSeated(player, player.getItemInHand(hand)) ? InteractionResult.FAIL : InteractionResult.PASS;
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return FuelCan.room(stack) > 0f;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return Math.round(
                BAR_WIDTH * FuelCan.litres(stack) / FuelTuning.DEFAULT.can().litres());
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return BAR_COLOUR;
    }
}
