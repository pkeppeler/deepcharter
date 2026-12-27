package io.github.pkeppeler.deepcharter.surface;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import net.fabricmc.fabric.api.registry.FlammableBlockRegistry;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.ColorRGBA;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.storage.loot.providers.number.ints.ContextIntProviders;

/**
 * The blocks of the surface. The surface material rule ({@code worldgen/material_rule/surface.json}) places the ground; the surface features
 * ({@code worldgen/placed_feature/salvage_litter.json} and {@code fungal_stalks.json}) place the crates and the stalks. Their
 * looks are blockstate variants in the resource pack: how many textures a block has is data, not code.
 */
public final class SurfaceBlocks {
    /**
     * A salvage crate's cache (#1653): 0 for one on the surface or placed by a player, else the layer whose deep crate
     * table it adds to its roll. Worldgen sets it where it leaves a crate underground (layer 1's caches and claim
     * shafts).
     */
    public static final IntegerProperty CACHE = IntegerProperty.create("cache", 0, 3);

    /** How long stalk planks, salvage timber, and the pieces that are as thick as they are, take to break. */
    static final float PLANKS_STRENGTH = 1.5F;

    /** What a blast must beat to break them. */
    static final float PLANKS_RESISTANCE = 3.0F;

    /** Loose plains topsoil: it falls like sand when nothing holds it (#836). The packed layer and the rock under it do not. */
    public static final Block REGOLITH = registerRegolith("regolith", 0x94482F);

    /** The packed layer under the topsoil. */
    public static final Block REGOLITH_PACKED = registerBlock(
            id("regolith_packed"),
            key -> new Block(
                    BlockBehaviour.Properties.of().setId(key).strength(0.8F).sound(SoundType.GRAVEL)));

    /** Mesa topsoil: loose regolith of another colour, so it falls as the plains' does (#1588). */
    public static final Block OCHRE_REGOLITH = registerRegolith("ochre_regolith", 0xBF8E54);

    /** The rust-red rock under the packed layer, down to where vanilla stone starts. */
    public static final Block REGOLITH_ROCK = registerBlock(
            id("regolith_rock"),
            key -> new Block(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(1.5F, 6.0F)
                    .sound(SoundType.STONE)));

    /** Black basalt outcrops. */
    public static final Block BASALT_OUTCROP = registerBlock(
            id("basalt_outcrop"),
            key -> new Block(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(2.0F, 6.0F)
                    .sound(SoundType.BASALT)));

    /**
     * A Company salvage crate: scattered round the colony, it breaks into wood, cloth and scrap. The ore processor presses more from a
     * pod's spoil (#470), so its item is held here.
     */
    public static final Block SALVAGE_CRATE = registerWoodBlock(
            id("salvage_crate"),
            key -> new SalvageCrateBlock(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(1.2F)
                    .sound(SoundType.WOOD)
                    .noOcclusion()));

    /**
     * The Company's own dark wood in boards (#472): a broken crate's, and the planks of the mine's timbering. It burns
     * from fire as planks do, but lava does not light it: the Kells' shaft stands timber over its lava, in worlds
     * already drawn too, and would burn by itself (#2630).
     */
    public static final Block SALVAGE_TIMBER = registerWoodBlock(
            id("salvage_timber"),
            key -> new Block(BlockBehaviour.Properties.of()
                    .setId(key)
                    .mapColor(MapColor.WOOD)
                    .instrument(NoteBlockInstrument.BASS)
                    .strength(PLANKS_STRENGTH, PLANKS_RESISTANCE)
                    .sound(SoundType.WOOD)));

    /** The same wood as a beam that lies or stands on its axis (#2443): the uprights of the mine's rail line. */
    public static final Block TIMBER_BEAM = registerWoodBlock(
            id("timber_beam"),
            key -> new RotatedPillarBlock(BlockBehaviour.Properties.of()
                    .setId(key)
                    // The cut end and the side of oak's log.
                    .mapColor(state -> state.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y
                            ? MapColor.WOOD
                            : MapColor.PODZOL)
                    .instrument(NoteBlockInstrument.BASS)
                    .strength(2.0F)
                    .sound(SoundType.WOOD)));

    /** The same wood as a slim prop, a fence to all that reads one (#2443): the uprights of its galleries. */
    public static final Block TIMBER_POST = registerWoodBlock(
            id("timber_post"),
            key -> new FenceBlock(BlockBehaviour.Properties.of()
                    .setId(key)
                    .mapColor(MapColor.WOOD)
                    .instrument(NoteBlockInstrument.BASS)
                    .strength(PLANKS_STRENGTH, PLANKS_RESISTANCE)
                    .forceSolidOn()
                    .sound(SoundType.WOOD)));

    // The rest of the bootstrap's blocks (art direction section 11).

    /** A pale fungal stalk, grown in craters and caves: the stand-in for a log. */
    public static final Block FUNGAL_STALK;

    /** The thick trunk of a great stalk: a full cube of the stalk's own bark and end looks, that drops a stalk. */
    public static final Block GREAT_STALK;

    /** The cap of a great stalk: a full cube of the stalk's own shelf look, that drops a stalk. */
    public static final Block GREAT_STALK_CAP;

    /** Planks pressed from stalk: any recipe that takes planks takes them. */
    public static final Block STALK_PLANKS;

    // Assigned here and not where they are declared, so the blocks keep the order they are registered in.
    static {
        FUNGAL_STALK = registerWoodBlock(
                id("fungal_stalk"),
                key -> new FungalStalkBlock(BlockBehaviour.Properties.of()
                        .setId(key)
                        .strength(1.0F)
                        .sound(SoundType.STEM)
                        .noOcclusion()));
        GREAT_STALK = registerWoodBlock(
                id("great_stalk"),
                key -> new GreatStalkBlock(
                        BlockBehaviour.Properties.of().setId(key).strength(1.5F).sound(SoundType.STEM), false));
        GREAT_STALK_CAP = registerWoodBlock(
                id("great_stalk_cap"),
                key -> new GreatStalkBlock(
                        BlockBehaviour.Properties.of().setId(key).strength(1.0F).sound(SoundType.FUNGUS), true));
        STALK_PLANKS = registerWoodBlock(
                id("stalk_planks"),
                key -> new Block(BlockBehaviour.Properties.of()
                        .setId(key)
                        .mapColor(MapColor.WOOD)
                        .instrument(NoteBlockInstrument.BASS)
                        .strength(PLANKS_STRENGTH, PLANKS_RESISTANCE)
                        .sound(SoundType.WOOD)
                        .ignitedByLava()));
        StalkPieces.register(STALK_PLANKS);
        catchesAsPlanks(STALK_PLANKS);
        catchesAsPlanks(SALVAGE_TIMBER);
    }

    private SurfaceBlocks() {}

    /** Fire takes {@code block} as it takes vanilla's planks, stairs, slabs, fences and gates (#2630). */
    static void catchesAsPlanks(Block block) {
        FlammableBlockRegistry.getDefaultInstance().add(block, 5, 20);
    }

    /** Loads the class, which registers the blocks. */
    public static void register() {}

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }

    /**
     * Loose regolith of one colour, named {@code regolith} or {@code <colour>_regolith}. Every colour falls (#1588):
     * falling is a property of loose regolith, not of one colour, so a new colour registers here and falls with no
     * other code. {@code RegolithFallTest} fails any block of ours named for regolith that is not made here, bar the
     * packed layer and the rock, which hold. The {@code dust} is the average colour of the block's textures.
     */
    private static Block registerRegolith(String path, int dust) {
        return registerBlock(
                id(path),
                key -> new RegolithBlock(
                        new ColorRGBA(dust),
                        BlockBehaviour.Properties.of().setId(key).strength(0.5F).sound(SoundType.GRAVEL)));
    }

    private static Block registerBlock(Identifier id, Function<ResourceKey<Block>, Block> factory) {
        return register(id, factory, properties -> properties);
    }

    /** A block whose item burns in a furnace as any wood does: the cooking time of a wooden block, from the game's own data. */
    private static Block registerWoodBlock(Identifier id, Function<ResourceKey<Block>, Block> factory) {
        return register(
                id, factory, properties -> properties.cookingFuel(ContextIntProviders.COOKING_TIME_WOOD_BLOCKS));
    }

    private static Block register(
            Identifier id, Function<ResourceKey<Block>, Block> factory, UnaryOperator<Item.Properties> item) {
        ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, id);
        Block block = Registry.register(BuiltInRegistries.BLOCK, blockKey, factory.apply(blockKey));
        ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id);
        Registry.register(
                BuiltInRegistries.ITEM,
                itemKey,
                new BlockItem(
                        block, item.apply(new Item.Properties().setId(itemKey).useBlockDescriptionPrefix())));
        return block;
    }
}
