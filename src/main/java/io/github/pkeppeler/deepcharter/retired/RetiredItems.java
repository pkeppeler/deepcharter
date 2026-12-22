package io.github.pkeppeler.deepcharter.retired;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/**
 * Items the Company no longer issues: the four parts that repaired the hangar Mole before it issued Moles (#2196), and
 * the crafted parts that repaired the terminals before one fuse powered the town (#2198). A saved hold, strongbox,
 * wreck pack or find set that holds one must still load, so each id now reads as a vanilla metal it was made from. An
 * item id that has shipped is never dropped without one of these ({@code ShippedItemIdsTest}).
 */
final class RetiredItems {
    private RetiredItems() {}

    static void register() {
        alias("tread_assembly", "iron_ingot");
        alias("rotor_hub", "iron_ingot");
        alias("drill_head", "iron_ingot");
        alias("fuel_injector", "copper_ingot");
        alias("smelter_coil", "copper_ingot");
        alias("crusher_gear", "iron_ingot");
        alias("upgrade_board", "copper_ingot");
        alias("socket_array", "iron_ingot");
        alias("welding_arm", "iron_ingot");
        alias("servo_unit", "copper_ingot");
        alias("repair_circuit", "copper_ingot");
    }

    private static void alias(String retired, String vanilla) {
        BuiltInRegistries.ITEM.addAlias(
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, retired), Identifier.withDefaultNamespace(vanilla));
    }
}
