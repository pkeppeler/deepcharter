package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
 * in the rock (which would cover a first-person view with it), and a still of each view is kept. Then the tug creeps
 * off the wall and back onto it, and the pilot slides off its seat bone and back with no jump in the view.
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
    /**
     * How far the tug creeps each tick, off the wall and back onto it: slow, so a seat that jumped between its bone and
     * the wall would jump several times farther than the tug moved that tick.
     */
    private static final double CREEP = 0.02;
    /** Ticks of creep each way: the tug ends 0.3 off the wall, past the 0.14 its pilot's eyes reach behind its box. */
    private static final int CREEP_TICKS = 15;
    /** Ticks the client is given to bring its tug to where the server put it, after a creep. */
    private static final int CATCH_UP_TICKS = 40;
    /** How near the server's tug the client's counts as arrived: a move packet carries a position in 4096ths. */
    private static final double ARRIVED = 1e-3;
    /** Float error allowed in the creep's comparisons. */
    private static final double SLACK = 1e-6;

    /**
     * The client on one tick of the creep: where its tug was, how far its pilot sat from the tug's middle and from its
     * seat bone, along z, and whether the pilot's eyes were in rock.
     */
    private record Sample(double tugZ, double offset, double offSeat, boolean inWall) {}

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        PodEntity[] creeping = {null};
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
                creeping[0] = tug;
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
            PodEntity tug = creeping[0];
            List<Sample> samples = new ArrayList<>();
            samples.add(context.computeOnClient(TugPilotHeadroomClientTest::sample));
            creep(context, singleplayer, tug, CREEP, samples);
            creep(context, singleplayer, tug, -CREEP, samples);
            expectASmoothSeat(samples);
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
        Vec3 seat = seatBone(tug);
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

    /**
     * The server moves {@code tug} by {@code step} along z each tick for {@link #CREEP_TICKS}, as its movement would,
     * and the client is sampled each tick until its tug is where the server's is.
     */
    private static void creep(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            PodEntity tug,
            double step,
            List<Sample> samples) {
        for (int i = 0; i < CREEP_TICKS; i++) {
            singleplayer.getServer().runOnServer(server -> tug.setPos(tug.getX(), tug.getY(), tug.getZ() + step));
            context.waitTick(); // tick-wait: one step of the creep each tick
            samples.add(context.computeOnClient(TugPilotHeadroomClientTest::sample));
        }
        double to = singleplayer.getServer().computeOnServer(server -> tug.getZ());
        for (int i = 0; Math.abs(samples.getLast().tugZ() - to) > ARRIVED; i++) {
            if (i == CATCH_UP_TICKS) {
                throw new AssertionError("The client's tug is at z "
                        + samples.getLast().tugZ() + " " + CATCH_UP_TICKS + " ticks after the server put it at " + to);
            }
            context.waitTick(); // tick-wait: the client glides its tug to the server's last move, sampled each tick
            samples.add(context.computeOnClient(TugPilotHeadroomClientTest::sample));
        }
    }

    /** Where the tug's seat bone sits from its middle, turned as the tug faces. */
    private static Vec3 seatBone(PodEntity tug) {
        return tug.getType().getDimensions().attachments().getClamped(EntityAttachment.PASSENGER, 0, tug.getYRot());
    }

    private static Sample sample(Minecraft client) {
        var player = ClientSession.player(client);
        if (!(player.getVehicle() instanceof PodEntity tug)) {
            throw new AssertionError("The pilot left the tug during the creep: " + ClientWait.describe(client));
        }
        Vec3 seat = seatBone(tug);
        double offset = player.getZ() - tug.getZ();
        return new Sample(tug.getZ(), offset, offset - seat.z, player.isInWall());
    }

    /**
     * Across the creep off the wall and back, the pilot's eyes stay out of the rock, its place in the tug moves no
     * faster than the tug does (so leaving its seat bone at the wall, and coming back to it, never jumps the view), and
     * it leaves the bone once and comes back once, with no flicker between the two.
     */
    private static void expectASmoothSeat(List<Sample> samples) {
        int switches = 0;
        for (int i = 0; i < samples.size(); i++) {
            Sample now = samples.get(i);
            if (now.inWall()) {
                throw new AssertionError(String.format(
                        Locale.ROOT,
                        "Tick %d of the creep: the client draws the pilot's eyes in the wall, the tug at z %.4f",
                        i,
                        now.tugZ()));
            }
            if (i == 0) {
                continue;
            }
            Sample was = samples.get(i - 1);
            double moved = Math.abs(now.tugZ() - was.tugZ());
            double shifted = Math.abs(now.offset() - was.offset());
            if (shifted > moved + SLACK) {
                throw new AssertionError(String.format(
                        Locale.ROOT,
                        "Tick %d of the creep: the pilot shifts %.4f in the tug while the tug moves %.4f, a jump in"
                                + " the view (the tug at z %.4f, the pilot %.4f off its seat bone)",
                        i,
                        shifted,
                        moved,
                        now.tugZ(),
                        now.offSeat()));
            }
            if (onSeat(now) != onSeat(was)) {
                switches++;
            }
        }
        if (switches != 2) {
            throw new AssertionError("Off the wall and back, the pilot left its seat bone or came back to it "
                    + switches + " times, not once each way: " + samples);
        }
    }

    private static boolean onSeat(Sample sample) {
        return Math.abs(sample.offSeat()) <= SLACK;
    }

    private static void expectEyesClearOfTheWall(Minecraft client, CameraType view) {
        var player = ClientSession.player(client);
        if (player.isInWall()) {
            throw new AssertionError("In " + view
                    + " the client draws the tug's pilot with its eyes in the bore wall at " + player.getEyePosition());
        }
    }
}
