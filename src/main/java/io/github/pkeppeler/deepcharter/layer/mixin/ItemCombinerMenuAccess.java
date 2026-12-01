package io.github.pkeppeler.deepcharter.layer.mixin;

import net.minecraft.world.Container;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.ResultContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Reaches an anvil's two input slots and its result slot, which {@code AnvilMenuMixin} reads to refuse combining two
 * drills (#1647). Matched by name and type, so a rename fails the mixin at apply time.
 */
@Mixin(ItemCombinerMenu.class)
public interface ItemCombinerMenuAccess {
    @Accessor("inputSlots")
    Container deepcharter$inputSlots();

    @Accessor("resultSlots")
    ResultContainer deepcharter$resultSlots();
}
