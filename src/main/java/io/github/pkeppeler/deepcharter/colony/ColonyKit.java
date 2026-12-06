package io.github.pkeppeler.deepcharter.colony;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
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

    public static final Block FURNACE_HATCH = window("furnace_hatch", 9);
    public static final Block GAUGE_PANEL = window("gauge_panel", 3);

    public static final Block WALL_LAMP = facing("wall_lamp", SoundType.LANTERN, 14, Block.box(5, 2, 4, 11, 12, 16));
    public static final Block FLOODLIGHT = facing("floodlight", SoundType.LANTERN, 15, Block.box(3, 0, 3, 13, 13, 13));
    public static final Block RAILING = facing("railing", SoundType.METAL, 0, Block.box(0, 0, 0, 16, 16, 2));
    /** Climbable, by the {@code minecraft:climbable} tag. */
    public static final Block STEEL_LADDER =
            facing("steel_ladder", SoundType.METAL, 0, Block.box(1, 0, 13, 15, 16, 16));

    public static final Block BRACE = facing("brace", SoundType.METAL, 0, Block.box(4, 4, 4, 12, 12, 12));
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
            "pipe_brass_joint", SoundType.METAL, properties -> new KitJointBlock(properties.noOcclusion(), 8));

    public static final Block CABLE = pillar("cable", 2);

    public static final Block ENAMEL_SIGN = ColonyBlocks.register(
            "enamel_sign", SoundType.METAL, properties -> new KitSignBlock(properties.noOcclusion()));
    /** Never placed: block displays draw its pieces. It has no item. */
    public static final Block SCULPTURE = ColonyBlocks.registerBlock(
            "colony_sculpture",
            SoundType.METAL,
            properties -> new KitSculptureBlock(properties.noOcclusion().noCollision()));

    private ColonyKit() {}

    /** Loads the class, which registers the blocks. */
    public static void register() {}

    private static Block cube(String path, SoundType sound) {
        return ColonyBlocks.register(path, sound, Block::new);
    }

    private static Block window(String path, int light) {
        return ColonyBlocks.register(
                path,
                SoundType.METAL,
                properties ->
                        new KitFacingBlock(properties.lightLevel(state -> light), Block.box(0, 0, 0, 16, 16, 16)));
    }

    private static Block facing(String path, SoundType sound, int light, VoxelShape north) {
        return ColonyBlocks.register(
                path,
                sound,
                properties -> new KitFacingBlock(properties.noOcclusion().lightLevel(state -> light), north));
    }

    /** A member along an axis, size units square. None is a solid cube (the girder is open lacing), so none hides its neighbours. */
    private static Block pillar(String path, double size) {
        return ColonyBlocks.register(
                path, SoundType.METAL, properties -> new KitPillarBlock(properties.noOcclusion(), size));
    }
}
