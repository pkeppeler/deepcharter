package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.phys.Vec3;

/**
 * Client GameTest for #1956: the friends' host suffocated in a rescue tug against the wall of a Mole's bore, frozen in
 * a view of rock, while the tug's own box stood clear of the wall. A real client seats its player in a tug whose tail
 * is flush with the wall of a bore two blocks square, where the seat bone alone would put the pilot's eyes in the rock,
 * and holds it there in first person and in the chase view: the pilot takes no harm, the client never draws its eyes
 * in the rock (which would cover a first-person view with it), and a still of each view is kept.
 */
public class TugPilotHeadroomClientTest implements FabricClientGameTest {
    private static final int FEET_Y = TestLayers.worldY(1, 10);
    /** The bore's first column and row: it is {@link #BORE_WIDTH} blocks square, from here east and south. */
    private static final int BORE_LOW = -1;
    /** A Mole's bore: two blocks square. */
    private static final int BORE_WIDTH = 2;
    /** Rows of air in the bore over its floor. */
    private static final int BORE_ROWS = 8;
    /** The row of the bore's lamps above the floor: over the tug, the pilot's head and the chase camera. */
    private static final int LAMP_ROW = 5;

    private static final int LAMP_LEVEL = 12;
    /** Vanilla's suffocation box round a player's eyes: 0.8 of its 0.6 width. */
    private static final double EYE_HALF = 0.24;
    /** Ticks each view is held: vanilla suffocation takes one health in every ten, so a buried pilot loses some. */
    private static final int HELD_TICKS = 40;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40); // tick-wait: the world settles before the bore is carved
            singleplayer.getServer().runOnServer(server -> carveBore(TestLayers.level(server, 1)));
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, 0, 0, BORE_WIDTH);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(TestLayers.level(server, 1), 0, FEET_Y, 0, Set.of(), 0f, 0f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity tug = TestEntities.create(PodRegistry.TUG, one);
                // Facing south, its tail flush with the north wall: the pilot's seat is behind the middle.
                tug.setPos(BORE_LOW + BORE_WIDTH / 2.0, FEET_Y, BORE_LOW + tug.getBbWidth() / 2);
                tug.setYRot(0f);
                tug.setNoGravity(true);
                one.addFreshEntity(tug);
                expectTheSeatBoneReachesTheWall(tug);
                if (!player.startRiding(tug)) {
                    throw new AssertionError("the player could not board the tug");
                }
            });
            ClientWait.until(
                    context,
                    "the pilot seated in the tug in layer 1",
                    client -> client.player != null
                            && client.player.getVehicle() instanceof PodEntity
                            && TestLayers.clientIsIn(client, 1)
                            && client.gui.screen() == null);
            held(context, CameraType.FIRST_PERSON, "tug-pilot-headroom-first-person");
            held(context, CameraType.THIRD_PERSON_BACK, "tug-pilot-headroom-chase");
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                if (player.getHealth() < player.getMaxHealth()) {
                    throw new AssertionError("The pilot of a tug backed against the bore wall suffocates: health "
                            + player.getHealth() + " of " + player.getMaxHealth() + " after " + 2 * HELD_TICKS
                            + " ticks, eyes at " + player.getEyePosition());
                }
                if (player.isInWall()) {
                    throw new AssertionError("The server has the tug's pilot with its eyes in the bore wall at "
                            + player.getEyePosition());
                }
            });
        }
    }

    /** A stone bore at {@link #BORE_LOW}, walled one block thick, with lamps over the tug. */
    private static void carveBore(ServerLevel one) {
        int high = BORE_LOW + BORE_WIDTH - 1;
        RoomCarver.carve(
                one, BORE_LOW - 1, high + 1, FEET_Y - 1, FEET_Y + BORE_ROWS, BORE_LOW - 1, high + 1, Blocks.STONE);
        RoomCarver.carve(one, BORE_LOW, high, FEET_Y, FEET_Y + BORE_ROWS - 1, BORE_LOW, high, Blocks.AIR);
        // The campaign type has no ambient light of its own (a layer's dark is its biome's), so the bore carries
        // lamps to be seen by.
        for (BlockPos lamp :
                BlockPos.betweenClosed(BORE_LOW, FEET_Y + LAMP_ROW, BORE_LOW, high, FEET_Y + LAMP_ROW, high)) {
            one.setBlock(
                    lamp, Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, LAMP_LEVEL), Block.UPDATE_ALL);
        }
    }

    /** The case is real: the tug's seat bone, turned as the tug faces, puts a seated player's eyes past the wall. */
    private static void expectTheSeatBoneReachesTheWall(PodEntity tug) {
        Vec3 seat =
                tug.getType().getDimensions().attachments().getClamped(EntityAttachment.PASSENGER, 0, tug.getYRot());
        double eyesReach = tug.getZ() + seat.z - EYE_HALF;
        if (eyesReach >= BORE_LOW) {
            throw new AssertionError("The tug's seat bone no longer puts its pilot's eyes past the north wall (they"
                    + " reach " + eyesReach + ", the wall is at " + BORE_LOW + "): the case tests nothing");
        }
    }

    /** Holds the tug against the wall in {@code view} for {@link #HELD_TICKS}, keeps a still, checks the client. */
    private static void held(ClientGameTestContext context, CameraType view, String still) {
        context.runOnClient(client -> {
            client.options.setCameraType(view);
            ClientSession.player(client).setYRot(0f);
            ClientSession.player(client).setXRot(10f);
            client.gui.toastManager().clear();
        });
        context.waitTicks(HELD_TICKS); // tick-wait: the tug is held against the wall, as the host's was
        ClientWait.until(
                context,
                "every section in view rendered",
                client -> client.gui.screen() == null && client.levelRenderer.hasRenderedAllSections());
        context.takeScreenshot(still);
        context.runOnClient(client -> expectEyesClearOfTheWall(client, view));
    }

    private static void expectEyesClearOfTheWall(Minecraft client, CameraType view) {
        var player = ClientSession.player(client);
        if (player.isInWall()) {
            throw new AssertionError("In " + view
                    + " the client draws the tug's pilot with its eyes in the bore wall at " + player.getEyePosition());
        }
    }
}
