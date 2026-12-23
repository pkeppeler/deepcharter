package io.github.pkeppeler.deepcharter.ore;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import java.util.List;
import net.fabricmc.fabric.api.item.v1.DefaultItemComponentEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * Slag brick (#313), the lining of a bore. The ore processor fuses a pod's spoil into it, and a seated pilot places it round the
 * pod's slab. It is a plain full block, so lava neither flows into it nor replaces it. The rock a drill keeps as spoil is the
 * blocks in {@link #WASTE_ROCK}, which is data.
 */
public final class SlagBrick {
    /** The blocks a drill keeps as spoil when it bores them: stone and dirt. Ore is cargo, and a gas pocket vents. */
    public static final TagKey<Block> WASTE_ROCK =
            TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "waste_rock"));

    public static final Block BLOCK = HazardBlocks.registerBlock(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "slag_brick"),
            key -> new Block(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(2.0F, 12.0F)
                    .sound(SoundType.DEEPSLATE_BRICKS)));

    private SlagBrick() {}

    /**
     * The items of the {@link #WASTE_ROCK} blocks, which weigh in a pack what they weigh in the hopper (#2274). An
     * item's components are set before any tag is read, so they are named here; {@code PodStoresTest} fails a block of
     * the tag that is missing.
     */
    private static final List<String> ROCK_ITEMS = List.of(
            "minecraft:stone",
            "minecraft:granite",
            "minecraft:diorite",
            "minecraft:andesite",
            "minecraft:tuff",
            "minecraft:deepslate",
            "minecraft:dirt",
            "minecraft:coarse_dirt",
            "minecraft:rooted_dirt",
            "deepcharter:packed_shale",
            "deepcharter:hardpan",
            "deepcharter:black_shale",
            "deepcharter:green_shale",
            "deepcharter:packed_shale_rubble",
            "deepcharter:green_shale_rubble",
            "deepcharter:basalt_core",
            "deepcharter:siltstone",
            "deepcharter:columnar_basalt");

    /** Loads the class, which registers the block and its item, and gives mined rock its weight. */
    public static void register() {
        CargoWeight weight = new CargoWeight(PodLiningTuning.DEFAULT.spoilMass());
        DefaultItemComponentEvents.MODIFY.register(context -> ROCK_ITEMS.forEach(id -> context.modify(
                BuiltInRegistries.ITEM.getValue(Identifier.parse(id)),
                builder -> builder.set(OreRegistry.CARGO_WEIGHT, weight))));
    }

    public static Item item() {
        return BLOCK.asItem();
    }

    /** Whether {@code stack} is mined rock: the block item of a {@link #WASTE_ROCK} block. Both sides. */
    public static boolean isWasteRock(ItemStack stack) {
        return stack.getItem() instanceof BlockItem block
                && block.getBlock().defaultBlockState().is(WASTE_ROCK);
    }
}
