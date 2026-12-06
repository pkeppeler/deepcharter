package io.github.pkeppeler.deepcharter.ore;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.Set;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * Buried scrap (#1959): the first claims' rusted junk in layer 1's rock, the dig's source of metal (mechanics.md,
 * "Metal from the dig"). Only a pod's drill frees it ({@code #deepcharter:pod_drill_only}, which {@code HandBreak}
 * refuses a hand), to the yard's scrap iron or scrap copper by its loot table, and keeps that in the hold; a charge
 * shatters it. It is an {@link OreBlock}, so it sits in its host rock and a zone fill places it from the ore list of
 * its fill; it is not in {@code #c:ores} and sells for nothing, so nothing that reads ore takes it for one, and the
 * scanner draws it as the rock it sits in.
 */
public final class BuriedScrap {
    public static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "buried_scrap");

    /** The read mark of the one-time line on a pilot's first scrap into the hold. */
    public static final Identifier FIRST_DRILLED_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_buried_scrap");

    public static final OreBlock BLOCK;

    static {
        ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, ID);
        BLOCK = Registry.register(
                BuiltInRegistries.BLOCK,
                blockKey,
                new OreBlock(BlockBehaviour.Properties.of()
                        .setId(blockKey)
                        .strength(3.0F, 3.0F)
                        .sound(SoundType.STONE)));
        ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, ID);
        Registry.register(
                BuiltInRegistries.ITEM,
                itemKey,
                new BlockItem(BLOCK, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
    }

    /**
     * The items buried scrap breaks to, by id: the yard's scrap iron and scrap copper (the surface feature's items).
     */
    private static final Set<Identifier> SCRAP = Set.of(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "scrap_iron"),
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "scrap_copper"));

    private BuriedScrap() {}

    /** Whether {@code stack} is scrap iron or scrap copper, what buried scrap breaks to. */
    public static boolean isScrap(ItemStack stack) {
        return SCRAP.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    /** Loads the class, which registers the block and its item. */
    static void register() {}
}
