package io.github.pkeppeler.deepcharter.fuel;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.ore.CargoWeight;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import java.util.function.Function;
import net.fabricmc.fabric.api.item.v1.DefaultItemComponentEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * Registers biofuel, the reserve tank and the fuel can. The pump itself is a terminal, registered by the terminal
 * feature.
 */
public final class FuelRegistry {
    /** Fuel: its litres are in {@code data/deepcharter/pod_fuel/biofuel.json} and it is in the {@code pod_fuel} tag. */
    public static final Item BIOFUEL = item("biofuel", FuelTuning.DEFAULT.solidStack());
    /** Used on a pod, it fits a {@link ReserveTank}. */
    public static final Item RESERVE_TANK = item("reserve_tank", 16);

    /** What is in a {@link FuelCan}, set on the stack. */
    public static final DataComponentType<Versioned<FuelLitres>> FUEL_LITRES = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "fuel_litres"),
            DataComponentType.<Versioned<FuelLitres>>builder()
                    .persistent(Versioned.codec(FuelLitres.VERSION, FuelLitres.BODY))
                    .networkSynchronized(Versioned.streamCodec(FuelLitres.VERSION, FuelLitres.STREAM_CODEC))
                    .build());

    /** Carries pump fuel to a pod ({@link FuelCan}). The fuel pump sells it empty. */
    public static final Item FUEL_CAN = register("fuel_can", 1, FuelCanItem::new);

    private FuelRegistry() {}

    /** Loads the class, which registers the items, and gives the solid fuels their stack size and weight (#1280). */
    public static void register() {
        FuelTuning.Weight weight = FuelTuning.DEFAULT.weight();
        DefaultItemComponentEvents.MODIFY.register(context -> {
            context.modify(Items.COAL, builder -> solid(builder, weight.coal()));
            context.modify(Items.CHARCOAL, builder -> solid(builder, weight.charcoal()));
            context.modify(
                    FUEL_CAN,
                    builder -> builder.set(
                            OreRegistry.CARGO_WEIGHT,
                            new CargoWeight(FuelTuning.DEFAULT.can().emptyMass())));
            context.modify(
                    BIOFUEL, builder -> builder.set(OreRegistry.CARGO_WEIGHT, new CargoWeight(weight.biofuel())));
        });
    }

    private static void solid(DataComponentMap.Builder builder, float mass) {
        builder.set(DataComponents.MAX_STACK_SIZE, FuelTuning.DEFAULT.solidStack())
                .set(OreRegistry.CARGO_WEIGHT, new CargoWeight(mass));
    }

    private static Item item(String path, int stackSize) {
        return register(path, stackSize, Item::new);
    }

    private static Item register(String path, int stackSize, Function<Item.Properties, Item> make) {
        ResourceKey<Item> key =
                ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path));
        return Registry.register(
                BuiltInRegistries.ITEM,
                key,
                make.apply(new Item.Properties().setId(key).stacksTo(stackSize)));
    }
}
