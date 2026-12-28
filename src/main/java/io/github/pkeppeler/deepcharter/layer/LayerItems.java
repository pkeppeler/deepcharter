package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;

/** The items a layer gives that are neither a block nor an ore. */
public final class LayerItems {
    private static final ResourceKey<Item> LYMPHIUM_KEY =
            ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "lymphium"));

    /** What brings a Hauler back (#2550). It comes from the {@link LymphiumNodeBlock} alone and no terminal buys it. */
    public static final Item LYMPHIUM = Registry.register(
            BuiltInRegistries.ITEM, LYMPHIUM_KEY, new Item(new Item.Properties().setId(LYMPHIUM_KEY)));

    private static final ResourceKey<Item> NERVIUM_KEY =
            ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "nervium"));

    /**
     * What a Crawler will take (#929, #713). It comes from the {@link NerviumNodeBlock} alone and no terminal
     * buys it.
     */
    public static final Item NERVIUM =
            Registry.register(BuiltInRegistries.ITEM, NERVIUM_KEY, new Item(new Item.Properties().setId(NERVIUM_KEY)));

    private LayerItems() {}

    /** Loads the class, which registers the items. */
    public static void register() {}
}
