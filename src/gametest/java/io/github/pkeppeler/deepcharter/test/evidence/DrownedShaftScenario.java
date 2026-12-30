package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.pod.LiningKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.layer.LavaHazard;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLavaWatch;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Set;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Evidence scenario "drowned-shaft" (#2792), a Badger in layer 4. Lava in the roof of its tunnel burns the hull, the
 * pilot reads which key bricks it and presses that: the readout names the roof, the roof is brick, the chat says no
 * more, a second press says that no lava gets in, and the tunnel behind stays open. Laden to 98% of its limit the pod
 * flies up its shaft through falling water. And with lava falling down its own shaft the key lays
 * no lid and says why. Both lines are shot in the default window and in the smallest GUI.
 */
public class DrownedShaftScenario extends EvidenceScenario {
    private static final int LAYER = 4;
    private static final int Z = 4500;
    /** The middles of the four sites. A Badger stands on the two columns below each and its own two. */
    private static final int TUNNEL_X = 4500;

    private static final int WET_X = 4564;
    private static final int PIT_X = 4692;
    private static final int LAVA_X = 4628;
    private static final int FLOOR_Y = TestLayers.worldY(LAYER, 100);
    private static final int TALL = 22;
    private static final int ROCK = 11;
    /** Rows over the floor of a Badger's roof. */
    private static final int ROOF = 3;

    private static final int BRICKS = 48;
    private static final int TICKS_PER_FRAME = 4;
    /** Three seconds of each state, so that a viewer can read it. */
    private static final int HOLD = 15;

    private static final int MOST_TICKS = 1200;
    private static final float FACING_EAST = -90f;
    private static final int SMALL_WIDTH = 320;
    private static final int SMALL_HEIGHT = 240;

    @Override
    protected String name() {
        return "drowned-shaft";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext game = context.worldBuilder().create()) {
            awaitWorld(context);
            roof(context, game);
            pit(context, game);
            water(context, game);
            lid(context, game);
        }
    }

    // ---- lava in a tunnel's roof ----

    private void roof(ClientGameTestContext context, TestSingleplayerContext game) {
        board(context, game, TUNNEL_X, level -> {
            cut(level, TUNNEL_X - 9, TUNNEL_X + 5, 0, ROOF - 1);
            for (int x = TUNNEL_X - 8; x <= TUNNEL_X + 5; x += 4) {
                lamp(level, x, 0);
            }
        });
        frames(context, 4);
        game.getServer()
                .runOnServer(server -> TestLayers.level(server, LAYER)
                        .setBlockAndUpdate(at(TUNNEL_X, ROOF, 0), Blocks.LAVA.defaultBlockState()));
        record(context, game, "the hull to burn", LavaHazard::touchesLava);
        context.waitTicks(3);
        // The world stands still meanwhile, or the lava runs down the tunnel while the viewer reads.
        game.getServer().runOnServer(server -> server.tickRateManager().setFrozen(true));
        frames(context, 2);
        screenshot(context, "drowned-shaft-press-r");
        small(context, "drowned-shaft-press-r-320");
        frames(context, HOLD);
        game.getServer().runOnServer(server -> server.tickRateManager().setFrozen(false));
        context.getInput().pressKey(LiningKeys.LINE);
        record(context, game, "the lining to start", PodLining::working);
        screenshot(context, "drowned-shaft-lining-roof");
        record(context, game, "the lining to end", pod -> !PodLining.working(pod));
        frames(context, 6);
        screenshot(context, "drowned-shaft-roof-bricked");
        small(context, "drowned-shaft-roof-bricked-320");
        frames(context, HOLD);
        context.getInput().pressKey(LiningKeys.LINE);
        frames(context, 3);
        screenshot(context, "drowned-shaft-second-press");
        frames(context, HOLD);
        String wrong = game.getServer().computeOnServer(server -> {
            ServerLevel level = TestLayers.level(server, LAYER);
            if (!level.getBlockState(at(TUNNEL_X, ROOF, 0)).is(SlagBrick.BLOCK)) {
                return "the lava in the roof is not bricked";
            }
            long walled = BlockPos.betweenClosedStream(at(TUNNEL_X - 9, 0, -2), at(TUNNEL_X - 3, ROOF - 1, 1))
                    .filter(cell -> level.getBlockState(cell).is(SlagBrick.BLOCK))
                    .count();
            return walled == 0 ? "" : walled + " bricks stand in the tunnel behind the pod";
        });
        require(wrong);
        // From the tunnel's end behind the pod: the way it came by, open, and the brick over it.
        game.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            pod(player).discard();
            player.setGameMode(GameType.SPECTATOR);
            player.teleportTo(player.level(), TUNNEL_X - 5, FLOOR_Y - 0.6, Z, Set.of(), FACING_EAST, -14f, true);
        });
        setHudHidden(context, true);
        frames(context, HOLD);
        screenshot(context, "drowned-shaft-way-back-open");
        setHudHidden(context, false);
    }

    // ---- a pit in the floor of a tunnel ----

    /** Lava comes along the tunnel over the pod: the key says when to press, and then bricks it at the pod. */
    private void pit(ClientGameTestContext context, TestSingleplayerContext game) {
        board(context, game, PIT_X, level -> {
            cut(level, PIT_X - 9, PIT_X + 9, 1, ROOF);
            lamp(level, PIT_X, 1);
            lamp(level, PIT_X + 4, 1);
        });
        game.getServer()
                .runOnServer(server -> TestLayers.level(server, LAYER)
                        .setBlockAndUpdate(at(PIT_X + 5, 1, 0), Blocks.LAVA.defaultBlockState()));
        context.getInput().pressKey(LiningKeys.LINE);
        context.waitTicks(4);
        screenshot(context, "drowned-shaft-pit");
        small(context, "drowned-shaft-pit-320");
        frames(context, HOLD);
        leave(game);
    }

    // ---- falling water ----

    private void water(ClientGameTestContext context, TestSingleplayerContext game) {
        board(context, game, WET_X, level -> {
            cut(level, WET_X - 2, WET_X + 1, 0, TALL);
            for (int up = 2; up < TALL; up += 3) {
                lamp(level, WET_X, up);
            }
            // Sources along the top, which run down of themselves.
            BlockPos.betweenClosed(at(WET_X - 2, TALL, -2), at(WET_X + 1, TALL, 1))
                    .forEach(cell -> level.setBlockAndUpdate(cell, Blocks.WATER.defaultBlockState()));
        });
        record(context, game, "the water to fall on the pod", pod -> pod.isInWater());
        frames(context, 8);
        game.getServer().runOnServer(server -> {
            PodEntity pod = pod(server.getPlayerList().getPlayers().getFirst());
            PodLining.modify(pod, state -> LiningStocks.state(0, 0, 0, false, false));
            pod.setCargoMass(0.98f * PodLoad.of(pod).climbLimit());
        });
        frames(context, 4);
        screenshot(context, "drowned-shaft-laden");
        frames(context, HOLD);
        context.getInput().holdKey(options -> options.keyJump);
        record(context, game, "the laden pod to climb 12 blocks", pod -> pod.getY() > FLOOR_Y + 12);
        screenshot(context, "drowned-shaft-climbs");
        context.getInput().releaseKey(options -> options.keyJump);
        leave(game);
    }

    // ---- lava down the pod's own shaft ----

    private void lid(ClientGameTestContext context, TestSingleplayerContext game) {
        board(context, game, LAVA_X, level -> {
            cut(level, LAVA_X - 2, LAVA_X + 1, 0, TALL);
            lamp(level, LAVA_X, 2);
            lamp(level, LAVA_X, 8);
            level.setBlockAndUpdate(at(LAVA_X, ROOF + 9, 0), Blocks.LAVA.defaultBlockState());
        });
        record(
                context,
                game,
                "the lava watch to read lava above",
                pod -> PodLavaWatch.reading(pod)
                        .filter(PodLavaWatch.State::above)
                        .isPresent());
        // A pocket in the wall beside the pod, which the key does cover.
        game.getServer()
                .runOnServer(server -> TestLayers.level(server, LAYER)
                        .setBlockAndUpdate(at(LAVA_X + 2, 0, 0), Blocks.LAVA.defaultBlockState()));
        context.getInput().pressKey(LiningKeys.LINE);
        record(context, game, "the lining to start", PodLining::working);
        record(context, game, "the lining to end", pod -> !PodLining.working(pod));
        context.waitTicks(2);
        screenshot(context, "drowned-shaft-lava-above");
        frames(context, HOLD);
        context.getInput().pressKey(LiningKeys.LINE);
        frames(context, 3);
        screenshot(context, "drowned-shaft-no-lid");
        frames(context, HOLD);
        context.getInput().resizeWindow(SMALL_WIDTH, SMALL_HEIGHT);
        context.waitTicks(2);
        context.getInput().pressKey(LiningKeys.LINE);
        context.waitTicks(4);
        resizedStill(context, "drowned-shaft-no-lid-320");
        context.getInput().resizeWindow(WINDOW_WIDTH, WINDOW_HEIGHT);
        context.waitTicks(2);
        context.getInput().holdKey(options -> options.keyJump);
        record(context, game, "the pod to fly up past the lava", pod -> pod.getY() > FLOOR_Y + ROOF + 10);
        context.getInput().releaseKey(options -> options.keyJump);
        long lid = game.getServer().computeOnServer(server -> {
            ServerLevel level = TestLayers.level(server, LAYER);
            return BlockPos.betweenClosedStream(at(LAVA_X - 2, 0, -2), at(LAVA_X + 1, TALL, 1))
                    .filter(cell -> level.getBlockState(cell).is(SlagBrick.BLOCK))
                    .count();
        });
        require(lid == 0 ? "" : lid + " bricks lie in the pod's own shaft");
    }

    // ---- the parts ----

    private static final int WINDOW_WIDTH = 854;
    private static final int WINDOW_HEIGHT = 480;

    private interface Cut {
        void in(ServerLevel level);
    }

    /** Rock round {@code x} with the bore of a Badger cut in it, and the player in the seat of one there. */
    private void board(ClientGameTestContext context, TestSingleplayerContext game, int x, Cut cut) {
        game.getServer().runOnServer(server -> {
            ServerLevel level = TestLayers.level(server, LAYER);
            RoomCarver.carve(
                    level, x - ROCK, x + ROCK, FLOOR_Y - 4, FLOOR_Y + TALL + 3, Z - 6, Z + 6, LayerBlocks.SILTSTONE);
            cut(level, x - 2, x + 1, 0, ROOF - 1);
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.SURVIVAL);
            player.teleportTo(level, x, FLOOR_Y, Z, Set.of(), FACING_EAST, 0f, true);
        });
        ClientWait.lightSettled(context, game.getServer(), LAYER, x, Z, ROCK);
        ClientWait.arrived(context, game.getServer());
        game.getServer().runOnServer(server -> {
            ServerLevel level = TestLayers.level(server, LAYER);
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = TestEntities.create(PodRegistry.BADGER, level);
            pod.setPos(x, FLOOR_Y, Z);
            pod.setYRot(FACING_EAST);
            level.addFreshEntity(pod);
            for (ComponentTrack track : new ComponentTrack[] {
                ComponentTrack.HULL, ComponentTrack.ENGINE, ComponentTrack.LIGHTS, ComponentTrack.CONSOLE
            }) {
                ScannerPods.fit(server, player, pod, track, 3);
            }
            pod.setHull(pod.maxHull());
            pod.setFuel(100f);
            PodLining.modify(pod, state -> LiningStocks.state(0, BRICKS, 0, false, false));
            if (!player.startRiding(pod)) {
                throw new AssertionError("the player could not mount the pod");
            }
        });
        ClientWait.until(
                context,
                "the player riding a pod in layer 4",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity
                        && TestLayers.clientIsIn(client, LAYER));
        context.runOnClient(client -> {
            client.options.setCameraType(CameraType.FIRST_PERSON);
            ClientSession.player(client).setXRot(0f);
        });
        ClientWait.worldDrawn(context);
        // What the join said is no part of this: the chat holds only what the lava makes the game say.
        context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
        clear(context);
        game.getServer().runOnServer(server -> cut.in(TestLayers.level(server, LAYER)));
        frames(context, 6);
    }

    private static void leave(TestSingleplayerContext game) {
        game.getServer()
                .runOnServer(server ->
                        pod(server.getPlayerList().getPlayers().getFirst()).discard());
    }

    /** A cell {@code up} rows over the floor and {@code dz} from the middle. */
    private static BlockPos at(int x, int up, int dz) {
        return new BlockPos(x, FLOOR_Y + up, Z + dz);
    }

    /** Opens the rows from {@code low} to {@code high}, as wide as a Badger's bore. */
    private static void cut(ServerLevel level, int fromX, int toX, int low, int high) {
        BlockPos.betweenClosed(at(fromX, low, -2), at(toX, high, 1))
                .forEach(cell -> level.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL));
    }

    /** A lamp in the wall beside the bore. */
    private static void lamp(ServerLevel level, int x, int up) {
        BlockState glow = Blocks.GLOWSTONE.defaultBlockState();
        level.setBlock(at(x, up, 2), glow, Block.UPDATE_ALL);
        level.setBlock(at(x, up, -3), glow, Block.UPDATE_ALL);
    }

    private static PodEntity pod(ServerPlayer player) {
        return TestEntities.vehicle(player, PodEntity.class);
    }

    private void frames(ClientGameTestContext context, int count) {
        for (int i = 0; i < count; i++) {
            clear(context);
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }

    /** Puts away the crew's messages, the step cards and the objective line, which a new world shows over the scene. */
    private static void clear(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
            if (ObjectiveHud.shown(client).isPresent()) {
                ObjectiveHud.toggle();
            }
        });
    }

    /** Records until {@code done} holds of the pod on the server. */
    private void record(
            ClientGameTestContext context, TestSingleplayerContext game, String what, Predicate<PodEntity> done) {
        for (int ticks = 0; ticks < MOST_TICKS; ticks += TICKS_PER_FRAME) {
            if (game.getServer()
                    .computeOnServer(server ->
                            done.test(pod(server.getPlayerList().getPlayers().getFirst())))) {
                return;
            }
            clear(context);
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
        throw new AssertionError("waited " + MOST_TICKS + " ticks for " + what);
    }

    /** A still in the smallest GUI, and the default window again. */
    private void small(ClientGameTestContext context, String name) {
        context.getInput().resizeWindow(SMALL_WIDTH, SMALL_HEIGHT);
        context.waitTicks(4);
        resizedStill(context, name);
        context.getInput().resizeWindow(WINDOW_WIDTH, WINDOW_HEIGHT);
        context.waitTicks(4);
    }

    private static void require(String wrong) {
        if (!wrong.isEmpty()) {
            throw new AssertionError(wrong);
        }
    }
}
