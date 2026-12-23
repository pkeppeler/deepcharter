package io.github.pkeppeler.deepcharter.colony;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** The fuses: the gate fuse, which the gate breaker takes, and one for each {@link Building}. */
public final class TownFuse {
    private static final ResourceKey<Item> KEY =
            ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "fuse"));

    public static final Item ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            KEY,
            new Item(new Item.Properties().setId(KEY).stacksTo(1)));

    private static final Map<Building, Item> BUILDINGS = new EnumMap<>(Building.class);

    static {
        for (Building building : Building.values()) {
            ResourceKey<Item> key = ResourceKey.create(
                    Registries.ITEM, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, building.id() + "_fuse"));
            BUILDINGS.put(
                    building,
                    Registry.register(
                            BuiltInRegistries.ITEM,
                            key,
                            new Item(new Item.Properties().setId(key).stacksTo(1))));
        }
    }

    private TownFuse() {}

    /** Whether {@code stack} is the gate fuse or any building's. */
    static boolean isFuse(ItemStack stack) {
        return stack.is(ITEM) || BUILDINGS.values().stream().anyMatch(stack::is);
    }

    static Item of(Building building) {
        return Objects.requireNonNull(BUILDINGS.get(building), "every building has a fuse");
    }

    /** Loads the class, which registers the item. */
    public static void register() {}
}
