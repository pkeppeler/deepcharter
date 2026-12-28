package io.github.pkeppeler.deepcharter.ore;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.function.Function;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * The blocks of the hazard bands (SPEC section 10) and the tags that say how they behave. Lava is vanilla's.
 */
public final class HazardBlocks {
    /** What a gas blast may clear: ordinary rock, ore and gas, and nothing a player built. */
    public static final TagKey<Block> NATURAL_ROCK = tag("natural_rock");
    /**
     * What every blast clears: natural rock, and the Scabs' crust (#931), which is not rock, since a hand opens it at
     * any depth.
     */
    public static final TagKey<Block> BLASTABLE = tag("blastable");
    /**
     * What a pod drill refuses to bore, whatever its hardness. It is pod-only for a hand tool too ({@code HandBreak}).
     */
    public static final TagKey<Block> UNDIGGABLE = tag("undiggable");

    /**
     * Hardness -1, so a hand makes no progress (and {@code HandBreak} refuses every hand tool), and a drill refuses
     * it through {@link #UNDIGGABLE}. Its look follows its layer and a blast ({@link CompanyRockBlock}).
     */
    public static final Block COMPANY_ROCK = registerBlock(
            id("company_rock"),
            key -> new CompanyRockBlock(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(-1.0F, Blocks.BEDROCK.getExplosionResistance())
                    .sound(SoundType.STONE)
                    .noLootTable()));

    /** Looks like stone, which is the point: it vents when it is mined (see {@link GasHazard}). */
    public static final Block GAS_POCKET = registerBlock(
            id("gas_pocket"),
            key -> new Block(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(1.5F, 6.0F)
                    .sound(SoundType.STONE)
                    .noLootTable()));

    private HazardBlocks() {}

    /** Loads the class, which registers the blocks. */
    public static void register() {}

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }

    private static TagKey<Block> tag(String path) {
        return TagKey.create(Registries.BLOCK, id(path));
    }

    static Block registerBlock(Identifier id, Function<ResourceKey<Block>, Block> factory) {
        ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, id);
        Block block = Registry.register(BuiltInRegistries.BLOCK, blockKey, factory.apply(blockKey));
        ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id);
        Registry.register(
                BuiltInRegistries.ITEM,
                itemKey,
                new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
        return block;
    }
}
