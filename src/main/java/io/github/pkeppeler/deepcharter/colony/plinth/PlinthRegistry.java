package io.github.pkeppeler.deepcharter.colony.plinth;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;

/** Registers the plinth, its block entity and item, and the first colony's vault door (#1878). */
public final class PlinthRegistry {
    /**
     * The plinth: crafted, carried and stood on the colony's pad. Explosions do not move it, so a set on it stays; a
     * hand breaks an empty one ({@link FindSets#mayBreak}).
     */
    public static final Block PLINTH = register(
            "plinth",
            key -> new PlinthBlock(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(2.0F, Blocks.BEDROCK.getExplosionResistance())
                    .sound(SoundType.STONE)
                    .noOcclusion()));

    public static final Item PLINTH_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            ResourceKey.create(Registries.ITEM, id("plinth")),
            new BlockItem(
                    PLINTH,
                    new Item.Properties()
                            .setId(ResourceKey.create(Registries.ITEM, id("plinth")))
                            .useBlockDescriptionPrefix()));

    public static final BlockEntityType<PlinthBlockEntity> PLINTH_ENTITY = Registry.register(
            BuiltInRegistries.BLOCK_ENTITY_TYPE,
            id("plinth"),
            new BlockEntityType<>(PlinthBlockEntity::new, Set.of(PLINTH)));

    /** The vault door: never placed by hand, so no item, and no loot. */
    public static final Block VAULT = register(
            "first_colony_vault",
            key -> new VaultBlock(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(-1.0F, Blocks.BEDROCK.getExplosionResistance())
                    .sound(SoundType.METAL)
                    .noLootTable()));

    private PlinthRegistry() {}

    /** Loads this class, which registers everything above. */
    static void register() {}

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }

    private static Block register(String path, Function<ResourceKey<Block>, Block> factory) {
        ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id(path));
        return Registry.register(BuiltInRegistries.BLOCK, key, factory.apply(key));
    }
}
