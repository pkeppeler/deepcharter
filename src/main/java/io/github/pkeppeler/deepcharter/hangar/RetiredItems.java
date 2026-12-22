package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/**
 * The four parts that repaired the hangar Mole before the Company issued Moles (#2196). A saved hold, strongbox, wreck
 * pack or find set that holds one must still load, so each id now reads as the vanilla metal it was made from. An item
 * id that has shipped is never dropped without one of these ({@code ShippedItemIdsTest}).
 */
final class RetiredItems {
    private RetiredItems() {}

    static void register() {
        alias("tread_assembly", "iron_ingot");
        alias("rotor_hub", "iron_ingot");
        alias("drill_head", "iron_ingot");
        alias("fuel_injector", "copper_ingot");
    }

    private static void alias(String retired, String vanilla) {
        BuiltInRegistries.ITEM.addAlias(
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, retired), Identifier.withDefaultNamespace(vanilla));
    }
}
