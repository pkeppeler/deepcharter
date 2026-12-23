package io.github.pkeppeler.deepcharter.fuel;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * The fuel can the Haul Road's hauler gives (#2200): used on a pod it fills the tank up to the stock tank's litres and
 * is used up. It is not pod fuel: it leaves no soot and goes in no fuel slot. A pod that holds that much already keeps
 * the can in the player's hand.
 */
final class FuelCan {
    /** A tank within this many litres of the can's mark counts as at it. */
    private static final float ALREADY_FULL = 0.05f;

    private FuelCan() {}

    static void init() {
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                entity instanceof PodEntity pod ? pour(player, hand, pod) : InteractionResult.PASS);
    }

    private static InteractionResult pour(Player player, InteractionHand hand, PodEntity pod) {
        ItemStack stack = player.getItemInHand(hand);
        if (!stack.is(FuelRegistry.FUEL_CAN)) {
            return InteractionResult.PASS;
        }
        // The pod's fuel and its parts are synced, so both sides answer the same.
        float tank = PodStats.of(pod).tankLitres();
        float mark = Math.min(tank, PodTuning.DEFAULT.fuel().tankLitres());
        if (FuelPump.litres(pod) >= mark - ALREADY_FULL) {
            return InteractionResult.PASS;
        }
        if (!pod.level().isClientSide()) {
            pod.setFuel(mark / tank * PodTuning.DEFAULT.shell().fullFuel());
            pod.setStranded(false);
            stack.consume(1, player);
            pod.level().playSound(null, pod.blockPosition(), DeepSound.FUEL_REFUEL.event(), SoundSource.BLOCKS, 1f, 1f);
        }
        return InteractionResult.SUCCESS;
    }
}
