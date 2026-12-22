package io.github.pkeppeler.deepcharter.terminal;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/**
 * The crafted parts that repaired the terminals before one fuse powered the town (#2198, ADR 0204). A saved hold,
 * strongbox, wreck pack or find set that holds one must still load, so each id now reads as one of the vanilla metals it
 * was made from, as {@code hangar/RetiredItems} does for the Mole's parts.
 */
final class RetiredParts {
    private RetiredParts() {}

    static void register() {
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
