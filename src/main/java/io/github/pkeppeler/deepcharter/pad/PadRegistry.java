package io.github.pkeppeler.deepcharter.pad;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;

/** The pad plate and the Hoist House's terminal. */
public final class PadRegistry {
    private static final Identifier PLATE_ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pad_plate");

    /** The plate a charter sets down in its outpost's hall ({@link PadPlates}). */
    public static final Block PLATE = plate();

    public static final Item PLATE_ITEM = item();

    /** The terminal inside the Hoist House, which sells plates and sends a person on foot. */
    public static final TerminalType HOIST_HOUSE =
            TerminalTypes.register(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hoist_house"));

    private PadRegistry() {}

    /** Loads the class, which registers the block, the item and the terminal. */
    public static void register() {}

    private static Block plate() {
        ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, PLATE_ID);
        // Hard to blow up, never pushed: it goes only by its charter's hand (PadPlates).
        return Registry.register(
                BuiltInRegistries.BLOCK,
                key,
                new PadBlock(BlockBehaviour.Properties.of()
                        .setId(key)
                        .strength(2.0F, 1200.0F)
                        .sound(SoundType.METAL)
                        .noOcclusion()
                        .noCollision()
                        // Lava and water do not wash it away.
                        .forceSolidOn()
                        .pushReaction(PushReaction.IMMOVEABLE)));
    }

    private static Item item() {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, PLATE_ID);
        return Registry.register(
                BuiltInRegistries.ITEM,
                key,
                new PadItem(
                        PLATE,
                        new Item.Properties()
                                .setId(key)
                                .useBlockDescriptionPrefix()
                                .stacksTo(1)));
    }
}
