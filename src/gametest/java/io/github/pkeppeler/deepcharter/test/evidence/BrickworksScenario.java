package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.pod.FuseBox;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Evidence scenario "brickworks" (#2206): the ore processor before the Brickworks has power, a Mole drilling from Stone
 * Benches into the Deep Claim until the claim's fuse box shows in the wall of its bore and the drill fetches the fuse,
 * and the processor again with the Brickworks' services on it.
 */
public class BrickworksScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 4;
    private static final int TYPING_FRAMES = 45;
    private static final int HOLD_FRAMES = 10;
    private static final int X = 9900;
    private static final int Z = 3400;
    /** Rows of Stone Benches the pod bores through before the Deep Claim. */
    private static final int ABOVE = 2;

    private static final int LOOK_TICKS = 6;
    private static final int SETTLE_TICKS = 40;
    /** A 320 x 240 GUI, the smallest the game supports. */
    private static final int NARROW_WIDTH = 640;

    private static final int NARROW_HEIGHT = 480;
    /** The default window, which recorded frames keep. */
    private static final int WINDOW_WIDTH = 854;

    private static final int NARROW_SCALE = 2;

    private final UUID[] pod = new UUID[1];

    @Override
    protected String name() {
        return "brickworks";
    }

    @Override
    protected Pacing pacing() {
        return new Pacing(TICKS_PER_FRAME, TYPING_FRAMES, HOLD_FRAMES);
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            EvidenceWorld.pin(context, singleplayer);
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            BlockPos processor = singleplayer.getServer().computeOnServer(BrickworksScenario::setUpProcessor);
            processorStill(context, processor, "processor-shut");
            buildingStill(context, singleplayer, "kiln-house-shut");

            findTheFuse(context, singleplayer);
            clearOverlays(context);

            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                if (!Buildings.wake(player, Building.BRICKWORKS)) {
                    throw new AssertionError("the Brickworks should wake");
                }
                player.setGameMode(GameType.SURVIVAL);
                // arrived-ok: back beside the processor, followed by the screen's own wait
                player.teleportTo(
                        server.overworld(),
                        processor.getX() - 1.5,
                        processor.getY(),
                        processor.getZ() + 0.5,
                        Set.of(),
                        -90f,
                        0f,
                        true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            context.waitTicks(LOOK_TICKS); // tick-wait: the wake lines reach the chat
            screenshot(context, "wake-lines");
            processorStill(context, processor, "processor-awake");
            narrowStill(context, processor);
            buildingStill(context, singleplayer, "kiln-house-awake");
        }
    }

    /** The processor on a 320 x 240 GUI: a screenshot only, since a recorded frame keeps the default window. */
    private void narrowStill(ClientGameTestContext context, BlockPos processor) {
        context.getInput().resizeWindow(NARROW_WIDTH, NARROW_HEIGHT);
        context.runOnClient(client -> client.options.guiScale().set(NARROW_SCALE));
        context.waitTicks(SETTLE_TICKS); // tick-wait: the window resizes over a few frames
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(processor)));
        ClientWait.screen(context, OreProcessorScreen.class);
        OreProcessorScreen screen =
                context.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
        ClientWait.until(
                context,
                "the screen finished typing",
                client -> screen.typewriter().done());
        clearOverlays(context);
        context.takeScreenshot("processor-awake-320-wide");
        context.setScreen(() -> null);
        context.getInput().resizeWindow(WINDOW_WIDTH, NARROW_HEIGHT);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the window resizes back before the next frame
    }

    /** The kiln house from across the west street. */
    private void buildingStill(ClientGameTestContext context, TestSingleplayerContext singleplayer, String shot) {
        BlockPos centre = singleplayer
                .getServer()
                .computeOnServer(server -> Colony.placed(server)
                        .orElseThrow(() -> new AssertionError("no colony"))
                        .center());
        Vec3 feet = Vec3.atBottomCenterOf(centre.offset(-9, 1, -12));
        teleportLooking(singleplayer, feet, feet.add(0, 1.62, 0), Vec3.atCenterOf(centre.offset(-18, 3, -18)));
        ClientWait.arrived(context, singleplayer.getServer());
        ClientWait.until(context, "the town rendered", client -> client.levelRenderer.hasRenderedAllSections());
        clearOverlays(context);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the lamps and the shutter reach the client's light
        clearOverlays(context);
        still(context, shot);
    }

    private void processorStill(ClientGameTestContext context, BlockPos processor, String shot) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(processor)));
        ClientWait.screen(context, OreProcessorScreen.class);
        OreProcessorScreen screen =
                context.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
        typeOut(context, () -> screen.typewriter().done());
        still(context, shot);
        context.setScreen(() -> null);
    }

    /** A charter, a powered town and a processor beside the player, the Brickworks shut. Returns the processor. */
    private static BlockPos setUpProcessor(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        if (Charters.found(server, player.getUUID(), "Riggs and Sons").isPresent()) {
            throw new AssertionError("founding should succeed");
        }
        player.setGameMode(GameType.SURVIVAL);
        BlockPos at = player.blockPosition().relative(Direction.EAST, 2);
        server.overworld().setBlock(at, TerminalTypes.ORE_PROCESSOR.block().defaultBlockState(), 3);
        TownPowers.switchOn(server);
        TownLights.draw(server, TownPower.get(server));
        return at;
    }

    private void findTheFuse(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        int deepTop = TestLayers.zoneSpan(CampaignBands.ofLayer(1), 2).high();
        int floor = deepTop + 1 + ABOVE;
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            RoomCarver.carve(one, X - 4, X + 3, deepTop - 8, floor - 1, Z - 4, Z + 4, Blocks.STONE);
            RoomCarver.carve(one, X - 4, X + 3, floor, floor + 6, Z - 4, Z + 4, Blocks.AIR);
            server.getPlayerList().getPlayers().getFirst().teleportTo(one, X, floor, Z + 1, Set.of(), 180f, 0f, true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        ClientWait.lightSettled(context, singleplayer.getServer(), 1, X, Z, 4);
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity mole = TestEntities.create(PodRegistry.POD, one);
            mole.setPos(X, floor, Z + 1);
            mole.setYRot(180f);
            one.addFreshEntity(mole);
            if (!player.startRiding(mole)) {
                throw new AssertionError("the pilot could not board the Mole");
            }
            pod[0] = mole.getUUID();
        });
        ClientWait.until(
                context,
                "the pilot seated",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity);
        clearOverlays(context);
        context.getInput().holdKey(options -> options.keySprint);
        BlockPos[] box = new BlockPos[1];
        ClientWait.until(
                context,
                "the fuse box in the bore",
                () -> (box[0] = singleplayer.getServer().computeOnServer(server -> findBox(server, deepTop, floor)))
                        != null,
                () -> "no box");
        context.waitTicks(
                LOOK_TICKS); // tick-wait: the pod settles into the slab and the box's light reaches the client
        frame(context);
        screenshot(context, "fuse-box-from-the-seat");
        ClientWait.until(
                context,
                "the fuse in the pack",
                () -> singleplayer
                        .getServer()
                        .computeOnServer(server -> server.getPlayerList()
                                .getPlayers()
                                .getFirst()
                                .getInventory()
                                .contains(stack -> stack.is(Building.BRICKWORKS.fuse()))),
                () -> "no fuse");
        context.getInput().releaseKey(options -> options.keySprint);
        still(context, "fuse-taken");
        lavaLines(context, singleplayer);

        // The box again, where it lay, seen from inside the bore: the pod is gone so nothing hides it.
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.stopRiding();
            TestEntities.require(one, pod[0], PodEntity.class).discard();
            one.setBlockAndUpdate(
                    box[0], FuseBox.BLOCK.defaultBlockState().setValue(FuseBox.BUILDING, Building.BRICKWORKS));
            player.setGameMode(GameType.SPECTATOR);
            Vec3 eye = new Vec3(box[0].getX() + 0.6, box[0].getY() + 2.2, box[0].getZ() + 2.4);
            Aim aim = Aim.from(eye, Vec3.atCenterOf(box[0]));
            player.teleportTo(one, eye.x, eye.y - player.getEyeHeight(), eye.z, Set.of(), aim.yaw(), aim.pitch(), true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        clearOverlays(context);
        still(context, "fuse-box-where-it-lies");
    }

    /** Takes down the transmission, the toasts and the chat, which would cover the box. */
    private static void clearOverlays(ClientGameTestContext context) {
        context.runOnClient(client -> {
            client.gui.toastManager().clear();
            client.gui.hud.getChat().clearMessages(false);
            TransmissionOverlay.reset();
        });
    }

    /** Lava against the pod: the warning while the hull burns, and the line about brick once it is gone. */
    private void lavaLines(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        context.waitTicks(SETTLE_TICKS); // tick-wait: the pod comes to rest in the bore
        clearOverlays(context);
        BlockPos beside = singleplayer.getServer().computeOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            PodEntity mole = TestEntities.require(one, pod[0], PodEntity.class);
            BlockPos wall = BlockPos.containing(mole.getX() + 0.5, mole.getY() + 0.5, mole.getZ());
            one.setBlockAndUpdate(wall, Blocks.LAVA.defaultBlockState());
            return wall;
        });
        context.waitTicks(LOOK_TICKS); // tick-wait: the line reaches the chat
        screenshot(context, "lava-warning");
        singleplayer
                .getServer()
                .runOnServer(server ->
                        TestLayers.level(server, 1).setBlockAndUpdate(beside, Blocks.AIR.defaultBlockState()));
        context.waitTicks(SETTLE_TICKS); // tick-wait: the hull stops burning and the second line reaches the chat
        screenshot(context, "lava-brick-line");
    }

    private static @Nullable BlockPos findBox(MinecraftServer server, int deepTop, int floor) {
        ServerLevel one = TestLayers.level(server, 1);
        for (BlockPos pos : BlockPos.betweenClosed(X - 4, deepTop - 8, Z - 4, X + 3, floor, Z + 4)) {
            if (one.getBlockState(pos).is(FuseBox.BLOCK)) {
                return pos.immutable();
            }
        }
        return null;
    }
}
