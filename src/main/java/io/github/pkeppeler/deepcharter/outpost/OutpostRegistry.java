package io.github.pkeppeler.deepcharter.outpost;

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
import net.minecraft.world.level.material.MapColor;

/**
 * Registers the outpost kit and fungal felt. The outpost's pump and sell terminal are the colony's own terminals
 * ({@code TerminalTypes}).
 */
public final class OutpostRegistry {
    /** Used on the floor of layer 1, it builds the charter's outpost there ({@link OutpostBuilder}). */
    public static final Item KIT = kit();

    /** The curtain pods and crew push through and creatures and sound do not ({@link FeltBlock}). */
    public static final Block FUNGAL_FELT = felt();

    private OutpostRegistry() {}

    /** Loads the class, which registers the items and the block. */
    public static void register() {}

    private static Item kit() {
        ResourceKey<Item> key =
                ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "outpost_kit"));
        return Registry.register(
                BuiltInRegistries.ITEM,
                key,
                new OutpostKit(new Item.Properties().setId(key).stacksTo(4)));
    }

    private static Block felt() {
        Identifier id = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "fungal_felt");
        ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, id);
        // Not suffocating and not view-blocking: a person standing in the curtain sees out of it. No occlusion, so
        // the faces of the blocks round a person inside it are still drawn.
        Block block = Registry.register(
                BuiltInRegistries.BLOCK,
                blockKey,
                new FeltBlock(BlockBehaviour.Properties.of()
                        .setId(blockKey)
                        .mapColor(MapColor.COLOR_CYAN)
                        .strength(0.8F)
                        .sound(SoundType.WOOL)
                        .noOcclusion()
                        .isSuffocating((state, level, pos) -> false)
                        .isViewBlocking((state, level, pos, box) -> false)));
        ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id);
        Registry.register(
                BuiltInRegistries.ITEM,
                itemKey,
                new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
        return block;
    }
}
