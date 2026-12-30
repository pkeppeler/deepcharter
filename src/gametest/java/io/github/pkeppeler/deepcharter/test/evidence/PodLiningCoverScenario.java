package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.pod.LiningKeys;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLavaWatch;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "pod-lining-cover" (#1673, #1667): a Mole rests in a chamber of its own size under a chimney of
 * one cell, too narrow for a pod to have come by. Lava runs in the east wall of its ring below its feet, an open cave
 * is in the west wall, and lava pours down the chimney. One press of the lining key lays the lid over the pod (the
 * readout says LINING ROOF), then bricks over the lava in the ring (LINING LAVA), and stops by itself with the cave
 * still open. A second press lines the rest of the ring (LINING RING).
 */
public class PodLiningCoverScenario extends EvidenceScenario {
    private static final int X = 4500;
    private static final int Z = 4900;
    /** The pod's feet: the chamber's floor, well under the room the scenario shares its Y with. */
    private static final int FEET_Y = LAYER_ROOM_Y - 12;
    /** A Mole's box is 3 tall: the lid is the row over it. */
    private static final int LID_Y = FEET_Y + 3;
    /** The lava source that pours down the chimney, five rows over the lid: the watch reads it well before it lands. */
    private static final int SOURCE_Y = LID_Y + 5;

    private static final int RADIUS = 5;
    private static final int TICKS_PER_FRAME = 4;
    private static final int MAX_TICKS = 2000;
    private static final int BRICKS = 24;
    private static final float LOOK_DOWN = 20f;
    /** Facing west, at the cave. */
    private static final float FACING_WEST = 90f;

    @Override
    protected String name() {
        return "pod-lining-cover";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                build(one);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(one, X, FEET_Y, Z, Set.of(), FACING_WEST, LOOK_DOWN, true);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, X, Z, RADIUS);
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(X, FEET_Y, Z);
                pod.setYRot(FACING_WEST);
                one.addFreshEntity(pod);
                pod.setFuel(100f);
                PodLining.modify(pod, state -> LiningStocks.state(0, BRICKS, 0, false, false));
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(
                    context,
                    "the player riding a pod in layer 1",
                    client -> client.player != null
                            && client.player.getVehicle() instanceof PodEntity
                            && TestLayers.clientIsIn(client, 1));
            context.runOnClient(client -> {
                client.options.setCameraType(CameraType.FIRST_PERSON);
                ClientSession.player(client).setXRot(LOOK_DOWN);
            });
            tickFrames(context, 10);

            // Lava pours down the chimney. The lava watch reads it from above, so the lining lays the lid first.
            singleplayer
                    .getServer()
                    .runOnServer(server -> TestLayers.level(server, 1)
                            .setBlock(new BlockPos(X, SOURCE_Y, Z), Blocks.LAVA.defaultBlockState(), Block.UPDATE_ALL));
            awaitServer(
                    context,
                    singleplayer,
                    "the lava watch reading lava from above",
                    pod -> PodLavaWatch.reading(pod)
                            .filter(PodLavaWatch.State::above)
                            .isPresent());
            context.getInput().pressKey(LiningKeys.LINE);
            awaitReadout(context, "hud.deepcharter.pod.lining_lid");
            screenshot(context, "pod-lining-cover-lid");
            awaitReadout(context, "hud.deepcharter.pod.lining_lava");
            screenshot(context, "pod-lining-cover-lava");
            awaitServer(context, singleplayer, "the cover lining to stop", pod -> !PodLining.working(pod));
            tickFrames(context, 6);
            String covered = singleplayer.getServer().computeOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                PodLining.State state = PodLining.of(pod(server));
                long lid = lid().stream()
                        .filter(cell -> one.getBlockState(cell).is(SlagBrick.BLOCK))
                        .count();
                long lava = east().stream()
                        .filter(cell -> one.getBlockState(cell).is(SlagBrick.BLOCK))
                        .count();
                long cave = west().stream()
                        .filter(cell -> one.getBlockState(cell).isAir())
                        .count();
                return lid == 1 && lava == 2 && cave == 4 && state.used() == 3
                        ? ""
                        : "lid " + lid + " of 1, lava " + lava + " of 2, cave cells open " + cave + " of 4, " + state;
            });
            if (!covered.isEmpty()) {
                throw new AssertionError(
                        "One press should lay the lid and cover the lava, then stop with the cave open: " + covered);
            }
            screenshot(context, "pod-lining-cover-stopped");

            // A second press, with no lava in reach, lines the whole ring: the cave cells.
            context.getInput().pressKey(LiningKeys.LINE);
            awaitReadout(context, "hud.deepcharter.pod.lining_ring");
            screenshot(context, "pod-lining-cover-ring");
            awaitServer(context, singleplayer, "the ring lining to stop", pod -> !PodLining.working(pod));
            tickFrames(context, 6);
            String ring = singleplayer.getServer().computeOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                PodEntity pod = pod(server);
                long bricked = west().stream()
                        .filter(cell -> one.getBlockState(cell).is(SlagBrick.BLOCK))
                        .count();
                return bricked == 4 && pod.hull() == pod.maxHull()
                        ? ""
                        : "cave cells bricked " + bricked + " of 4, hull " + pod.hull() + " of " + pod.maxHull();
            });
            if (!ring.isEmpty()) {
                throw new AssertionError("The second press should brick the cave, with no hull lost: " + ring);
            }
            screenshot(context, "pod-lining-cover-done");
        }
    }

    private static PodEntity pod(MinecraftServer server) {
        return TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class);
    }

    /** Records frames until {@code done} holds for the pilot's pod on the server. */
    private void awaitServer(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            String what,
            Predicate<PodEntity> done) {
        for (int ticks = 0; ticks < MAX_TICKS; ticks += TICKS_PER_FRAME) {
            if (singleplayer.getServer().computeOnServer(server -> done.test(pod(server)))) {
                return;
            }
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
        throw new AssertionError("Timed out waiting for " + what);
    }

    /** Records frames until the client's LINING line is the one with {@code key}. */
    private void awaitReadout(ClientGameTestContext context, String key) {
        for (int ticks = 0; ticks < MAX_TICKS; ticks++) {
            boolean shown = context.computeOnClient(client -> client.player != null
                    && client.player.getVehicle() instanceof PodEntity pod
                    && PodStatusHud.liningLine(pod)
                            .map(Component::getContents)
                            .filter(contents -> contents instanceof TranslatableContents translatable
                                    && translatable.getKey().equals(key))
                            .isPresent());
            if (shown) {
                return;
            }
            context.waitTicks(1);
            if (ticks % TICKS_PER_FRAME == 0) {
                frame(context);
            }
        }
        throw new AssertionError("The readout never showed " + key);
    }

    /** The 2 x 2 row over the pod's box: rock, but for the lowest cell of the chimney. */
    private static List<BlockPos> lid() {
        return List.of(
                new BlockPos(X - 1, LID_Y, Z - 1),
                new BlockPos(X, LID_Y, Z - 1),
                new BlockPos(X - 1, LID_Y, Z),
                new BlockPos(X, LID_Y, Z));
    }

    /**
     * The lava in the east wall of the ring, in the slab under the pod's feet: sealed in rock, so it stays put until
     * the drill would open the slab.
     */
    private static List<BlockPos> east() {
        return List.of(new BlockPos(X + 1, FEET_Y - 1, Z - 1), new BlockPos(X + 1, FEET_Y - 1, Z));
    }

    /** The cave in the west wall of the ring, two rows from the pod's feet. */
    private static List<BlockPos> west() {
        return List.of(
                new BlockPos(X - 2, FEET_Y, Z - 1),
                new BlockPos(X - 2, FEET_Y, Z),
                new BlockPos(X - 2, FEET_Y + 1, Z - 1),
                new BlockPos(X - 2, FEET_Y + 1, Z));
    }

    /**
     * A block of stone with the pod's 2 x 2 chamber and the chimney up from it, a cave two cells deep in the west
     * wall at the pod's feet, a lava pocket sealed in the east wall, and lamps so the walls show.
     */
    private static void build(ServerLevel level) {
        RoomCarver.carve(level, X - RADIUS, X + RADIUS, FEET_Y - 2, SOURCE_Y + 2, Z - RADIUS, Z + RADIUS, Blocks.STONE);
        RoomCarver.carve(
                level,
                new BlockPos(X - 1, FEET_Y, Z - 1),
                new BlockPos(X, LID_Y - 1, Z),
                Blocks.AIR.defaultBlockState(),
                Block.UPDATE_ALL);
        RoomCarver.carve(
                level,
                new BlockPos(X, LID_Y, Z),
                new BlockPos(X, SOURCE_Y + 1, Z),
                Blocks.AIR.defaultBlockState(),
                Block.UPDATE_ALL);
        RoomCarver.carve(
                level,
                new BlockPos(X - 3, FEET_Y, Z - 1),
                new BlockPos(X - 2, FEET_Y + 1, Z),
                Blocks.AIR.defaultBlockState(),
                Block.UPDATE_ALL);
        for (BlockPos cell : east()) {
            level.setBlock(cell, Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        for (BlockPos lamp : new BlockPos[] {
            new BlockPos(X - 4, FEET_Y + 1, Z),
            new BlockPos(X - 1, FEET_Y + 2, Z - 2),
            new BlockPos(X, FEET_Y + 2, Z + 1)
        }) {
            level.setBlock(lamp, Blocks.GLOWSTONE.defaultBlockState(), Block.UPDATE_ALL);
        }
    }
}
