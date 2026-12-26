package io.github.pkeppeler.deepcharter.surface;

import java.util.Map;
import net.fabricmc.fabric.api.item.v1.DefaultItemComponentEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * The boat made of salvage timber (#2443) is vanilla's dark oak boat, the nearest in colour, in a world with no dark
 * oak. Its items carry a name of ours by default, not one a recipe writes on a stack, so a boat that was placed and
 * picked up again, or was given a chest, keeps it.
 */
final class SalvageBoat {
    private static final Map<Item, String> NAMES = Map.of(
            Items.DARK_OAK_BOAT, "item.deepcharter.salvage_boat",
            Items.DARK_OAK_CHEST_BOAT, "item.deepcharter.salvage_chest_boat");

    private SalvageBoat() {}

    static void init() {
        DefaultItemComponentEvents.MODIFY.register(context -> NAMES.forEach((item, key) ->
                context.modify(item, builder -> builder.set(DataComponents.ITEM_NAME, Component.translatable(key)))));
    }
}
