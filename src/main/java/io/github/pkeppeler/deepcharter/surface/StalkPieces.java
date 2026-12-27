package io.github.pkeppeler.deepcharter.surface;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.fabricmc.fabric.api.object.builder.v1.block.type.BlockSetTypeBuilder;
import net.fabricmc.fabric.api.object.builder.v1.block.type.WoodTypeBuilder;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DoubleHighBlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.StandingAndWallBlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.PressurePlateBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.BlockEntityTypes;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.block.state.properties.WoodType;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.storage.loot.providers.number.ints.ContextIntProvider;
import net.minecraft.world.level.storage.loot.providers.number.ints.ContextIntProviders;

/**
 * The building pieces vanilla makes from one named wood, made of stalk planks (#2270): sign, door, trapdoor, fence,
 * fence gate, stairs, slab, button and pressure plate. Each is vanilla's own block class with oak's numbers, but the
 * strength of the stairs, slab, fence and gate is the planks' own. Like the planks and oak they light from lava and
 * show as wood on a map and a note block. {@code StalkPiecesTest} fails when oak has a piece that stalk has not.
 * Their ids are permanent.
 */
final class StalkPieces {
    private static final BlockSetType SET = new BlockSetTypeBuilder().register(id("stalk"));
    /** Its id also names the sign's edit screen texture, {@code textures/gui/signs/stalk.png}. */
    private static final WoodType WOOD = new WoodTypeBuilder().register(id("stalk"), SET);

    /** Ticks a wooden button stays pressed, as vanilla's do. */
    private static final int BUTTON_TICKS = 30;

    private StalkPieces() {}

    /** Registers the pieces of {@code planks}. */
    static void register(Block planks) {
        SurfaceBlocks.catchesAsPlanks(
                piece("stalk_stairs", asPlanks(), of -> new StairBlock(planks.defaultBlockState(), of), blockFuel()));
        SurfaceBlocks.catchesAsPlanks(
                piece("stalk_slab", asPlanks(), SlabBlock::new, fuel(ContextIntProviders.COOKING_TIME_WOOD_SLABS)));
        SurfaceBlocks.catchesAsPlanks(piece("stalk_fence", asPlanks().forceSolidOn(), FenceBlock::new, blockFuel()));
        SurfaceBlocks.catchesAsPlanks(
                piece("stalk_fence_gate", asPlanks().forceSolidOn(), of -> new FenceGateBlock(WOOD, of), blockFuel()));
        piece(
                "stalk_door",
                wood().strength(3.0F).noOcclusion().pushReaction(PushReaction.POPPED),
                of -> new DoorBlock(SET, of),
                fuel(ContextIntProviders.COOKING_TIME_WOOD_ITEMS_LARGE),
                DoubleHighBlockItem::new);
        piece(
                "stalk_trapdoor",
                wood().strength(3.0F).noOcclusion().isValidSpawn((state, level, pos, type) -> false),
                of -> new TrapDoorBlock(SET, of),
                blockFuel());
        piece(
                "stalk_pressure_plate",
                wood().strength(0.5F).forceSolidOn().noCollision().pushReaction(PushReaction.POPPED),
                of -> new PressurePlateBlock(SET, of),
                blockFuel());
        piece(
                "stalk_button",
                // A button is not wood to fire, a map or a note block: vanilla's buttons are none of them.
                BlockBehaviour.Properties.of()
                        .sound(SoundType.WOOD)
                        .strength(0.5F)
                        .noCollision()
                        .pushReaction(PushReaction.POPPED),
                of -> new ButtonBlock(SET, BUTTON_TICKS, of),
                fuel(ContextIntProviders.COOKING_TIME_WOOD_ITEMS_EXTRA_SMALL));
        registerSign();
    }

    /** The sign is two blocks, one that stands and one on a wall, and one item that places either. */
    private static void registerSign() {
        Block standing = block("stalk_sign", signWood(), of -> new StandingSignBlock(WOOD, of));
        // The wall sign has no item: it drops and is named as the standing one.
        Block wall = block(
                "stalk_wall_sign",
                signWood().overrideLootTable(standing.getLootTable()).overrideDescription(standing.getDescriptionId()),
                of -> new WallSignBlock(WOOD, of));
        BlockEntityTypes.SIGN.addValidBlock(standing);
        BlockEntityTypes.SIGN.addValidBlock(wall);
        item(
                "stalk_sign",
                standing,
                fuel(ContextIntProviders.COOKING_TIME_WOOD_ITEMS_LARGE)
                        .stacksTo(16)
                        .signText(),
                (block, properties) -> new StandingAndWallBlockItem(block, wall, Direction.DOWN, properties));
    }

    private static BlockBehaviour.Properties wood() {
        return BlockBehaviour.Properties.of()
                .mapColor(MapColor.WOOD)
                .instrument(NoteBlockInstrument.BASS)
                .sound(SoundType.WOOD)
                .ignitedByLava();
    }

    private static BlockBehaviour.Properties asPlanks() {
        return wood().strength(SurfaceBlocks.PLANKS_STRENGTH, SurfaceBlocks.PLANKS_RESISTANCE);
    }

    private static BlockBehaviour.Properties signWood() {
        return wood().strength(1.0F).forceSolidOn().noCollision();
    }

    private static Item.Properties fuel(ResourceKey<ContextIntProvider> time) {
        return new Item.Properties().cookingFuel(time);
    }

    private static Item.Properties blockFuel() {
        return fuel(ContextIntProviders.COOKING_TIME_WOOD_BLOCKS);
    }

    private static Block piece(
            String path,
            BlockBehaviour.Properties properties,
            Function<BlockBehaviour.Properties, Block> factory,
            Item.Properties item) {
        return piece(path, properties, factory, item, BlockItem::new);
    }

    private static Block piece(
            String path,
            BlockBehaviour.Properties properties,
            Function<BlockBehaviour.Properties, Block> factory,
            Item.Properties item,
            BiFunction<Block, Item.Properties, Item> itemFactory) {
        Block made = block(path, properties, factory);
        item(path, made, item, itemFactory);
        return made;
    }

    private static Block block(
            String path, BlockBehaviour.Properties properties, Function<BlockBehaviour.Properties, Block> factory) {
        ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id(path));
        return Registry.register(BuiltInRegistries.BLOCK, key, factory.apply(properties.setId(key)));
    }

    private static void item(
            String path, Block block, Item.Properties properties, BiFunction<Block, Item.Properties, Item> factory) {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id(path));
        Registry.register(
                BuiltInRegistries.ITEM,
                key,
                factory.apply(block, properties.setId(key).useBlockDescriptionPrefix()));
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }
}
