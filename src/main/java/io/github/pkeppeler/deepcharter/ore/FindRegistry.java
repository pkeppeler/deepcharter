package io.github.pkeppeler.deepcharter.ore;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * Registers the finds (#1659): an item for each {@link Find}, and for each {@link FindKind} the block in the rock that
 * holds one. A find block is an {@link OreBlock}, so it sits in its host rock as an ore does and a zone fill places it
 * from the ore list of its fill; it is not in {@code #c:ores}, so nothing that reads ore takes it for one.
 */
public final class FindRegistry {
    /** Every find block: the scanner glints at one from tier 2 and names its kind from tier 3. */
    public static final TagKey<Block> FINDS =
            TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "finds"));

    private static final Map<Find, Item> ITEMS = new EnumMap<>(Find.class);
    private static final Map<FindKind, OreBlock> BLOCKS = new EnumMap<>(FindKind.class);

    static {
        for (Find find : Find.values()) {
            ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, find.itemId());
            ITEMS.put(
                    find,
                    Registry.register(
                            BuiltInRegistries.ITEM,
                            key,
                            new FindItem(find, new Item.Properties().setId(key).stacksTo(1))));
        }
        for (FindKind kind : FindKind.values()) {
            ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, kind.blockId());
            OreBlock block = Registry.register(
                    BuiltInRegistries.BLOCK,
                    blockKey,
                    new OreBlock(BlockBehaviour.Properties.of()
                            .setId(blockKey)
                            .strength(3.0F, 3.0F)
                            .sound(SoundType.STONE)));
            BLOCKS.put(kind, block);
            ResourceKey<Item> blockItemKey = ResourceKey.create(Registries.ITEM, kind.blockId());
            Registry.register(
                    BuiltInRegistries.ITEM,
                    blockItemKey,
                    new BlockItem(
                            block, new Item.Properties().setId(blockItemKey).useBlockDescriptionPrefix()));
        }
    }

    private FindRegistry() {}

    /** Loads the class, which registers everything. */
    static void register() {}

    public static Item item(Find find) {
        return Objects.requireNonNull(ITEMS.get(find), () -> "no item registered for find " + find);
    }

    /** A new stack of one find. */
    public static ItemStack stack(Find find) {
        return new ItemStack(item(find));
    }

    public static OreBlock block(FindKind kind) {
        return Objects.requireNonNull(BLOCKS.get(kind), () -> "no block registered for find kind " + kind);
    }

    /** The kind of find a block holds, if it is a find block. */
    public static Optional<FindKind> kindOf(Block block) {
        for (Map.Entry<FindKind, OreBlock> entry : BLOCKS.entrySet()) {
            if (entry.getValue() == block) {
                return Optional.of(entry.getKey());
            }
        }
        return Optional.empty();
    }

    /** The find a stack holds, if it is one. */
    public static Optional<Find> findOf(ItemStack stack) {
        return stack.getItem() instanceof FindItem item ? Optional.of(item.find()) : Optional.empty();
    }

    /**
     * One of {@code kind}'s finds at random, as a block of it gives when it is drilled (its loot table gives the same).
     */
    public static ItemStack roll(FindKind kind, RandomSource random) {
        List<Find> finds = Find.of(kind);
        return stack(finds.get(random.nextInt(finds.size())));
    }
}
