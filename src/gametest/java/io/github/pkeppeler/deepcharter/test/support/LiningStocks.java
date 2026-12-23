package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** A pod's lining state by its counts: spoil as stone, brick as slag brick, each in as many stacks as it takes. */
public final class LiningStocks {
    private LiningStocks() {}

    public static PodLining.State state(int spoil, int bricks, int used, boolean working, boolean dry) {
        return new PodLining.State(
                stacks(Items.STONE, spoil),
                stacks(SlagBrick.item(), bricks),
                used,
                working,
                dry,
                true,
                PodLining.Part.RING);
    }

    /** {@code state} with {@code spoil} stone in the hopper in place of what was there. */
    public static PodLining.State withSpoil(PodLining.State state, int spoil) {
        return new PodLining.State(
                stacks(Items.STONE, spoil),
                state.rack(),
                state.used(),
                state.working(),
                state.dry(),
                state.whole(),
                state.part());
    }

    private static List<ItemStack> stacks(Item item, int count) {
        List<ItemStack> stacks = new ArrayList<>();
        for (int left = count; left > 0; left -= Item.DEFAULT_MAX_STACK_SIZE) {
            stacks.add(new ItemStack(item, Math.min(left, Item.DEFAULT_MAX_STACK_SIZE)));
        }
        return stacks;
    }
}
