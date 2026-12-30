package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.colony.CompanyLamp;
import java.util.Optional;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;

/**
 * Blocks of the layer feature: the breach crust, the rock of layers 1 and 2 with its rubble, layer 1's strata and the
 * relics of its abandoned shafts, and the basalt of layer 3. Their looks (the textures of the rock, the rubble and the
 * basalt's columns) are blockstate variants in the resource pack, written by {@code tools/layer_concepts/make.py}.
 */
public final class LayerBlocks {
    private static final Identifier BREACH_CRUST_ID =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "breach_crust");

    // Bedrock's blast resistance: no vanilla explosion breaks a crust, which only the pod's drill and a creative hand
    // open (#1110).
    // The layer material rule (worldgen/material_rule/layer.json) puts 3 of these at each floor, as LayerTuning says.
    public static final Block BREACH_CRUST = registerBlock(
            BREACH_CRUST_ID,
            key -> new Block(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(5.0F, Blocks.BEDROCK.getExplosionResistance())
                    .pushReaction(PushReaction.IMMOVEABLE)
                    .sound(SoundType.STONE)
                    .noLootTable()));

    /**
     * The grained crust (#746, ADR 0060): crust with a vertical grain that flexes on a slow pulse. It takes the place of the breach crust at a
     * seam or a decoy (#216), so it is as blast-proof and immovable as the breach crust (#1110). The id is permanent. Its name and the
     * messages that explain it are placeholders until the lore session (#12) names them.
     */
    public static final Block GRAINED_CRUST = registerBlock(
            id("grained_crust"),
            key -> new GrainedCrustBlock(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(5.0F, Blocks.BEDROCK.getExplosionResistance())
                    .pushReaction(PushReaction.IMMOVEABLE)
                    .sound(SoundType.STONE)
                    .noLootTable()));

    /**
     * The moss growth that closes an unvisited bore (#974, {@link Overgrowth}). A soft block with no drop: a hand cuts
     * it in seconds, the drill bores it at extra fuel.
     */
    public static final Block OVERGROWTH = registerBlock(
            id("overgrowth"),
            key -> new OvergrowthBlock(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(OvergrowthTuning.DEFAULT.hardness())
                    .sound(SoundType.MOSS)
                    .noLootTable()));

    /**
     * The moss film round the growth (#974, {@link OvergrowthVeneerBlock}): a thin layer on the faces of rock, with no
     * collision, no light cost and no drop, that goes before the fill, spills round a closed mouth and hangs from a
     * roof. It has no item: only {@link Overgrowth} places it. It glows faintly in the dark as a warning: its models
     * set a face {@code light_emission} (the rock does the same), which draws the film brighter while the block's light
     * level stays 0, so it lights nothing.
     */
    public static final Block OVERGROWTH_VENEER = registerBlockOnly(
            id("overgrowth_veneer"),
            key -> new OvergrowthVeneerBlock(BlockBehaviour.Properties.of()
                    .setId(key)
                    .instabreak()
                    .sound(SoundType.MOSS)
                    .noCollision()
                    .noOcclusion()
                    .replaceable()
                    .pushReaction(PushReaction.POPPED)
                    .noLootTable()));

    /**
     * The roof bolt (#987): set in a roof by the bolt driver, it holds the roof round it against a cave-in ({@link CaveIns}). The id is
     * permanent, since a bolt set in the roof stays in a saved world. It has no item: only the driver sets one.
     */
    public static final Block ROOF_BOLT = registerBlockOnly(
            id("roof_bolt"),
            key -> new RoofBoltBlock(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(0.5F, 6.0F)
                    .sound(SoundType.CHAIN)
                    .noCollision()
                    .noOcclusion()
                    .noLootTable()));

    /**
     * A Prospector's caged lamp, shaken loose in the crash of a wreck site (#1678): the Company's lamp ({@link
     * CompanyLamp}), its look and its light, dark at an ordinary site and lit at PROSPECTOR-0002's. Unlike the colony's
     * it breaks, so it never stops a pod, and it has no item and drops nothing: the Company does not part with lamps.
     */
    public static final Block WRECK_LAMP = registerBlockOnly(
            id("wreck_lamp"),
            key -> new CompanyLamp(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(0.5F)
                    .sound(SoundType.LANTERN)
                    .noOcclusion()
                    .noLootTable()));

    /**
     * A torn panel of a Prospector's riveted hull plate, lying on the floor of a wreck site (#1678): the colony's plate
     * by look, but it breaks, so it never stops a pod, and drops nothing.
     */
    public static final Block WRECK_PLATE = registerBlockOnly(
            id("wreck_plate"),
            key -> new Block(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(1.5F, 6.0F)
                    .sound(SoundType.METAL)
                    .noLootTable()));

    /** A bent length of a Prospector's floor grating, in a wreck site (#1678): breakable, as {@link #WRECK_PLATE}. */
    public static final Block WRECK_GRATING = registerBlockOnly(
            id("wreck_grating"),
            key -> new Block(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(1.5F, 6.0F)
                    .sound(SoundType.METAL)
                    .noOcclusion()
                    .noLootTable()));

    /** The rust-brown rock of layer 1, which the layer's noise settings fill the ground with. */
    public static final Block PACKED_SHALE = registerBlock(id("packed_shale"), LayerBlocks::rock);
    /**
     * The olive hardpan of layer 1's Topsoil Claims (#1277), over the packed shale: the campaign's material rule lays
     * it.
     */
    public static final Block HARDPAN = registerBlock(id("hardpan"), LayerBlocks::rock);
    /**
     * The cold black shale of layer 1's Deep Claim (#1277), under the packed shale: the campaign's material rule lays
     * it.
     */
    public static final Block BLACK_SHALE = registerBlock(id("black_shale"), LayerBlocks::rock);
    /** The grey-green rock of layer 2, which the layer's noise settings fill the ground with. */
    public static final Block GREEN_SHALE = registerBlock(id("green_shale"), LayerBlocks::rock);
    /**
     * The dark basalt of layer 3 (#972), which the noise settings fill its ground with and the zone fill turns into ore and hazards: a plain cube,
     * the rock behind the columns that line every face open to the caverns (#504).
     */
    public static final Block BASALT_CORE = registerBlock(id("basalt_core"), LayerBlocks::rock);
    /**
     * The siltstone of layer 4, the Drowned Deep (#2162): rock laid down by water, which the noise settings fill its
     * ground with and the zone fill turns into ore and hazards. Its caverns are flooded.
     */
    public static final Block SILTSTONE = registerBlock(id("siltstone"), LayerBlocks::rock);
    /**
     * The hornfels of layer 5, the Lattice (#2563): fine rock baked hard, which rings when it is struck. The noise
     * settings fill the layer's ground with it, and the zone fill turns it into ore and hazards.
     */
    public static final Block HORNFELS = registerBlock(id("hornfels"), LayerBlocks::rock);
    /** The pale shell of a geode in layer 5 (#2563): the band of stone between the hornfels and the crystal inside. */
    public static final Block CHALCEDONY = registerBlock(id("chalcedony"), LayerBlocks::rock);
    /**
     * The crystal of layer 5 (#2563), grown in blocks: the lining of a geode and the body of a spire. It gives the
     * deep's own light, cold and living, which the layer has in place of lamps.
     */
    public static final Block LATTICE_CRYSTAL = registerBlock(
            id("lattice_crystal"),
            key -> new LatticeCrystalBlock(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(1.5F, 3.0F)
                    .sound(SoundType.AMETHYST)
                    .noOcclusion()
                    .lightLevel(state -> LayerTuning.DEFAULT.crystalLight())
                    .requiresCorrectToolForDrops()));
    /** The crystal a spire grew into open space: one state, so a lining asks of each cell with one comparison. */
    static final BlockState GROWN_CRYSTAL =
            LATTICE_CRYSTAL.defaultBlockState().setValue(LatticeCrystalBlock.GROWN, true);

    /** Points of the crystal on a face of rock or crystal (#2563): they go when what they grew on goes. */
    public static final Block CRYSTAL_CLUSTER = registerBlock(
            id("crystal_cluster"),
            key -> new AmethystClusterBlock(
                    11,
                    12,
                    BlockBehaviour.Properties.of()
                            .setId(key)
                            .strength(0.3F)
                            .sound(SoundType.AMETHYST_CLUSTER)
                            .noOcclusion()
                            .lightLevel(state -> LayerTuning.DEFAULT.clusterLight())
                            .pushReaction(PushReaction.POPPED)));
    /** A thread of crystal that hangs through the wells of the Switchboard and carries pulses of light down (#2563). */
    public static final Block CRYSTAL_THREAD = registerBlock(
            id("crystal_thread"),
            key -> new CrystalThreadBlock(BlockBehaviour.Properties.of()
                    .setId(key)
                    .instabreak()
                    .sound(SoundType.AMETHYST_CLUSTER)
                    .noCollision()
                    .noOcclusion()
                    .lightLevel(CrystalThreadBlock::light)
                    .pushReaction(PushReaction.POPPED)));
    /**
     * The scoria of layer 6, the Magma Belt (#2717): rock that has been lava. The noise settings fill the layer's
     * ground with it, and the zone fill turns it into ore and hazards.
     */
    public static final Block SCORIA = registerBlock(id("scoria"), LayerBlocks::rock);
    /** The wall of an artery in layer 6 (#2717), with lava behind it: {@link ArteryBlock}. */
    public static final Block ARTERY = registerBlock(
            id("artery"),
            key -> new ArteryBlock(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(1.5F, 6.0F)
                    .sound(SoundType.BASALT)
                    .lightLevel(state -> LayerTuning.DEFAULT.arteryLight())
                    .requiresCorrectToolForDrops()));
    /**
     * The phosphorite of layer 7, the Ossuary (#2813): what the Company's survey calls rock that is bone. The noise
     * settings fill the layer's ground with it, and the zone fill turns it into ore and hazards.
     */
    public static final Block PHOSPHORITE = registerBlock(id("phosphorite"), LayerBlocks::rock);
    /** The bone of the ribs that stand out of layer 7's vaults (#2813), its grain along the block's axis. */
    public static final Block VAULT_BONE = registerBlock(id("vault_bone"), LayerBlocks::vaultBone);
    /** The bronze of the figures in layer 7's Old Furnaces (#2813), long cold. */
    public static final Block COLD_BRONZE = registerBlock(id("cold_bronze"), LayerBlocks::coldBronze);
    /** The bronze masks heaped before a furnace of layer 7 (#2813). */
    public static final Block MASK_HEAP = registerBlock(id("mask_heap"), LayerBlocks::rubble);
    /** What the fires of the Old Furnaces left on their walls and floors (#2813). */
    public static final Block HEARTH_SOOT = registerBlock(id("hearth_soot"), LayerBlocks::rock);
    /** An eye in the bone of the Watching Wall (#2813): {@link WatchingEyeBlock}. */
    public static final Block WATCHING_EYE = registerBlock(id("watching_eye"), LayerBlocks::watchingEye);
    /**
     * The columnar basalt of layer 3 (#504): a hexagonal column that lines each face of the basalt open to the caverns
     * ({@link io.github.pkeppeler.deepcharter.layer.gen.AirFaceLiningFeature}). It passes light, and the client
     * draws it and the core as columns before a dark body (ADR 0259).
     */
    public static final Block COLUMNAR_BASALT = registerBlock(
            id("columnar_basalt"),
            key -> new Block(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(1.5F, 6.0F)
                    .sound(SoundType.BASALT)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()));
    /** The cold-glowing fungus of layer 3's floors (#972), its natural light. */
    public static final Block GLOWCAP = registerBlock(
            id("glowcap"),
            key -> new GlowcapBlock(BlockBehaviour.Properties.of()
                    .setId(key)
                    .instabreak()
                    .sound(SoundType.FUNGUS)
                    .noCollision()
                    .noOcclusion()
                    .lightLevel(state -> LayerTuning.DEFAULT.glowcapLight())));
    /** A deep crate (#1653), on the floor of a crate cave in the rock of a layer. */
    public static final CaveCrateBlock CAVE_CRATE = (CaveCrateBlock) registerBlock(
            id("cave_crate"),
            key -> new CaveCrateBlock(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(1.5F, 3.0F)
                    .sound(SoundType.METAL)));

    /**
     * A first-generation miner's lunch pail (#1277), left at the foot of an abandoned shaft of layer 1. It breaks by
     * hand into itself.
     */
    public static final Block LUNCH_PAIL = registerBlock(
            id("lunch_pail"),
            key -> new ClaimRelicBlock(
                    BlockBehaviour.Properties.of()
                            .setId(key)
                            .strength(0.5F)
                            .sound(SoundType.LANTERN)
                            .noOcclusion(),
                    Block.box(4, 0, 4, 12, 8, 12)));
    /**
     * A prayer card (#1277), left leaning in a candle niche of an abandoned shaft of layer 1, among the candle stubs.
     * It is never explained (LORE section 2, faith is quiet). It breaks by hand into itself.
     */
    public static final Block PRAYER_CARD = registerBlock(
            id("prayer_card"),
            key -> new ClaimRelicBlock(
                    BlockBehaviour.Properties.of()
                            .setId(key)
                            .instabreak()
                            .sound(SoundType.WOOL)
                            .noCollision()
                            .noOcclusion(),
                    Block.box(4, 0, 13, 12, 10, 16)));
    /**
     * A kneeling shape at the Badger's shrine in the Quiet (#2164, LORE section 3): a figure on its knees, bowed
     * toward the wreck, grown over with the Quiet's grey. It is never explained. It breaks, so it never stops a pod,
     * and it has no item and drops nothing.
     */
    public static final Block KNEELING_SHAPE = registerBlockOnly(
            id("kneeling_shape"),
            key -> new ClaimRelicBlock(
                    BlockBehaviour.Properties.of()
                            .setId(key)
                            .strength(1.5F, 6.0F)
                            .sound(SoundType.MOSS)
                            .noOcclusion()
                            .noLootTable(),
                    Block.box(3, 0, 2, 13, 15, 15)));
    /**
     * A drowned pod of Convoy Nine (#2550). The lamp it burns lights the water round it. Nothing breaks it, and it has
     * no item.
     */
    public static final Block DROWNED_POD = registerBlockOnly(
            id("drowned_pod"),
            key -> new DrownedPodBlock(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(-1.0F, Blocks.BEDROCK.getExplosionResistance())
                    .sound(SoundType.METAL)
                    .lightLevel(state -> state.getValue(DrownedPodBlock.PART) == DrownedPodBlock.Part.HULL ? 9 : 0)
                    .noOcclusion()
                    .noLootTable()));
    /** The Basin's Lymphium node (#2550), which gives the item and is never used up. It has no item of its own. */
    public static final Block LYMPHIUM_NODE = registerBlockOnly(
            id("lymphium_node"),
            key -> new LymphiumNodeBlock(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(-1.0F, Blocks.BEDROCK.getExplosionResistance())
                    .sound(SoundType.HONEY_BLOCK)
                    .lightLevel(state -> 11)
                    .noOcclusion()
                    .noLootTable()));
    /** The Nervium node in the Great Listener's lair (#929), which gives the item. It has no item of its own. */
    public static final Block NERVIUM_NODE = registerBlockOnly(
            id("nervium_node"),
            key -> new NerviumNodeBlock(BlockBehaviour.Properties.of()
                    .setId(key)
                    .strength(-1.0F, Blocks.BEDROCK.getExplosionResistance())
                    .sound(SoundType.AMETHYST)
                    .lightLevel(state -> 11)
                    .noOcclusion()
                    .noLootTable()));
    /** Broken rock of layer 1, for the rubble heaps of its formation. */
    public static final Block PACKED_SHALE_RUBBLE = registerBlock(id("packed_shale_rubble"), LayerBlocks::rubble);
    /** Broken rock of layer 2, for the rubble heaps of its formation. */
    public static final Block GREEN_SHALE_RUBBLE = registerBlock(id("green_shale_rubble"), LayerBlocks::rubble);

    private LayerBlocks() {}

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }

    /** Vanilla stone's strength and sound: the rock is the ground the pod drills and a hand mines, and only its look is the layer's. */
    private static Block rock(ResourceKey<Block> key) {
        return stone(key, 1.5F);
    }

    private static Block coldBronze(ResourceKey<Block> key) {
        return new ColdBronzeBlock(BlockBehaviour.Properties.of()
                .setId(key)
                .strength(1.5F, 6.0F)
                .sound(SoundType.STONE)
                .requiresCorrectToolForDrops());
    }

    private static Block vaultBone(ResourceKey<Block> key) {
        return new RotatedPillarBlock(BlockBehaviour.Properties.of()
                .setId(key)
                .strength(1.5F, 6.0F)
                .sound(SoundType.BONE_BLOCK)
                .requiresCorrectToolForDrops());
    }

    private static Block watchingEye(ResourceKey<Block> key) {
        return new WatchingEyeBlock(BlockBehaviour.Properties.of()
                .setId(key)
                .strength(1.5F, 6.0F)
                .sound(SoundType.BONE_BLOCK)
                .requiresCorrectToolForDrops());
    }

    private static Block rubble(ResourceKey<Block> key) {
        return stone(key, 2.0F);
    }

    private static Block stone(ResourceKey<Block> key, float destroyTime) {
        return new Block(BlockBehaviour.Properties.of()
                .setId(key)
                .strength(destroyTime, 6.0F)
                .sound(SoundType.STONE)
                .requiresCorrectToolForDrops());
    }

    /** The rock that a layer's noise settings fill the ground with, and that the zone fill (ADR 0015) turns into ore and hazards. */
    public static final TagKey<Block> GROUND = TagKey.create(Registries.BLOCK, id("layer_ground"));

    /**
     * The ground of the layer that holds height {@code y} in {@code level}, for a room that is sealed or filled there: the layer's own rock,
     * so that no block of vanilla stone shows in it. Anywhere else (the surface, unbuilt depth, a test's level) it is vanilla stone.
     */
    public static Block groundOf(Level level, int y) {
        return layerGroundOf(level, y).orElse(Blocks.STONE);
    }

    /**
     * The rock of the layer that holds height {@code y} in {@code level}, and in the campaign world's layer 1 the rock
     * of the zone's stratum ({@link #stratum}; a layer dimension has no strata); empty where there is no layer (the
     * surface, unbuilt depth, a test's level). Fails for a layer with no rock block yet.
     */
    public static Optional<Block> layerGroundOf(Level level, int y) {
        return LayerChain.layerAt(level, y)
                .map(band -> LayerChain.isCampaign(level) ? stratum(band, y) : layerGround(band.layer()));
    }

    /**
     * Rows under each zone edge of layer 1 where the centre of the contact between its strata lies before the contour
     * noise and the surface depth move it (#1277). {@code worldgen/material_rule/claim_strata.json} lays the same
     * contacts and rocks, which {@code ClaimFeaturesTest} holds to {@link #stratum}.
     */
    public static final int CLAIM_CONTACT_UNDER_EDGE = 6;

    /**
     * Rows of the long gradient at each of layer 1's two zone contacts (#1551), centred on the contact: the lower
     * rock's share rises from 0 to 1 over them. It is the height of a zone, so the two gradients lie end to end and the
     * rock is changing all the way from the hardpan's gradient to the black shale's.
     */
    public static final int CLAIM_GRADIENT_LENGTH = 64;

    /** Rows over layer 1's floor where the centre of the short gradient into layer 2's rock lies (#1551). */
    public static final int CLAIM_FLOOR_CONTACT_OVER_FLOOR = 11;

    /**
     * The rock at height {@code y} of {@code band} in the campaign world: in layer 1 Topsoil Claims' hardpan, Stone
     * Benches' packed shale, Deep Claim's black shale and, in the rows over its floor, layer 2's green shale, split at
     * the centres of the strata's contacts before the noise moves them (#1277); in every other layer
     * {@link #layerGround(int)}. The rule blends the rocks over a gradient round each contact (#1551), so within half
     * of it of a contact this names the rock that is likelier, not always the block there;
     * {@code StrataRule#possibleAt} names the rocks a row can hold.
     */
    public static Block stratum(LayerChain.Band band, int y) {
        if (band.layer() != 1) {
            return layerGround(band.layer());
        }
        if (y >= Zones.span(band, 0).low() - CLAIM_CONTACT_UNDER_EDGE) {
            return HARDPAN;
        }
        if (y >= Zones.span(band, 1).low() - CLAIM_CONTACT_UNDER_EDGE) {
            return PACKED_SHALE;
        }
        return y >= band.minY() + CLAIM_FLOOR_CONTACT_OVER_FLOOR ? BLACK_SHALE : GREEN_SHALE;
    }

    /**
     * The rock a block placed against {@code against} in {@code level} at height {@code y} sits in: the layer rock it
     * is set against when that is the layer's ground (so an ore set in a wall near a strata contact takes the wall's
     * rock), else {@link #layerGroundOf}.
     */
    public static Optional<Block> placedGroundOf(Level level, BlockPos against, int y) {
        Optional<Block> ground = layerGroundOf(level, y);
        BlockState wall = level.getBlockState(against);
        return ground.isPresent() && wall.is(GROUND) ? Optional.of(wall.getBlock()) : ground;
    }

    /** The rock of layer {@code layer}, counted from 1; fails for a layer with no rock block yet. */
    public static Block layerGround(int layer) {
        return switch (layer) {
            case 1 -> PACKED_SHALE;
            case 2 -> GREEN_SHALE;
            case 3 -> BASALT_CORE;
            case 4 -> SILTSTONE;
            case 5 -> HORNFELS;
            case 6 -> SCORIA;
            case 7 -> PHOSPHORITE;
            default -> throw new IllegalStateException("Layer " + layer + " has no rock block yet");
        };
    }

    /** Loads the class, which registers the blocks. */
    public static void register() {}

    private static Block registerBlockOnly(Identifier id, Function<ResourceKey<Block>, Block> factory) {
        ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, id);
        return Registry.register(BuiltInRegistries.BLOCK, blockKey, factory.apply(blockKey));
    }

    private static Block registerBlock(Identifier id, Function<ResourceKey<Block>, Block> factory) {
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
