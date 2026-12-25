package io.github.pkeppeler.deepcharter.test.evidence;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredXrayProbe;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewScreen;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.plinth.FindSetsSyncPayload;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodListening;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.VoidBelow;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.scanner.explored.MapFeatures;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientPacks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.FindBlocks;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestPacks;
import io.github.pkeppeler.deepcharter.test.support.WaypointScene;
import io.github.pkeppeler.deepcharter.test.support.XrayMapScene;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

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

    /** Where a second creature is heard: beside the plane of the pod's scan, east of it. */
    public static final BlockPos BESIDE = new BlockPos(19, FEET_Y, 0);

    /** The claim set's vault: ahead of the pod, past the scan's cells, and beside its plane. */
    public static final BlockPos VAULT = new BlockPos(10, FEET_Y - 4, 40);

    /** A place for the vault inside the scan's cells, still 10 blocks beside its plane. */
    public static final BlockPos VAULT_INSIDE = new BlockPos(10, FEET_Y - 4, 20);

    /** Where the creature behind the pod is held: in the scan's plane, unless a test walks it elsewhere. */
    private static final BlockPos BEHIND = new BlockPos(0, FEET_Y, -6);

    private static final AtomicReference<BlockPos> WALKER = new AtomicReference<>(BEHIND);

    /** Walks the first creature to {@code at}, until {@link #release}. */
    public static void walkTo(BlockPos at) {
        WALKER.set(at);
    }

    /** The creatures the server keeps moving, as the listener hears only what moves: behind, then beside. */
    private static final AtomicReference<List<Entity>> MOVERS = new AtomicReference<>(List.of());

    static {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            List<Entity> movers = MOVERS.get();
            for (int i = 0; i < movers.size(); i++) {
                Entity mover = movers.get(i);
                if (!mover.isRemoved()) {
                    mover.setPos(Vec3.atBottomCenterOf(i == 0 ? WALKER.get() : BESIDE));
                    mover.setDeltaMovement(1, 0, 0);
                }
            }
        });
    }

    /** Stops the creatures. */
    public static void release() {
        MOVERS.set(List.of());
        WALKER.set(BEHIND);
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
                // The pilot's own view of the scanner, in the cockpit's window and on the plain panel.
                quiet(context);
                screenshot(context, "scan-marks-cockpit");
                ClientPacks.enable(context, TestPacks.COCKPIT_OFF);
                context.waitTicks(10);
                screenshot(context, "scan-marks-panel");
                ClientPacks.disable(context, TestPacks.COCKPIT_OFF);
                context.waitTicks(10);
                open(context, ScannerViewScreen.class);
                screenshot(context, "scan-marks-plain");
                frame(context);
                close(context);
                fitMapParts(context, singleplayer);
                open(context, ExploredViewScreen.class);
                awaitWholeMap(context);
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
                pointAtVault(context);
                screenshot(context, "scan-marks-hover");
                context.getInput().setCursorPos(0, 0);
                context.runOnClient(client -> {
                    ExploredViewScreen map = ClientSession.screen(client, ExploredViewScreen.class);
                    map.enlarge(3);
                    map.zoomTo(OPENING_SCALE);
                });
                context.waitTicks(10);
                screenshot(context, "scan-marks-above");
                context.getInput().resizeWindow(640, 480);
                context.waitTicks(10);
                context.runOnClient(client -> {
                    ExploredViewScreen map = ClientSession.screen(client, ExploredViewScreen.class);
                    map.enlarge(2);
                    map.zoomTo(OPENING_SCALE);
                });
                context.waitTicks(10);
                resizedStill(context, "scan-marks-small");
                moveVault(context, singleplayer, VAULT_INSIDE);
                pointAtVault(context);
                resizedStill(context, "scan-marks-vault-inside");
                close(context);
                inThreeD(context, singleplayer);
            } finally {
                release();
            }
        }
    }

    /** The same marks with the x-ray (#2292), which has no place for the vault. */
    private void inThreeD(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        WaypointScene.fit(singleplayer, ComponentTrack.MAP_XRAY);
        ClientWait.until(
                context,
                "the x-ray on the client's pod",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                        && MapFeatures.of(pod).xray());
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(10);
        open(context, ExploredViewScreen.class);
        awaitWholeMap(context);
        ExploredViewScreen map = XrayMapScene.current(context);
        context.runOnClient(client -> {
            map.enlarge(1);
            map.zoomTo(OPENING_SCALE + 2);
        });
        XrayMapScene.show(context, map);
        resizedStill(context, "scan-marks-3d");
        moveVault(context, singleplayer, VAULT_INSIDE);
        context.getInput().resizeWindow(640, 480);
        context.waitTicks(10);
        resizedStill(context, "scan-marks-3d-small");
        // With a cut of the player's own, which X would keep, the line on the vault names C too.
        context.runOnClient(client -> map.moveTo(map.crosshair().offset(6, -2, 6)));
        context.waitTicks(3);
        resizedStill(context, "scan-marks-3d-cut");
        RealInput.key(context, InputConstants.KEY_C, 0);
        RealInput.key(context, InputConstants.KEY_X, 0);
        context.waitTicks(3);
        resizedStill(context, "scan-marks-c-then-x");
        context.runOnClient(client -> ExploredXrayProbe.forgetHowItWasLeft());
        close(context);
    }

    /** Waits out the transmissions that founding and boarding fire. */
    private static void quiet(ClientGameTestContext context) {
        for (int round = 0; round < 8; round++) {
            context.runOnClient(client -> TransmissionOverlay.reset());
            context.waitTicks(20); // tick-wait: the transmissions arrive over several seconds
        }
        context.runOnClient(client -> client.gui.toastManager().clear());
    }

    /** Tells the client the claim set is done and where its vault is. Server thread. */
    private static void sendSets(ServerPlayer player, ServerLevel level, BlockPos vault) {
        ServerPlayNetworking.send(
                player,
                new FindSetsSyncPayload(
                        Set.of(FindKind.CLAIM_TOOLS), Optional.of(GlobalPos.of(level.dimension(), vault))));
    }

    /** Moves the vault the client knows of to {@code vault}, and waits for a scan that shows it. */
    public static void moveVault(ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos vault) {
        singleplayer
                .getServer()
                .runOnServer(server ->
                        sendSets(server.getPlayerList().getPlayers().getFirst(), TestLayers.level(server, 1), vault));
        context.waitTicks(ScannerTuning.DEFAULT.rescanTicks() + 4);
    }

    /** Fits the parts that make the big view the remembered map, and waits for the client to have them. */
    public static void fitMapParts(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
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
    }

    /** Waits until the open remembered map has all of its cubes. */
    public static void awaitWholeMap(ClientGameTestContext context) {
        ClientWait.until(
                context,
                "the whole remembered map",
                client ->
                        !ClientSession.screen(client, ExploredViewScreen.class).loading());
    }

    /** Puts the pointer on the middle of the vault's mark: the small fills of its colour. */
    private static void pointAtVault(ClientGameTestContext context) {
        double[] at = context.computeOnClient(client -> {
            ExploredViewScreen map = ClientSession.screen(client, ExploredViewScreen.class);
            int colour = ScannerLook.current().finds().vaultMarkColor();
            List<ClientChecks.Box> fills = DrawnText.frame(map, -1, -1).fills().stream()
                    .filter(fill -> fill.color() == colour)
                    .map(DrawnText.Fill::box)
                    .filter(fill -> fill.width() <= 3 && fill.height() <= 3)
                    .toList();
            require(!fills.isEmpty(), "no vault mark to point at");
            int x = (fills.stream().mapToInt(ClientChecks.Box::x).min().orElseThrow()
                            + fills.stream()
                                    .mapToInt(ClientChecks.Box::right)
                                    .max()
                                    .orElseThrow())
                    / 2;
            int y = (fills.stream().mapToInt(ClientChecks.Box::y).min().orElseThrow()
                            + fills.stream()
                                    .mapToInt(box -> box.y() + box.height())
                                    .max()
                                    .orElseThrow())
                    / 2;
            int scale = client.getWindow().getGuiScale();
            return new double[] {(x + 0.5) * scale, (y + 0.5) * scale};
        });
        context.getInput().setCursorPos(at[0], at[1]);
        context.waitTicks(3);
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
            List<Entity> stands = new ArrayList<>();
            for (BlockPos at : List.of(new BlockPos(0, FEET_Y, -6), BESIDE)) {
                Entity stand = TestEntities.create(EntityTypes.ARMOR_STAND, one);
                stand.setNoGravity(true);
                stand.setPos(Vec3.atBottomCenterOf(at));
                one.addFreshEntity(stand);
                stands.add(stand);
            }
            MOVERS.set(stands);
            if (!player.startRiding(pod)) {
                throw new AssertionError("the player could not mount the pod");
            }
            // After the founding's own sync, which says no set is done.
            sendSets(player, one, VAULT);
        });
        ClientWait.until(
                context,
                "the cavity and the heard creature on the client's pod",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && pod.onGround()
                        && VoidBelow.sensed(pod).isPresent()
                        && PodListening.heard(pod).size() == 2);
        context.waitTicks(ScannerTuning.DEFAULT.rescanTicks() + 2);
    }
}
