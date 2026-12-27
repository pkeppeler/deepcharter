package io.github.pkeppeler.deepcharter.test.support;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.AirFaceLiningFeature;
import io.github.pkeppeler.deepcharter.ore.OreBlock;
import io.github.pkeppeler.deepcharter.ore.OreType;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.renderer.v1.Renderer;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.block.state.properties.WallSide;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Staging for the look of layer 3's rock (#504), shared by {@code ColumnarSurfacesClientTest}, {@code
 * ColumnarEdgesClientTest} and the {@code columnar-surfaces}, {@code columnar-use} and {@code columnar-zones}
 * scenarios: a room cut by a wall of that rock with a bright backdrop behind it, where any gap in the wall shows, the
 * camera that looks at it, and the faces a place is drawn with.
 */
public final class ColumnarScene {
    private static final Logger LOGGER = LoggerFactory.getLogger(ColumnarScene.class);
    public static final int LAYER = 3;
    /** The zone the rooms are cut in: the Garden, whose basalt has its home colour. */
    public static final int GARDEN = 0;

    public static final int SPORE_FIELDS = 1;
    public static final int QUIET = 2;
    /** The room, in blocks from its low corner: the wall stands across it at {@link #WALL_Z}, up to two blocks deep. */
    private static final int WIDTH = 9;

    private static final int HEIGHT = 7;
    private static final int LENGTH = 12;
    private static final int WALL_Z = 7;
    /** Blocks from the spawn to the room, clear of the spawn's own column. */
    private static final int FROM_SPAWN = 8;
    /** How far a face's direction must be off both axes to be a slanted flank. */
    private static final float SLANTED = 0.1f;

    /** Blocks between a cave wall's eye and it, and the columns of its middle 25 cells that must face the eye. */
    private static final int DISTANCE = 6;

    private static final int LEAST_WALL = 12;
    private static final int SEARCH = 40;

    /** The rock a wall under test is made of. */
    public enum Wall {
        /** Generated columns, one block thick: open rock on both sides, as a cavern's thin wall is. */
        COLUMNS_ONE_DEEP,
        /** Generated columns, two blocks thick: each of the two faces a cavern, so no core stands between them. */
        COLUMNS_TWO_DEEP,
        /** The core as a drill leaves it in the wall between two shafts. */
        CORE_ONE_DEEP,
        /** Blocks that meet only along their edges: each cell of the wall stands in one of its two rows, by turns. */
        STAGGERED,
        /** Columns, core, ore and a placed block side by side, one thick. */
        MIXED,
        /** Columns and core behind lava, still and flowing, with air over each: one looks over it at the rock. */
        BEHIND_LAVA,
        /** Columns and core behind glass. */
        BEHIND_GLASS
    }

    private ColumnarScene() {}

    /** The low corner of the room, near the world spawn, whose columns are generated already. */
    public static BlockPos corner(ServerLevel level) {
        BlockPos spawn = level.getServer().getRespawnData().globalPos().pos();
        return new BlockPos(spawn.getX() + FROM_SPAWN, middleRow(level, GARDEN), spawn.getZ() + FROM_SPAWN);
    }

    /** The middle row of a zone, clear of the contacts where one zone's colour gives way to the next one's. */
    public static int middleRow(ServerLevel level, int zone) {
        Zones.Span span = Zones.span(TestLayers.band(level, LAYER), zone);
        return (span.low() + span.high()) / 2;
    }

    /** Cuts the room: dark on the camera's side of the wall and round it, magenta and lit behind it. */
    public static void room(ServerLevel level, BlockPos corner) {
        fill(level, corner.offset(-1, -1, -1), corner.offset(WIDTH, HEIGHT, LENGTH), Blocks.CONCRETE.black());
        fill(level, corner.offset(-1, -1, WALL_Z + 2), corner.offset(WIDTH, HEIGHT, LENGTH), Blocks.CONCRETE.magenta());
        fill(level, corner, corner.offset(WIDTH - 1, HEIGHT - 1, LENGTH - 1), Blocks.AIR);
        for (int x = 0; x < WIDTH; x += 4) {
            level.setBlock(corner.offset(x, 1, LENGTH - 1), lamp(), Block.UPDATE_CLIENTS);
            level.setBlock(corner.offset(x, HEIGHT - 2, 2), lamp(), Block.UPDATE_CLIENTS);
        }
    }

    /** A piece of rock that a look goes round, with the turns, in degrees, its camera takes. */
    public enum Edge {
        /** One block across. */
        PILLAR("pillar", 0, 45, 135, 225, 315),
        /** The end of a wall one block thick, which runs off to the east: open to the north, west and south. */
        WALL_END("wall-end", 0, 225, 270, 315),
        /** The block of that wall next to its end, open on two opposite sides only. */
        BESIDE_END("beside-end", 1, 210, 330),
        /** Where a wall that runs east meets one that runs south, seen from outside: open to the north and west. */
        CORNER("corner", 0, 285, 300, 315, 345);

        private final String slug;
        private final int east;
        private final List<Integer> turns;

        Edge(String slug, int east, Integer... turns) {
            this.slug = slug;
            this.east = east;
            this.turns = List.of(turns);
        }

        public String slug() {
            return slug;
        }

        /** How many blocks east of the end block the block its camera looks at stands. */
        public int east() {
            return east;
        }

        public List<Integer> turns() {
            return turns;
        }
    }

    /**
     * Makes the whole room the lit backdrop, floor, roof and walls, with the {@code edge} of {@code rock} in it, its
     * end block at {@link #edgeFoot}, clear of the floor and the roof.
     */
    public static void edgeRoom(ServerLevel level, BlockPos corner, Edge edge, Block rock) {
        fill(level, corner.offset(-1, -1, -1), corner.offset(WIDTH, HEIGHT, LENGTH), Blocks.CONCRETE.magenta());
        fill(level, corner, corner.offset(WIDTH - 1, HEIGHT - 1, LENGTH - 1), Blocks.AIR);
        // Lamps close together: a dim corner of the backdrop would read as something in front of it.
        for (int x = 0; x < WIDTH; x += 2) {
            for (int y = 0; y < HEIGHT; y += 2) {
                for (int z = 0; z < LENGTH; z += 2) {
                    level.setBlock(corner.offset(x, y, z), lamp(), Block.UPDATE_CLIENTS);
                }
            }
        }
        BlockPos foot = edgeFoot(corner);
        BlockPos top = foot.above(HEIGHT - 3);
        fill(level, foot, top, rock);
        if (edge != Edge.PILLAR) {
            fill(level, foot, top.east(2), rock);
        }
        if (edge == Edge.CORNER) {
            fill(level, foot, top.south(2), rock);
        }
    }

    /**
     * Where the lowest end block of an {@link #edgeRoom} stands. The column a block shows goes by where it stands: the
     * place was chosen because the column it had while the joint was built of two drums had the shifted joint (#2510).
     */
    public static BlockPos edgeFoot(BlockPos corner) {
        return corner.offset(4, 1, 6);
    }

    /** Lays one row of {@code rock} on the room's floor and one under its roof; returns the middle block of each. */
    public static List<BlockPos> floorAndRoof(ServerLevel level, BlockPos corner, Block rock) {
        List<BlockPos> middles = List.of(corner.offset(4, 0, 3), corner.offset(4, HEIGHT - 1, 3));
        for (BlockPos middle : middles) {
            fill(level, middle.offset(-2, 0, -2), middle.offset(2, 0, 2), rock);
        }
        return middles;
    }

    /** Puts {@code wall} across the room, and water or air on the camera's side of it. */
    public static void wall(ServerLevel level, BlockPos corner, Wall wall, boolean flooded) {
        for (int x = 0; x < WIDTH; x++) {
            for (int y = 0; y < HEIGHT; y++) {
                for (int row = 0; row < 2; row++) {
                    level.setBlock(corner.offset(x, y, WALL_Z + row), rock(wall, x, y, row), Block.UPDATE_CLIENTS);
                }
                for (int z = 0; z < WALL_Z; z++) {
                    BlockPos pos = corner.offset(x, y, z);
                    if (!level.getBlockState(pos).is(Blocks.LIGHT)) {
                        level.setBlock(
                                pos,
                                (flooded ? Blocks.WATER : Blocks.AIR).defaultBlockState(),
                                Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                    }
                }
            }
        }
    }

    /**
     * Blocks that leave part of their cell open and leave out the face they have against a full cube (#2494): slabs,
     * stairs each way up and round, a wall alone and joined, snow, trapdoors open against each side and shut,
     * glass, a floor torch, and leaves, which have a tint.
     */
    public static List<BlockState> partials() {
        List<BlockState> partials = new ArrayList<>();
        for (SlabType half : List.of(SlabType.BOTTOM, SlabType.TOP)) {
            partials.add(Blocks.QUARTZ_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, half));
        }
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            for (Half half : Half.values()) {
                partials.add(Blocks.QUARTZ_STAIRS
                        .defaultBlockState()
                        .setValue(StairBlock.FACING, facing)
                        .setValue(StairBlock.HALF, half));
            }
            partials.add(Blocks.IRON_TRAPDOOR
                    .defaultBlockState()
                    .setValue(TrapDoorBlock.FACING, facing)
                    .setValue(TrapDoorBlock.OPEN, true));
        }
        BlockState wall = Blocks.DIORITE_WALL.defaultBlockState();
        partials.add(wall);
        partials.add(wall.setValue(WallBlock.EAST, WallSide.LOW)
                .setValue(WallBlock.WEST, WallSide.TALL)
                .setValue(WallBlock.NORTH, WallSide.LOW)
                .setValue(WallBlock.SOUTH, WallSide.TALL));
        partials.add(Blocks.SNOW.defaultBlockState());
        partials.add(Blocks.IRON_TRAPDOOR.defaultBlockState());
        partials.add(Blocks.GLASS.defaultBlockState());
        partials.add(Blocks.TORCH.defaultBlockState());
        // Persistent, or they would decay from the wall.
        partials.add(Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true));
        return partials;
    }

    /**
     * Lays the wall as a chequer of {@code rock} and the partial blocks, so that each of those has the rock on its
     * left and right, under it and over it, and dry air on the camera's side.
     */
    public static void partialsWall(ServerLevel level, BlockPos corner, Block rock) {
        wall(level, corner, Wall.COLUMNS_ONE_DEEP, false);
        List<BlockState> partials = partials();
        int next = 0;
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                BlockState state = (x + y) % 2 == 0 ? rock.defaultBlockState() : partials.get(next++ % partials.size());
                // Known shape: a stair would turn its corner and a wall join the rock, each to one shape of its own.
                level.setBlock(corner.offset(x, y, WALL_Z), state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        }
    }

    private static BlockState rock(Wall wall, int x, int y, int row) {
        BlockState columns = LayerBlocks.COLUMNAR_BASALT.defaultBlockState();
        BlockState core = LayerBlocks.BASALT_CORE.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        // Flowing lava at half its height.
        BlockState flowing = Blocks.LAVA.defaultBlockState().setValue(LiquidBlock.LEVEL, 4);
        return switch (wall) {
            case BEHIND_LAVA -> {
                if (row == 1) {
                    yield (x / 2) % 2 == 0 ? columns : core;
                }
                yield y % 2 == 1 ? air : x % 2 == 0 ? Blocks.LAVA.defaultBlockState() : flowing;
            }
            case BEHIND_GLASS -> row == 0 ? Blocks.GLASS.defaultBlockState() : (x + y) % 2 == 0 ? columns : core;
            case COLUMNS_ONE_DEEP -> row == 0 ? columns : air;
            case COLUMNS_TWO_DEEP -> columns;
            case CORE_ONE_DEEP -> row == 0 ? core : air;
            case STAGGERED -> (x + y) % 2 == row ? (x % 3 == 0 ? columns : core) : air;
            case MIXED ->
                row == 1
                        ? air
                        : switch ((x + 2 * y) % 5) {
                            case 0, 3 -> columns;
                            case 1 -> core;
                            case 2 -> ore();
                            default -> LayerBlocks.GREEN_SHALE.defaultBlockState();
                        };
        };
    }

    /** An ore in the basalt, as the zone fill leaves it. */
    public static BlockState ore() {
        return BuiltInRegistries.BLOCK
                .getValue(OreType.values()[0].blockId())
                .defaultBlockState()
                .setValue(OreBlock.HOST, OreBlock.Host.BASALT_CORE);
    }

    /** A generated cavern's wall, {@code DISTANCE} blocks from an open cell one can look at it from. */
    public record CaveWall(BlockPos eye, BlockPos wall, Direction way) {
        /** An eye in the cavern, and what it looks at. */
        public Vec3[] view() {
            return new Vec3[] {Vec3.atCenterOf(eye), Vec3.atCenterOf(wall).add(0, -0.8, 0)};
        }
    }

    /** The nearest generated wall to {@code near} whose eye stands in the rows {@code low} to {@code high}. */
    public static CaveWall caveWall(ServerLevel level, BlockPos near, int low, int high) {
        for (int ring = 0; ring <= SEARCH; ring += 2) {
            for (int x = -ring; x <= ring; x += 2) {
                for (int z = -ring; z <= ring; z += 2) {
                    if (Math.max(Math.abs(x), Math.abs(z)) != ring) {
                        continue;
                    }
                    for (int y = low; y < high; y++) {
                        CaveWall found = wallFrom(level, new BlockPos(near.getX() + x, y, near.getZ() + z));
                        if (found != null) {
                            return found;
                        }
                    }
                }
            }
        }
        throw new AssertionError("no cavern of layer 3 with a wall in view within " + SEARCH + " blocks of " + near);
    }

    private static @Nullable CaveWall wallFrom(ServerLevel level, BlockPos eye) {
        for (Direction way : Direction.Plane.HORIZONTAL) {
            int run = 0;
            while (run < DISTANCE && open(level, eye.relative(way, run))) {
                run++;
            }
            BlockPos wall = eye.relative(way, run);
            if (run < DISTANCE || open(level, wall)) {
                continue;
            }
            Direction across = way.getClockWise();
            int rock = 0;
            for (int side = -2; side <= 2; side++) {
                for (int up = -2; up <= 2; up++) {
                    BlockPos cell = wall.relative(across, side).above(up);
                    if (level.getBlockState(cell).is(LayerBlocks.COLUMNAR_BASALT)
                            && open(level, cell.relative(way.getOpposite()))) {
                        rock++;
                    }
                }
            }
            if (rock >= LEAST_WALL) {
                return new CaveWall(eye, wall, way);
            }
        }
        return null;
    }

    private static boolean open(ServerLevel level, BlockPos pos) {
        return AirFaceLiningFeature.isOpen(level.getBlockState(pos));
    }

    /**
     * The generated wall near {@code near} with the most lining in one view over the rows {@code reach} over and under
     * it, 8 to 16 blocks from the eye.
     */
    public static CaveWall tallWall(ServerLevel level, BlockPos near, int reach) {
        CaveWall best = null;
        int most = 0;
        for (int x = -SEARCH; x <= SEARCH; x += 4) {
            for (int z = -SEARCH; z <= SEARCH; z += 4) {
                BlockPos eye = near.offset(x, 0, z);
                if (!open(level, eye)) {
                    continue;
                }
                for (Direction way : Direction.Plane.HORIZONTAL) {
                    int middle = toLining(level, eye, way);
                    int rows = 0;
                    for (int up = -reach; middle > 0 && up <= reach; up++) {
                        rows += toLining(level, eye.above(up), way) > 0 ? 1 : 0;
                    }
                    if (rows > most) {
                        most = rows;
                        best = new CaveWall(eye, eye.relative(way, middle), way);
                    }
                }
            }
        }
        if (best == null) {
            throw new AssertionError("no lined wall round " + near);
        }
        LOGGER.info("[columnar] the tallest wall at {} shows {} of {} rows lined", near, most, 2 * reach + 1);
        return best;
    }

    /** The blocks from {@code eye} to the lining it sees along {@code way}, or 0 where it sees none 8 to 16 off. */
    private static int toLining(ServerLevel level, BlockPos eye, Direction way) {
        int run = 0;
        while (run <= 16 && open(level, eye.relative(way, run))) {
            run++;
        }
        return run >= 8 && level.getBlockState(eye.relative(way, run)).is(LayerBlocks.COLUMNAR_BASALT) ? run : 0;
    }

    /** The light of a lamp with no lamp in view. */
    public static BlockState lamp() {
        return Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 15);
    }

    public static void fill(ServerLevel level, BlockPos a, BlockPos b, Block block) {
        RoomCarver.carve(level, a, b, block.defaultBlockState());
    }

    /** A still's pixels of the backdrop's colour, row by row. */
    public record Backdrop(BitSet seen, int width, int height) {}

    /**
     * The backdrop's pixels of a still: red over {@code least}, and red and blue well over green, which no rock of the
     * layer is.
     */
    public static Backdrop backdrop(Path screenshot, int least) {
        try (InputStream in = Files.newInputStream(screenshot);
                NativeImage image = NativeImage.read(in)) {
            BitSet seen = new BitSet();
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int argb = image.getPixel(x, y);
                    int red = (argb >> 16) & 0xFF;
                    int green = (argb >> 8) & 0xFF;
                    int blue = argb & 0xFF;
                    if (red > least && red > green * 1.7 && blue > green * 1.7) {
                        seen.set(y * image.getWidth() + x);
                    }
                }
            }
            return new Backdrop(seen, image.getWidth(), image.getHeight());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Where the camera stands for the wall's still {@code view} (0 straight on, 1 and 2 along the wall). */
    public static Vec3 eye(BlockPos corner, int view) {
        double x = view == 0 ? WIDTH / 2.0 + 0.3 : view == 1 ? 0.7 : WIDTH - 0.7;
        double y = view == 2 ? HEIGHT - 1.2 : 2.4;
        return Vec3.atLowerCornerOf(corner).add(x, y, view == 0 ? 3.2 : WALL_Z - 1.6);
    }

    /** What that camera looks at. */
    public static Vec3 target(BlockPos corner, int view) {
        double x = view == 0 ? WIDTH / 2.0 : view == 1 ? 4.5 : WIDTH - 4.5;
        return Vec3.atLowerCornerOf(corner).add(x, 3.2, WALL_Z);
    }

    /** As {@link #turn}, once the blocks and the light just changed there have reached the client. */
    public static void look(ClientGameTestContext context, TestServerContext server, Vec3 eye, Vec3 target) {
        turn(context, server, eye, target);
        ClientWait.lightSettled(context, server, LAYER, (int) Math.floor(eye.x), (int) Math.floor(eye.z), 8);
        context.waitTicks(10); // tick-wait: the light and block packets of the last change reach the client's mesher
        ClientWait.worldDrawn(context);
    }

    /** Floats the first player, as a spectator, with its eyes at {@code eye}, looking at {@code target}. */
    public static void turn(ClientGameTestContext context, TestServerContext server, Vec3 eye, Vec3 target) {
        Vec3 way = target.subtract(eye);
        float yaw = (float) Math.toDegrees(Math.atan2(-way.x, way.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance()));
        server.runOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.SPECTATOR);
            player.teleportTo(
                    TestLayers.level(minecraftServer, LAYER),
                    eye.x,
                    eye.y - player.getEyeHeight(),
                    eye.z,
                    Set.of(),
                    yaw,
                    pitch,
                    true);
        });
        ClientWait.arrived(context, server);
        ClientWait.until(
                context,
                "the camera at " + eye,
                client ->
                        client.player != null && client.player.getEyePosition().distanceTo(eye) < 0.1);
        ClientWait.worldDrawn(context);
    }

    /** How many faces a place is drawn with: all of them, and those of layer 3's rock. */
    public record Faces(int all, int rock) {
        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%d faces, %d of them layer 3's rock", all, rock);
        }
    }

    /** Counts the faces the client's sections draw within {@code reach} blocks of {@code middle}, after culling. */
    public static Faces faces(Minecraft client, BlockPos middle, int reach) {
        ClientLevel level = ClientLight.clientLevel(client);
        int all = 0;
        int rock = 0;
        for (BlockPos pos :
                BlockPos.betweenClosed(middle.offset(-reach, -reach, -reach), middle.offset(reach, reach, reach))) {
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) {
                continue;
            }
            int faces = facesAt(client, pos.immutable());
            all += faces;
            if (state.is(LayerBlocks.COLUMNAR_BASALT) || state.is(LayerBlocks.BASALT_CORE)) {
                rock += faces;
            }
        }
        return new Faces(all, rock);
    }

    /** The faces one block is drawn with where it stands. */
    public static int facesAt(Minecraft client, BlockPos pos) {
        return colours(client, pos).size();
    }

    /** The colour each face of one block is multiplied by where it stands, one entry a face drawn. */
    public static List<Integer> colours(Minecraft client, BlockPos pos) {
        return quads(client, ClientLight.clientLevel(client), pos, quad -> quad.color(0));
    }

    /** The slanted flanks of the column a block shows where it stands. */
    public static List<Vec3> flanks(Minecraft client, BlockPos pos) {
        return flanks(client, ClientLight.clientLevel(client), pos);
    }

    /**
     * The slanted flanks a block's column is drawn with, each by where it starts, across, along and up; {@code around}
     * is what the block sees round it. Nothing else of the rock is slanted, so none is a groove's wall.
     */
    public static List<Vec3> flanks(Minecraft client, BlockAndTintGetter around, BlockPos pos) {
        List<Optional<Vec3>> starts = quads(client, around, pos, quad -> {
            Vector3fc normal = quad.faceNormal();
            boolean slanted = Math.abs(normal.x()) > SLANTED && Math.abs(normal.z()) > SLANTED;
            return slanted ? Optional.of(new Vec3(quad.x(0), quad.y(0), quad.z(0))) : Optional.empty();
        });
        return starts.stream().flatMap(Optional::stream).toList();
    }

    /** One block of {@code rock} at {@code at} with {@code beside} at its {@code side}, and air round them. */
    public record Pair(BlockPos at, BlockState rock, BlockState beside, Direction side) {
        private BlockPos besideAt() {
            return at.relative(side);
        }

        /**
         * The faces the neighbour leaves out against the rock, each as its corners in the rock's cell and the colour
         * the neighbour's own tint gives it.
         */
        public List<String> leftOut(Minecraft client) {
            Direction towards = side.getOpposite();
            if (Block.shouldRenderFace(beside, rock, towards)) {
                return List.of();
            }
            BlockAndTintGetter view = new PairView(ClientLight.clientLevel(client), this);
            return found(quads(
                    client,
                    view,
                    besideAt(),
                    beside,
                    any -> false,
                    quad -> quad.cullFace() == towards
                            ? Optional.of(corners(quad, side) + coloured(tinted(client, view, quad), -1))
                            : Optional.empty()));
        }

        private int tinted(Minecraft client, BlockAndTintGetter view, QuadView quad) {
            BlockTintSource tint =
                    quad.tintIndex() < 0 ? null : client.getBlockColors().getTintSource(beside, quad.tintIndex());
            return tint == null
                    ? quad.color(0)
                    : ARGB.multiply(quad.color(0), ARGB.opaque(tint.colorInWorld(beside, view, besideAt())));
        }

        private static String coloured(int colour, int tintIndex) {
            return " " + Integer.toHexString(colour) + " tint " + tintIndex;
        }

        /** The light in the neighbour's cell, which the faces the rock draws for it are seen in. */
        public int light(Minecraft client) {
            return LightCoordsUtil.getLightCoords(new PairView(ClientLight.clientLevel(client), this), besideAt());
        }

        /**
         * The faces the rock draws on the plane between the two that look into its own cell, as {@link #leftOut}; one
         * darker than the neighbour's cell says so.
         */
        public List<String> closed(Minecraft client) {
            int light = light(client);
            BlockAndTintGetter view = new PairView(ClientLight.clientLevel(client), this);
            return found(quads(
                    client,
                    view,
                    at,
                    rock,
                    culled(view, at, rock),
                    quad -> onPlane(quad)
                            ? Optional.of(corners(quad, null)
                                    + coloured(quad.color(0), quad.tintIndex())
                                    + (isLit(quad, light) ? "" : " dark"))
                            : Optional.empty()));
        }

        private static boolean isLit(QuadView quad, int light) {
            for (int corner = 0; corner < 4; corner++) {
                if (LightCoordsUtil.max(quad.lightmap(corner), light) != quad.lightmap(corner)) {
                    return false;
                }
            }
            return true;
        }

        private boolean onPlane(QuadView quad) {
            float plane = side.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1f : 0f;
            for (int corner = 0; corner < 4; corner++) {
                if (Math.abs(quad.posByIndex(corner, side.getAxis().ordinal()) - plane) > 0.001f) {
                    return false;
                }
            }
            return quad.faceNormal().dot(side.step()) < -0.9f;
        }

        private static List<String> found(List<Optional<String>> faces) {
            return faces.stream().flatMap(Optional::stream).sorted().toList();
        }
    }

    /** A face's corners in order, and its texture's, moved one block towards {@code from} where that is given. */
    private static String corners(QuadView quad, @Nullable Direction from) {
        StringBuilder corners = new StringBuilder();
        for (int corner = 0; corner < 4; corner++) {
            corners.append(String.format(
                    Locale.ROOT,
                    "(%.3f %.3f %.3f, %.4f %.4f)",
                    quad.x(corner) + (from == null ? 0 : from.getStepX()) + 0f,
                    quad.y(corner) + (from == null ? 0 : from.getStepY()) + 0f,
                    quad.z(corner) + (from == null ? 0 : from.getStepZ()) + 0f,
                    quad.u(corner),
                    quad.v(corner)));
        }
        return corners.toString().replace("-0.000", "0.000");
    }

    /** A {@link Pair} as a model reads it, in the light of {@code lit}: no block of a world is staged. */
    private record PairView(BlockAndTintGetter lit, Pair pair) implements BlockAndTintGetter {
        @Override
        public BlockState getBlockState(BlockPos pos) {
            if (pos.equals(pair.at())) {
                return pair.rock();
            }
            return pos.equals(pair.besideAt()) ? pair.beside() : Blocks.AIR.defaultBlockState();
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public LevelLightEngine getLightEngine() {
            return lit.getLightEngine();
        }

        @Override
        public CardinalLighting cardinalLighting() {
            return lit.cardinalLighting();
        }

        @Override
        public int getBlockTint(BlockPos pos, ColorResolver resolver) {
            return lit.getBlockTint(pos, resolver);
        }

        @Override
        public int getHeight() {
            return lit.getHeight();
        }

        @Override
        public int getMinY() {
            return lit.getMinY(); // level-height: a view of the whole level hands on its bounds
        }
    }

    private static <T> List<T> quads(
            Minecraft client, BlockAndTintGetter level, BlockPos pos, Function<QuadView, T> read) {
        BlockState state = ClientLight.clientLevel(client).getBlockState(pos);
        return quads(client, level, pos, state, culled(level, pos, state), read);
    }

    private static Predicate<@Nullable Direction> culled(BlockAndTintGetter level, BlockPos pos, BlockState state) {
        return side -> side != null && !Block.shouldRenderFace(state, level.getBlockState(pos.relative(side)), side);
    }

    private static <T> List<T> quads(
            Minecraft client,
            BlockAndTintGetter level,
            BlockPos pos,
            BlockState state,
            Predicate<@Nullable Direction> culled,
            Function<QuadView, T> read) {
        BlockStateModel model = client.getModelManager().getBlockStateModelSet().get(state);
        List<T> quads = new ArrayList<>();
        QuadEmitter emitter = Renderer.get().quadEmitter(quad -> {
            if (!culled.test(quad.cullFace())) {
                quads.add(read.apply(quad));
            }
        });
        model.emitQuads(emitter, level, pos, state, RandomSource.create(state.getSeed(pos)), culled);
        return quads;
    }
}
