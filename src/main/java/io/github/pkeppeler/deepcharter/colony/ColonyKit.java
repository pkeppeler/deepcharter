package io.github.pkeppeler.deepcharter.colony;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The colony kit: the Company's building materials, from riveted plate to sodium lamps and ore cars, that the colony's structure
 * pieces are built from (tools/colony/town.py, placed by {@link ColonyBuilder}). It holds only what the colony uses. Their models,
 * blockstates and sign tiles are written by tools/colony/build.py and their textures by tools/textures/texgen.py. Like the Conduit
 * they are Company property: unbreakable in survival ({@link ColonyBlocks#register}).
 */
public final class ColonyKit {
    public static final Block RIVETED_PLATE = cube("riveted_plate", SoundType.METAL);
    public static final Block RIVETED_PLATE_RED = cube("riveted_plate_red", SoundType.METAL);
    public static final Block HAZARD_BAND = cube("hazard_band", SoundType.METAL);
    public static final Block CONCRETE_FOOTING = cube("concrete_footing", SoundType.STONE);
    public static final Block BRASS_TRIM = cube("brass_trim", SoundType.METAL);
    /** Open steel grating: a full block that lets the light and the view through. */
    public static final Block GRATING =
            ColonyBlocks.register("grating", SoundType.METAL, properties -> new Block(properties.noOcclusion()));

    /** A real window: clear panes in a frame, so the view and the light of the room behind it come through. */
    public static final Block WINDOW_GLASS = ColonyBlocks.register(
            "window_glass",
            SoundType.GLASS,
            properties -> new KitFacingBlock(properties.noOcclusion(), Block.box(0, 0, 0, 16, 16, 16)));

    public static final Block FURNACE_HATCH =
            light("furnace_hatch", SoundType.METAL, 9, Block.box(0, 0, 0, 16, 16, 16));
    public static final Block GAUGE_PANEL = light("gauge_panel", SoundType.METAL, 3, Block.box(0, 0, 0, 16, 16, 16));

    public static final Block WALL_LAMP = light("wall_lamp", SoundType.LANTERN, 14, Block.box(5, 2, 4, 11, 12, 16));
    public static final Block FLOODLIGHT = light("floodlight", SoundType.LANTERN, 15, Block.box(3, 0, 3, 13, 13, 13));
    public static final Block RAILING = facing("railing", SoundType.METAL, Block.box(0, 0, 0, 16, 16, 2));
    /** Climbable, by the {@code minecraft:climbable} tag. */
    public static final Block STEEL_LADDER = facing("steel_ladder", SoundType.METAL, Block.box(1, 0, 13, 15, 16, 16));

    public static final Block BRACE = facing("brace", SoundType.METAL, Block.box(4, 4, 4, 12, 12, 12));

    /** Hazard paint that glows of itself and gives no light: the west gate's posts. */
    public static final Block LUME_BAND = cube("lume_band", SoundType.METAL);
    /** The gate breaker ({@link BreakerBlock}). */
    public static final Block BREAKER = ColonyBlocks.register(
            "breaker",
            SoundType.METAL,
            properties -> new BreakerBlock(properties.noOcclusion(), Block.box(1, 0, 6, 15, 16, 15)));
    /** The fuse box beside it ({@link FuseRackBlock}). */
    public static final Block FUSE_RACK = ColonyBlocks.register(
            "fuse_rack",
            SoundType.METAL,
            properties -> new FuseRackBlock(properties.noOcclusion(), Block.box(1, 0, 3, 15, 11, 13)));
    /** The broken-down hauler's toolbox on the Haul Road ({@link HaulerLockerBlock}). */
    public static final Block HAULER_LOCKER = ColonyBlocks.register(
            "hauler_locker",
            SoundType.METAL,
            properties -> new HaulerLockerBlock(properties.noOcclusion(), Block.box(0, 0, 2, 16, 13, 15)));

    /** The roller shutter in a shut building's doorway ({@link ShutterBlock}). */
    public static final Block SHUTTER = ColonyBlocks.register(
            "shutter",
            SoundType.METAL,
            properties -> new ShutterBlock(properties.noOcclusion(), Block.box(0, 0, 6, 16, 16, 10)));
    /** Lies flat and has no collision: a pod or a player crosses it, and the ore cars stand on it. */
    public static final Block MINE_TRACK = ColonyBlocks.register(
            "mine_track",
            SoundType.METAL,
            properties -> new KitFacingBlock(properties.noOcclusion().noCollision(), Block.box(0, 0, 0, 16, 3, 16)));
    /** A car on its own length of track, so it takes a track block's place. Its tins are a one-time find ({@link OreCarBlock}). */
    public static final Block ORE_CAR = ColonyBlocks.register(
            "ore_car",
            SoundType.METAL,
            properties -> new OreCarBlock(properties.noOcclusion(), Block.box(1, 0, 0, 15, 16, 16)));

    /** The Lamp and Pick's ration dispenser: a ration on every use ({@link CanteenBlock}). Gives no light. */
    public static final Block CANTEEN = ColonyBlocks.register(
            "canteen", SoundType.METAL, properties -> new CanteenBlock(properties, Block.box(0, 0, 0, 16, 16, 16)));

    public static final Block STEEL_BEAM = pillar("steel_beam", 12);
    public static final Block LATTICE_GIRDER = pillar("lattice_girder", 16);
    public static final Block PIPE = pillar("pipe", 8);
    public static final Block PIPE_BRASS = pillar("pipe_brass", 8);
    /** Where a brass pipe turns or branches: a knuckle with an arm to each pipe it joins ({@link KitJointBlock}). */
    public static final Block PIPE_BRASS_JOINT = ColonyBlocks.register(
            "pipe_brass_joint", SoundType.METAL, properties -> new KitJointBlock(properties.noOcclusion()));

    public static final Block CABLE = pillar("cable", 2);

    public static final Block ENAMEL_SIGN = ColonyBlocks.register(
            "enamel_sign", SoundType.METAL, properties -> new KitSignBlock(properties.noOcclusion()));
    /** Never placed: block displays draw its pieces. It has no item. */
    public static final Block SCULPTURE = ColonyBlocks.registerBlock(
            "colony_sculpture",
            SoundType.METAL,
            properties -> new KitSculptureBlock(properties.noOcclusion().noCollision()));

    /** One tile of a Company sign that is read by who comes from the west. */
    public static BlockState westSign(int tile) {
        return ENAMEL_SIGN
                .defaultBlockState()
                .setValue(HorizontalDirectionalBlock.FACING, Direction.WEST)
                .setValue(KitSignBlock.TILE, tile);
    }

    private ColonyKit() {}

    /** Loads the class, which registers the blocks. */
    public static void register() {}

    private static Block cube(String path, SoundType sound) {
        return ColonyBlocks.register(path, sound, Block::new);
    }

    private static Block light(String path, SoundType sound, int light, VoxelShape north) {
        return ColonyBlocks.register(path, sound, properties -> {
            // A full cube hides its neighbours' faces; a fitting does not.
            BlockBehaviour.Properties fitted = north.equals(Shapes.block()) ? properties : properties.noOcclusion();
            return new KitLightBlock(fitted, light, north);
        });
    }

    private static Block facing(String path, SoundType sound, VoxelShape north) {
        return ColonyBlocks.register(path, sound, properties -> new KitFacingBlock(properties.noOcclusion(), north));
    }

    /** A member along an axis, size units square. None is a solid cube (the girder is open lacing), so none hides its neighbours. */
    private static Block pillar(String path, double size) {
        return ColonyBlocks.register(
                path, SoundType.METAL, properties -> new KitPillarBlock(properties.noOcclusion(), size));
    }
}
