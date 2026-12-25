package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.OreBlock;
import io.github.pkeppeler.deepcharter.ore.OreType;
import java.util.ArrayList;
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
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;

/**
 * Staging for the look of layer 3's rock (#504), shared by {@code ColumnarSurfacesClientTest} and the {@code
 * columnar-surfaces} and {@code columnar-use} scenarios: a room cut by a wall of that rock with a bright backdrop
 * behind it, where any gap in the wall shows, the camera that looks at it, and the faces a place is drawn with.
 */
public final class ColumnarScene {
    public static final int LAYER = 3;
    /** The zone the rooms are cut in: the Garden, whose basalt has its home colour. */
    private static final int GARDEN = 0;

    private static final int SPORE_FIELDS = 1;
    /** The room, in blocks from its low corner: the wall stands across it at {@link #WALL_Z}, up to two blocks deep. */
    private static final int WIDTH = 9;

    private static final int HEIGHT = 7;
    private static final int LENGTH = 12;
    private static final int WALL_Z = 7;
    /** Blocks from the spawn to the room, clear of the spawn's own column. */
    private static final int FROM_SPAWN = 8;
    /** How far a face's direction must be off both axes to be a slanted flank. */
    private static final float SLANTED = 0.1f;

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
        Zones.Span span = Zones.span(TestLayers.band(level, LAYER), GARDEN);
        return new BlockPos(spawn.getX() + FROM_SPAWN, (span.low() + span.high()) / 2, spawn.getZ() + FROM_SPAWN);
    }

    /** The middle row of the zone under the room's, whose basalt has a cast of its own. */
    public static int sporeFields(ServerLevel level) {
        Zones.Span span = Zones.span(TestLayers.band(level, LAYER), SPORE_FIELDS);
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

    /** The light of a lamp with no lamp in view. */
    public static BlockState lamp() {
        return Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 15);
    }

    public static void fill(ServerLevel level, BlockPos a, BlockPos b, Block block) {
        RoomCarver.carve(level, a, b, block.defaultBlockState());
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

    private static <T> List<T> quads(
            Minecraft client, BlockAndTintGetter level, BlockPos pos, Function<QuadView, T> read) {
        BlockState state = ClientLight.clientLevel(client).getBlockState(pos);
        BlockStateModel model = client.getModelManager().getBlockStateModelSet().get(state);
        Predicate<@Nullable Direction> culled =
                side -> side != null && !Block.shouldRenderFace(state, level.getBlockState(pos.relative(side)), side);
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
