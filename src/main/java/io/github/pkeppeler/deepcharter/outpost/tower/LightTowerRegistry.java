package io.github.pkeppeler.deepcharter.outpost.tower;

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
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/**
 * Registers the light tower (#1614): its two-high block, its item and block entity, and the glow it fills its light
 * with.
 */
public final class LightTowerRegistry {
    /** The tower: a footing and fuel housing below, the lamp above, which lights while it burns. */
    public static final Block LIGHT_TOWER = register(
            "light_tower",
            key -> new LightTowerBlock(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(3.5F, 6.0F)
                    .sound(SoundType.LANTERN)
                    .noOcclusion()
                    .lightLevel(state -> state.getValue(BlockStateProperties.LIT)
                                    && state.getValue(LightTowerBlock.HALF) == DoubleBlockHalf.UPPER
                            ? LightTowerTuning.DEFAULT.glowLevel()
                            : 0)));

    public static final Item LIGHT_TOWER_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            ResourceKey.create(Registries.ITEM, id("light_tower")),
            new BlockItem(
                    LIGHT_TOWER,
                    new Item.Properties()
                            .setId(ResourceKey.create(Registries.ITEM, id("light_tower")))
                            .stacksTo(1)
                            .useBlockDescriptionPrefix()));

    public static final BlockEntityType<LightTowerBlockEntity> LIGHT_TOWER_ENTITY = Registry.register(
            BuiltInRegistries.BLOCK_ENTITY_TYPE,
            id("light_tower"),
            new BlockEntityType<>(LightTowerBlockEntity::new, Set.of(LIGHT_TOWER)));

    /** A cell of a tower's light: no item, nothing to see, and no loot ({@link TowerGlowBlock}). */
    public static final Block TOWER_GLOW = register(
            "tower_glow",
            key -> new TowerGlowBlock(BlockBehaviour.Properties.of().setId(key)));

    private LightTowerRegistry() {}

    /** Loads this class, which registers everything above. */
    public static void register() {}

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }

    private static Block register(String path, Function<ResourceKey<Block>, Block> factory) {
        ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id(path));
        return Registry.register(BuiltInRegistries.BLOCK, key, factory.apply(key));
    }
}
