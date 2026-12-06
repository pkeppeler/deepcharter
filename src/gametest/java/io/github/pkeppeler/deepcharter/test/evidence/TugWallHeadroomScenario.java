package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;

/**
 * Evidence scenario "tug-wall-headroom" for #1956: a rescue tug in a Mole's bore, two blocks wide, backs until its tail
 * is flush with the bore's end wall, as backing with S does, waits there and pulls away. The server moves the tug, as
 * its movement does (ADR 0075). The pilot is in survival. First person: before the fix the pilot's eyes go into the
 * wall behind it, the rock covers the view and the hearts drain; with it the view stops at the wall. Stills at the
 * wall in first person, in the chase view and in the chase view turned to the side.
 */
public class TugWallHeadroomScenario extends EvidenceScenario {
    private static final int FLOOR_Y = LAYER_ROOM_Y;
    /** The bore's first column and row: two blocks wide from here east, {@link #BORE_LENGTH} long from here south. */
    private static final int BORE_LOW = -1;

    private static final int BORE_WIDTH = 2;
    private static final int BORE_LENGTH = 7;
    private static final int BORE_ROWS = 6;
    /** The row of the bore's lamps above its floor, over the pilot's head. */
    private static final int LAMP_ROW = 4;

    private static final int LAMP_LEVEL = 13;
    /** A full tank, so the cockpit shows no fuel warning over the view. */
    private static final float FULL_TANK = 100f;
    /** How far the tug's tail starts from the end wall. */
    private static final double START_GAP = 1.2;
    /** Ticks the tug takes to close {@link #START_GAP}: 0.04 a tick. */
    private static final int MOVE_TICKS = 30;
    /** Ticks the tug waits at the wall in first person: vanilla's suffocation takes a health in every ten. */
    private static final int AT_WALL_TICKS = 40;
    /** Ticks each chase view is held at the wall. */
    private static final int CHASE_TICKS = 16;

    private static final int TICKS_PER_FRAME = 2;
    private static final float LOOK_DOWN = 10f;
    /** Facing south, as the tug does: its tail, and its pilot's back, are to the end wall. */
    private static final float SOUTH = 0f;
    /** A quarter turn left of the tug: the chase camera then stands beside the pilot, with the end wall in view. */
    private static final float EAST = -90f;

    @Override
    protected String name() {
        return "tug-wall-headroom";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            EvidenceWorld.pin(context, singleplayer);
            singleplayer.getServer().runOnServer(server -> carveBore(TestLayers.level(server, 1)));
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, 0, BORE_LENGTH / 2, BORE_LENGTH);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(TestLayers.level(server, 1), 0, FLOOR_Y, BORE_LENGTH / 2.0, Set.of(), 0f, 0f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            PodEntity[] made = {null};
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                PodEntity tug = TestEntities.create(PodRegistry.TUG, one);
                tug.setPos(BORE_LOW + BORE_WIDTH / 2.0, FLOOR_Y, flush(tug) + START_GAP);
                tug.setYRot(SOUTH);
                tug.setNoGravity(true);
                tug.setFuel(FULL_TANK);
                one.addFreshEntity(tug);
                if (!server.getPlayerList().getPlayers().getFirst().startRiding(tug)) {
                    throw new AssertionError("the player could not board the tug");
                }
                made[0] = tug;
            });
            PodEntity tug = made[0];
            ClientWait.until(
                    context,
                    "the pilot seated in the tug in layer 1",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity
                            && TestLayers.clientIsIn(client, 1)
                            && client.gui.screen() == null);
            view(context, CameraType.FIRST_PERSON, SOUTH);
            ClientWait.until(
                    context, "every section in view rendered", client -> client.levelRenderer.hasRenderedAllSections());
            record(context, 10);
            move(context, singleplayer, tug, flush(tug) + START_GAP, flush(tug));
            record(context, AT_WALL_TICKS / TICKS_PER_FRAME);
            screenshot(context, "tug-wall-headroom-first-person");
            view(context, CameraType.THIRD_PERSON_BACK, SOUTH);
            record(context, CHASE_TICKS / TICKS_PER_FRAME);
            screenshot(context, "tug-wall-headroom-chase");
            view(context, CameraType.THIRD_PERSON_BACK, EAST);
            record(context, CHASE_TICKS / TICKS_PER_FRAME);
            screenshot(context, "tug-wall-headroom-chase-side");
            view(context, CameraType.FIRST_PERSON, SOUTH);
            move(context, singleplayer, tug, flush(tug), flush(tug) + START_GAP);
            record(context, 10);
        }
    }

    /** Where the tug's middle is when its tail is flush with the end wall. */
    private static double flush(PodEntity tug) {
        return BORE_LOW + tug.getBbWidth() / 2;
    }

    /** The server moves the tug evenly from {@code from} to {@code to} along z over {@link #MOVE_TICKS}, one frame each two ticks. */
    private void move(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            PodEntity tug,
            double from,
            double to) {
        for (int i = 1; i <= MOVE_TICKS; i++) {
            double z = from + (to - from) * i / MOVE_TICKS;
            singleplayer.getServer().runOnServer(server -> tug.setPos(tug.getX(), tug.getY(), z));
            context.waitTick(); // tick-wait: one step of the move each tick
            if (i % TICKS_PER_FRAME == 0) {
                frame(context);
            }
        }
    }

    private void record(ClientGameTestContext context, int frames) {
        for (int i = 0; i < frames; i++) {
            context.waitTicks(TICKS_PER_FRAME); // tick-wait: the frames of a recording come at an even pace
            frame(context);
        }
    }

    private static void view(ClientGameTestContext context, CameraType camera, float yaw) {
        context.runOnClient(client -> {
            client.options.setCameraType(camera);
            ClientSession.player(client).setYRot(yaw);
            ClientSession.player(client).yRotO = yaw;
            ClientSession.player(client).setXRot(LOOK_DOWN);
            ClientSession.player(client).xRotO = LOOK_DOWN;
            client.gui.toastManager().clear();
        });
    }

    /** A stone bore at {@link #BORE_LOW}, walled one block thick, with lamps along it. */
    private static void carveBore(ServerLevel one) {
        int east = BORE_LOW + BORE_WIDTH - 1;
        int south = BORE_LOW + BORE_LENGTH - 1;
        RoomCarver.carve(
                one, BORE_LOW - 1, east + 1, FLOOR_Y - 1, FLOOR_Y + BORE_ROWS, BORE_LOW - 1, south + 1, Blocks.STONE);
        RoomCarver.carve(one, BORE_LOW, east, FLOOR_Y, FLOOR_Y + BORE_ROWS - 1, BORE_LOW, south, Blocks.AIR);
        for (BlockPos lamp :
                BlockPos.betweenClosed(BORE_LOW, FLOOR_Y + LAMP_ROW, BORE_LOW, east, FLOOR_Y + LAMP_ROW, south)) {
            one.setBlock(
                    lamp, Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, LAMP_LEVEL), Block.UPDATE_ALL);
        }
    }
}
