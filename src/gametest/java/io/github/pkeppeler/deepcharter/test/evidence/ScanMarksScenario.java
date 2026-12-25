package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.colony.plinth.FindSetsSyncPayload;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodListening;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.VoidBelow;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.scanner.explored.MapFeatures;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.FindBlocks;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Evidence scenario "scan-marks" (#2160): the big view over a cavity, with a find the claim set's perk marks and a
 * creature the fossil sensor hears. Stills of the plain view, then of the remembered map's two side views.
 */
public class ScanMarksScenario extends EvidenceScenario {
    /** The fall after the drill breaks through the 3 rows of stone: the bored row and the 10 rows of air. */
    public static final int FALL = 11;

    private static final int RADIUS = 8;
    private static final int ROOF_ROWS = 3;
    private static final int AIR_ROWS = FALL - 1;
    private static final int FEET_Y = LAYER_ROOM_Y;
    /** The map's opening scale, on {@link ExploredViewScreen#zoomTo}. */
    private static final int OPENING_SCALE = 5;

    /** The creature the server keeps moving, as the listener hears only what moves. Acts only while set. */
    private static final AtomicReference<@Nullable Entity> MOVER = new AtomicReference<>();

    static {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            Entity mover = MOVER.get();
            if (mover != null && !mover.isRemoved()) {
                mover.setPos(moverFeet());
                mover.setDeltaMovement(1, 0, 0);
            }
        });
    }

    private static Vec3 moverFeet() {
        return Vec3.atBottomCenterOf(new BlockPos(0, FEET_Y, -6));
    }

    /** Stops the creature. */
    public static void release() {
        MOVER.set(null);
    }

    @Override
    protected String name() {
        return "scan-marks";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            stage(context, singleplayer);
            try {
                open(context, ScannerViewScreen.class);
                screenshot(context, "scan-marks-plain");
                frame(context);
                close(context);
                singleplayer.getServer().runOnServer(server -> {
                    ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                    PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
                    ScannerPods.mapParts(false).forEach(part -> ScannerPods.fit(server, player, pod, part, 1));
                });
                ClientWait.until(
                        context,
                        "the map parts on the client's pod",
                        client -> client.player != null
                                && client.player.getVehicle() instanceof PodEntity pod
                                && MapFeatures.of(pod).outlines());
                open(context, ExploredViewScreen.class);
                ClientWait.until(
                        context,
                        "the whole remembered map",
                        client -> !ClientSession.screen(client, ExploredViewScreen.class)
                                .loading());
                context.waitTicks(10);
                screenshot(context, "scan-marks-map");
                frame(context);
                context.runOnClient(client -> {
                    ExploredViewScreen map = ClientSession.screen(client, ExploredViewScreen.class);
                    map.enlarge(2);
                    map.zoomTo(OPENING_SCALE + 2);
                });
                context.waitTicks(10);
                screenshot(context, "scan-marks-map-side");
                frame(context);
                close(context);
            } finally {
                release();
            }
        }
    }

    private static void open(
            ClientGameTestContext context, Class<? extends net.minecraft.client.gui.screens.Screen> view) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.screen(context, view);
        context.waitTicks(10);
    }

    private static void close(ClientGameTestContext context) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the view closed", client -> client.gui.screen() == null);
    }

    /**
     * A pod with a thermal scanner, a listener and a fossil sensor, the claim set's perk on, over a cave in layer 1,
     * facing south, with a find in the rock ahead and a creature moving behind. Call {@link #release} when done.
     */
    // seats-pod: the pod is added and boarded here, after this room's light settles
    public static void stage(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            int roof = FEET_Y - ROOF_ROWS;
            int bed = roof - AIR_ROWS - 1;
            RoomCarver.carve(one, -RADIUS, RADIUS, bed - 2, bed, -RADIUS, RADIUS, Blocks.STONE);
            RoomCarver.carve(one, -RADIUS, RADIUS, bed + 1, roof - 1, -RADIUS, RADIUS, Blocks.AIR);
            RoomCarver.carve(one, -RADIUS, RADIUS, roof, FEET_Y - 1, -RADIUS, RADIUS, Blocks.STONE);
            RoomCarver.carve(one, -RADIUS, RADIUS, FEET_Y, FEET_Y + 6, -RADIUS, RADIUS, Blocks.AIR);
            one.setBlock(
                    new BlockPos(0, FEET_Y - 1, 5),
                    FindBlocks.of(FindKind.COLONY_RELICS).in(LayerBlocks.GREEN_SHALE.defaultBlockState()),
                    Block.UPDATE_ALL);
        });
        ClientWait.lightSettled(context, singleplayer.getServer(), 1, 0, 0, RADIUS);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.SURVIVAL);
            player.teleportTo(TestLayers.level(server, 1), 0.5, FEET_Y, 0.5, Set.of(), 0f, 0f, true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = TestEntities.create(PodRegistry.POD, one);
            pod.setPos(0.5, FEET_Y, 0.5);
            one.addFreshEntity(pod);
            ScannerPods.fit(server, player, pod, ScannerTuning.DEFAULT.cavityTier());
            ScannerPods.fit(server, player, pod, ComponentTrack.LISTENER, 1);
            ScannerPods.fit(server, player, pod, ComponentTrack.FOSSIL_SENSOR, 1);
            pod.setFuel(100f);
            Entity stand = TestEntities.create(EntityTypes.ARMOR_STAND, one);
            stand.setNoGravity(true);
            stand.setPos(moverFeet());
            one.addFreshEntity(stand);
            MOVER.set(stand);
            if (!player.startRiding(pod)) {
                throw new AssertionError("the player could not mount the pod");
            }
            // After the founding's own sync, which says no set is done.
            ServerPlayNetworking.send(player, new FindSetsSyncPayload(Set.of(FindKind.CLAIM_TOOLS), Optional.empty()));
        });
        ClientWait.until(
                context,
                "the cavity and the heard creature on the client's pod",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && pod.onGround()
                        && VoidBelow.sensed(pod).isPresent()
                        && !PodListening.heard(pod).isEmpty());
        context.waitTicks(ScannerTuning.DEFAULT.rescanTicks() + 2);
    }
}
