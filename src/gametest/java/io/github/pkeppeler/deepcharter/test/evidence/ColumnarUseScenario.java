package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.colony.ColonyBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.test.ScannerHudTest;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ColumnarScene;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Evidence scenario "columnar-use" (#504): what a player does at a wall of layer 3's columns. A room in solid
 * basalt, one wall of it the generated lining: the block outline and half-way cracks on a column and on the groove
 * beside it, what hangs on the wall and the roof, and the overgrowth's film on both, seen flat. Then the recording:
 * down a dug shaft, looking down it and then across it, and once more from a pilot's seat.
 */
public class ColumnarUseScenario extends EvidenceScenario {
    /** The rock round the shaft's middle, and the shaft's depth under the room's floor. */
    private static final int HALF = 6;

    private static final int DEPTH = 44;
    private static final int ROOM = 2;
    private static final int ROOM_HEIGHT = 4;
    /** A block's cracks half way through, of the ten steps the game draws. */
    private static final int HALF_CRACKED = 5;
    /** Blocks a frame the view sinks in the recording, and the frames of each leg of it. */
    private static final double SINK = 0.25;

    private static final int FREE_FRAMES = 60;
    private static final int SEAT_TICKS = 45;
    private static final float NORTH = 180f;

    private static final AtomicReference<@Nullable UUID> HELD = new AtomicReference<>();
    private static volatile Vec3 at = Vec3.ZERO;
    private static volatile double sink;
    private static boolean pinned;

    @Override
    protected String name() {
        return "columnar-use";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        if (!pinned) {
            pinned = true;
            PodEvents.AFTER_TICK.register(pod -> {
                if (pod.getUUID().equals(HELD.get())) {
                    at = at.add(0, -sink, 0);
                    pod.setPos(at);
                    pod.setDeltaMovement(Vec3.ZERO);
                }
            });
        }
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            TestServerContext server = singleplayer.getServer();
            BlockPos floor = server.computeOnServer(
                    minecraftServer -> ColumnarScene.corner(TestLayers.level(minecraftServer, ColumnarScene.LAYER))
                            .offset(HALF, 24, HALF));
            ColumnarScene.look(context, server, Vec3.atCenterOf(floor), Vec3.atCenterOf(floor.west()));
            server.runOnServer(minecraftServer -> build(TestLayers.level(minecraftServer, ColumnarScene.LAYER), floor));
            ClientChecks.withHudShown(context, () -> aim(context, server, floor));
            ClientChecks.withHudHidden(context, () -> {
                shoot(
                        context,
                        server,
                        "floor",
                        Vec3.atCenterOf(floor.above(2)).add(1.2, 0, 1.2),
                        Vec3.atCenterOf(floor.below()).add(-0.5, 0, -0.5));
                shoot(
                        context,
                        server,
                        "roof",
                        Vec3.atCenterOf(floor).add(1.2, 0.6, 1.2),
                        Vec3.atCenterOf(floor.above(ROOM_HEIGHT)).add(-0.5, 0, -0.5));
                hang(context, server, floor);
                film(context, server, floor);
                sinkFreely(context, server, floor);
                descend(context, server, floor);
            });
        }
    }

    /** The room, its north wall the generated lining, over a three-block shaft that starts under a lid in its floor. */
    private static void build(ServerLevel level, BlockPos floor) {
        ColumnarScene.fill(
                level,
                floor.offset(-HALF, -DEPTH - 2, -HALF),
                floor.offset(HALF, ROOM_HEIGHT + 2, HALF),
                LayerBlocks.BASALT_CORE);
        ColumnarScene.fill(level, floor.offset(-1, -DEPTH, -1), floor.offset(1, -2, 1), Blocks.AIR);
        ColumnarScene.fill(level, floor.offset(-ROOM, 0, -ROOM), floor.offset(ROOM, ROOM_HEIGHT - 1, ROOM), Blocks.AIR);
        ColumnarScene.fill(
                level,
                floor.offset(-ROOM, 0, -ROOM - 1),
                floor.offset(ROOM, ROOM_HEIGHT - 1, -ROOM - 1),
                LayerBlocks.COLUMNAR_BASALT);
        level.setBlock(floor.offset(0, 2, 0), ColumnarScene.lamp(), Block.UPDATE_ALL);
        for (int y = -4; y > -DEPTH; y -= 8) {
            level.setBlock(floor.offset(0, y, 0), ColumnarScene.lamp(), Block.UPDATE_ALL);
        }
    }

    /** The outline and the cracks, aimed at the middle of a block of the west wall and at the edge between two. */
    private void aim(ClientGameTestContext context, TestServerContext server, BlockPos floor) {
        BlockPos block = floor.offset(-ROOM - 1, 1, 0);
        Vec3 eye = Vec3.atCenterOf(floor.above()).add(0.4, 0.2, 0.9);
        double face = block.getX() + 1;
        Vec3 column = new Vec3(face, block.getY() + 0.5, block.getZ() + 0.5);
        Vec3 groove = new Vec3(face, block.getY() + 0.5, block.getZ() + 0.97);
        for (boolean cracked : new boolean[] {false, true}) {
            String how = cracked ? "cracks" : "outline";
            for (Vec3 target : new Vec3[] {column, groove}) {
                ColumnarScene.look(context, server, eye, target);
                server.runOnServer(minecraftServer -> {
                    ServerPlayer player =
                            minecraftServer.getPlayerList().getPlayers().getFirst();
                    player.setGameMode(GameType.CREATIVE);
                    player.getAbilities().flying = true;
                    player.onUpdateAbilities();
                    // The breaker's own client draws its own cracks, so these are another's.
                    TestLayers.level(minecraftServer, ColumnarScene.LAYER)
                            .destroyBlockProgress(-1, block, cracked ? HALF_CRACKED : -1);
                });
                context.waitTicks(5); // tick-wait: the game mode, the crosshair's pick and the cracks reach the client
                frame(context);
                screenshot(context, how + (target == column ? "-on-column" : "-on-groove"));
            }
        }
        server.runOnServer(minecraftServer ->
                TestLayers.level(minecraftServer, ColumnarScene.LAYER).destroyBlockProgress(-1, block, -1));
    }

    /** A torch, a ladder, a sign and a lamp on the west wall, and a bolt in the roof. */
    private void hang(ClientGameTestContext context, TestServerContext server, BlockPos floor) {
        BlockPos by = floor.offset(-ROOM, 1, 0);
        set(server, by.north(2), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.EAST));
        set(server, by.north(), Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.EAST));
        set(server, by, Blocks.OAK_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, Direction.EAST));
        set(server, by.south(), ColonyBlocks.COMPANY_LAMP.defaultBlockState());
        set(server, by.above(2).east(), LayerBlocks.ROOF_BOLT.defaultBlockState());
        Vec3 eye = Vec3.atCenterOf(floor.above()).add(1.6, 0.4, 1.2);
        shoot(context, server, "hung-on-wall", eye, Vec3.atCenterOf(by).add(-0.5, 0.4, -0.3));
        shoot(
                context,
                server,
                "hung-on-wall-flat",
                Vec3.atCenterOf(by.south(2)).add(0.1, 0.3, 0.2),
                Vec3.atCenterOf(by.north(2)).add(-0.3, 0, 0));
        for (BlockPos pos :
                BlockPos.betweenClosed(by.north(2), by.south().above(2).east())) {
            set(server, pos.immutable(), Blocks.AIR.defaultBlockState());
        }
    }

    /** The film on the west wall (dug), the north wall (a cavern's lining) and the roof, seen flat. */
    private void film(ClientGameTestContext context, TestServerContext server, BlockPos floor) {
        server.runCommand("tick freeze"); // nothing grows here, so the film would take itself away
        BlockPos west = floor.offset(-ROOM, 0, 0);
        BlockPos north = floor.offset(0, 0, -ROOM);
        for (int up = 0; up < ROOM_HEIGHT; up++) {
            boolean roof = up == ROOM_HEIGHT - 1;
            for (int along = -1; along <= 2; along++) {
                set(server, west.offset(0, up, along), film(Direction.WEST, roof));
                set(server, north.offset(along, up, 0), film(Direction.NORTH, roof));
            }
        }
        for (int x = -1; x <= 1; x++) {
            set(server, floor.offset(x, ROOM_HEIGHT - 1, 0), film(Direction.UP, true));
        }
        shoot(
                context,
                server,
                "film-dug-wall-flat",
                Vec3.atCenterOf(west.offset(0, 1, 2)).add(0.05, 0.4, 0.3),
                Vec3.atCenterOf(west.offset(0, 1, -2)).add(-0.3, 0.3, 0));
        shoot(
                context,
                server,
                "film-cavern-wall-flat",
                Vec3.atCenterOf(north.offset(2, 1, 0)).add(0.3, 0.4, 0.05),
                Vec3.atCenterOf(north.offset(-2, 1, 0)).add(0, 0.3, -0.3));
        shoot(
                context,
                server,
                "film-roof-flat",
                Vec3.atCenterOf(floor.offset(2, 3, 1)).add(0.2, -0.1, 0),
                Vec3.atCenterOf(floor.offset(-2, 3, -1)).add(0, 0.4, 0));
        shoot(
                context,
                server,
                "film-dug-wall",
                Vec3.atCenterOf(floor.above()).add(1.4, 0.3, 0.8),
                Vec3.atCenterOf(west.above()));
        server.runCommand("tick unfreeze");
    }

    private static BlockState film(Direction wall, boolean roof) {
        BlockState film =
                LayerBlocks.OVERGROWTH_VENEER.defaultBlockState().setValue(MultifaceBlock.getFaceProperty(wall), true);
        return roof ? film.setValue(MultifaceBlock.getFaceProperty(Direction.UP), true) : film;
    }

    /** From a pilot's view: down the shaft in a pod, looking across it. */
    private void descend(ClientGameTestContext context, TestServerContext server, BlockPos floor) {
        at = Vec3.atBottomCenterOf(floor.below(6));
        sink = 0;
        ColumnarScene.look(context, server, at.add(0, 1, 0), at.add(0, 0, -1));
        server.runOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.SURVIVAL);
            player.getAbilities().invulnerable = true;
            player.onUpdateAbilities();
        });
        ScannerHudTest.mountFirstPlayer(server, 0);
        server.runOnServer(minecraftServer -> {
            PodEntity pod = TestEntities.vehicle(
                    minecraftServer.getPlayerList().getPlayers().getFirst(), PodEntity.class);
            pod.setYRot(NORTH);
            HELD.set(pod.getUUID());
        });
        ClientWait.until(
                context,
                "the pilot seated in the held pod",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && Math.abs(Math.abs(pod.getYRot()) - NORTH) < 1f);
        try {
            context.runOnClient(client -> {
                // The chase view a pilot flies with: in a shaft this narrow it sits at the seat.
                client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                ClientSession.player(client).setYRot(NORTH);
                ClientSession.player(client).setXRot(0f);
            });
            context.waitTicks(20); // tick-wait: the view settles before the pod sinks
            ClientWait.worldDrawn(context);
            screenshot(context, "pod-view-across");
            sink = SINK;
            framesWithinTicks(context, SEAT_TICKS, 1);
            sink = 0;
        } finally {
            HELD.set(null);
        }
    }

    /** A free eye going down the shaft: looking down it, then across it. */
    private void sinkFreely(ClientGameTestContext context, TestServerContext server, BlockPos floor) {
        Vec3 top = Vec3.atBottomCenterOf(floor.below(5)).add(0.3, 0, 0.6);
        for (boolean down : new boolean[] {true, false}) {
            ColumnarScene.look(context, server, top, top.add(-0.2, down ? -1.6 : -0.2, -1));
            screenshot(context, down ? "shaft-down" : "shaft-across");
            for (int step = 0; step < FREE_FRAMES; step++) {
                context.runOnClient(client -> {
                    var player = ClientSession.player(client);
                    player.setPos(player.position().add(0, -SINK, 0));
                    player.setOldPosAndRot();
                });
                frame(context);
            }
        }
    }

    private static void set(TestServerContext server, BlockPos pos, BlockState state) {
        server.runOnServer(minecraftServer -> TestLayers.level(minecraftServer, ColumnarScene.LAYER)
                .setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE));
    }

    private void shoot(ClientGameTestContext context, TestServerContext server, String name, Vec3 eye, Vec3 target) {
        ColumnarScene.look(context, server, eye, target);
        screenshot(context, name);
    }
}
