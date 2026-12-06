package io.github.pkeppeler.deepcharter.ore;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * Buried scrap (#1959): the first claims' rusted junk in layer 1's rock, the dig's source of metal (mechanics.md,
 * "Metal from the dig"). It breaks to the yard's scrap iron or scrap copper by its loot table, by hand or by a pod's
 * drill, which keeps it in the hold. It is an {@link OreBlock}, so it sits in its host rock and a zone fill places it
 * from the ore list of its fill; it is not in {@code #c:ores} and sells for nothing, so nothing that reads ore takes it
 * for one, and the scanner draws it as the rock it sits in.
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

    private BuriedScrap() {}

    /** Loads the class, which registers the block and its item. */
    static void register() {}
}
