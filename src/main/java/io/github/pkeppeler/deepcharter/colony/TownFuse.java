package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;

/** The fuse that powers a building: today the gate fuse, which the breaker takes. */
public final class TownFuse {
    private static final ResourceKey<Item> KEY =
            ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "fuse"));

    public static final Item ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            KEY,
            new Item(new Item.Properties().setId(KEY).stacksTo(1)));

    private TownFuse() {}

    /** Loads the class, which registers the item. */
    public static void register() {}
}
