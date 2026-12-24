package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.CockpitReading;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook.Decal;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "cockpit-titles" (#1436): a seated pilot's cockpit with a scanner, part of a tank, a dented hull
 * and two einsteinium in the bay, so every gauge, its value under its title (#1625) and the plate's tally of the bay
 * show. Stills at GUI scale 2 and 1 (an 854 x 480 window allows no larger scale), and at each a zoom of the band's left
 * half, its right half and the plate, eight times. Then the same at each scale in three more states (#1625): in warning
 * (low fuel, low hull and a third einsteinium past the lift, so the values read in the low colour), while the pod falls
 * past the SINK plate's mark with its sink in metres a second, and with the widest hull and tank a part reaches (a tier
 * 6 hull, 1800 HP, and a tier 6 tank, 65 L, forced on the pod: no shipped chassis works them yet), which fill their
 * tabs. The falls come first, with the hull made whole before each, so the hard landings leave a pod.
 */
public class CockpitTitlesScenario extends EvidenceScenario {
    private static final int X = 5700;
    private static final int Z = 5400;
    private static final int FLOOR_Y = LAYER_ROOM_Y;
    /** Tall enough for a fall that passes the SINK plate's mark. */
    private static final int ROOM_HEIGHT = 24;
    /** The fall: the pod is let go this far over the floor. */
    private static final int DROP = 20;
    /** The sink the SINK still waits for, in metres a second: past the plate's mark and two digits. */
    private static final double SINK_SHOWN = 10;
    /** The widest hull and tank a part reaches: tier 6 of each (UpgradeTuning). */
    private static final float WIDEST_HULL = 1800f;

    private static final float WIDEST_TANK = 65f;
    /** The pods whose stats are forced to the widest hull and tank, for the widest still. */
    private static final Set<UUID> WIDEST = ConcurrentHashMap.newKeySet();

    static {
        // Fabric cannot unregister a listener: it stays, and touches no pod outside WIDEST. In the cap phase, after the
        // chassis cap, so the forced values are what the cockpit reads.
        PodStats.MODIFY.register(
                PodStats.CAP,
                (pod, stats) -> WIDEST.contains(pod.getUUID())
                        ? stats.withMaxHull(WIDEST_HULL).withTankLitres(WIDEST_TANK)
                        : stats);
    }
    /** The rows of the band and what hangs from its lower edge: the tabs, with their values (#1625). */
    private static final int BAND_ZOOM_HEIGHT = 30;
    /** The plate's corner of the screen: under the scanner's bezel, at the right. */
    private static final int PLATE_ZOOM_WIDTH = 150;

    private static final int PLATE_ZOOM_TOP = 124;
    private static final int PLATE_ZOOM_HEIGHT = 40;
    /** The SINK plate hangs under the band's middle: the zoom reaches this much further down for it. */
    private static final int SINK_ZOOM_EXTRA = 6;

    @Override
    protected String name() {
        return "cockpit-titles";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40); // tick-wait: the new world's first ticks, as every scenario waits
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                RoomCarver.carve(
                        one,
                        new BlockPos(X - 4, FLOOR_Y - 2, Z - 4),
                        new BlockPos(X + 4, FLOOR_Y, Z + 4),
                        Blocks.STONE.defaultBlockState());
                RoomCarver.carve(
                        one,
                        new BlockPos(X - 3, FLOOR_Y + 1, Z - 3),
                        new BlockPos(X + 3, FLOOR_Y + ROOM_HEIGHT, Z + 3),
                        Blocks.AIR.defaultBlockState());
                one.setBlock(new BlockPos(X + 4, FLOOR_Y + 4, Z), Blocks.GLOWSTONE.defaultBlockState(), 3);
                one.setBlock(new BlockPos(X - 4, FLOOR_Y + 4, Z), Blocks.GLOWSTONE.defaultBlockState(), 3);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(one, X + 0.5, FLOOR_Y + 1, Z + 0.5, Set.of(), 0, 0, true);
            });
            ClientWait.until(
                    context,
                    "the player in layer 1",
                    client -> client.player != null && TestLayers.clientIsIn(client, 1));
            ClientWait.arrived(context, singleplayer.getServer());
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, X, Z, 4);
            PodEntity[] made = {null};
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                made[0] = pod;
                pod.setPos(X + 0.5, FLOOR_Y + 1, Z + 0.5);
                one.addFreshEntity(pod);
                ScannerPods.fit(server, player, pod, 1);
                pod.setFuel(64f);
                pod.setHull(pod.maxHull() * 0.87f);
                for (int i = 0; i < 2; i++) {
                    pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.EINSTEINIUM));
                }
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(context, "the Ribbon over the seated pilot", CockpitHud::showsReadout);
            ClientWait.until(
                    context,
                    "the pod's bay on the client",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && PodLoad.of(pod).load() == 2 * OreType.EINSTEINIUM.mass());
            ClientWait.until(
                    context, "every section in view rendered", client -> client.levelRenderer.hasRenderedAllSections());
            // The stills show the cockpit, not the rider's arm or the dismount hint.
            EvidencePins.handsHidden = true;
            try {
                context.runOnClient(client -> client.gui.hud.setOverlayMessage(Component.empty(), false));
                context.runOnClient(client -> client.gui.toastManager().clear());
                tickFrames(context, 15);
                stills(context, 2, "");
                stills(context, 1, "");
                PodEntity pod = made[0];
                for (int scale : new int[] {2, 1}) {
                    sinking(context, singleplayer, pod, scale);
                }
                warning(context, singleplayer, pod);
                stills(context, 2, "warning-");
                stills(context, 1, "warning-");
                widest(context, singleplayer, pod);
                stills(context, 2, "widest-");
                stills(context, 1, "widest-");
                context.runOnClient(client -> client.options.guiScale().set(2));
            } finally {
                EvidencePins.reset();
                WIDEST.clear();
            }
        }
    }

    /** Low fuel, low hull and a third einsteinium, past the stock pod's lift: every gauge that can warn does. */
    private static void warning(ClientGameTestContext context, TestSingleplayerContext singleplayer, PodEntity pod) {
        singleplayer.getServer().runOnServer(server -> {
            pod.setFuel(12f);
            pod.setHull(pod.maxHull() * 0.25f);
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.EINSTEINIUM));
        });
        ClientWait.until(
                context,
                "the pod low and overloaded on the client",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity shown
                        && shown.fuel() <= 12f
                        && PodLoad.of(shown).cannotClimb());
    }

    /**
     * The pod let go {@link #DROP} over the floor at GUI scale {@code scale}, shot as soon as the SINK plate is up and
     * the sink is {@link #SINK_SHOWN} metres a second or more: the pod lands about a second after.
     */
    private void sinking(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodEntity pod, int scale) {
        context.runOnClient(client -> client.options.guiScale().set(scale));
        context.waitTicks(2); // tick-wait: the frame after the scale change lays the GUI out again
        singleplayer.getServer().runOnServer(server -> {
            // A full hull, so the hard landing at the end of the fall leaves a pod to fly.
            pod.setHull(pod.maxHull());
            pod.setPos(X + 0.5, FLOOR_Y + 1 + DROP, Z + 0.5);
            pod.setDeltaMovement(0, 0, 0);
        });
        ClientWait.until(
                context,
                "the SINK plate up at " + SINK_SHOWN + " m/s",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity shown
                        && CockpitHud.sinkShown(shown)
                        && CockpitReading.of(shown, 0).sinkSpeed() * 20 >= SINK_SHOWN);
        String still = "cockpit-titles-sink-gui" + scale;
        screenshot(context, still);
        int width = context.computeOnClient(client -> client.getWindow().getGuiScaledWidth());
        int height = context.computeOnClient(client -> client.getWindow().getGuiScaledHeight());
        Decal band = CockpitLook.current().ribbon().band();
        zoomStill(
                context,
                still,
                still + "-zoom-middle",
                band.left(width) + band.width() / 4,
                band.top(height),
                band.width() / 2,
                BAND_ZOOM_HEIGHT + SINK_ZOOM_EXTRA);
        ClientWait.until(
                context,
                "the pod landed",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity shown && shown.onGround());
    }

    /** The widest hull and tank a part reaches, full, forced on the pod: the values fill their tabs. */
    private static void widest(ClientGameTestContext context, TestSingleplayerContext singleplayer, PodEntity pod) {
        WIDEST.add(pod.getUUID());
        singleplayer.getServer().runOnServer(server -> {
            pod.setHull(WIDEST_HULL);
            pod.setFuel(100f);
        });
        ClientWait.until(
                context,
                "the widest hull and tank on the client",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity shown
                        && Math.round(shown.hull()) == Math.round(WIDEST_HULL)
                        && PodStats.of(shown).tankLitres() == WIDEST_TANK
                        && shown.fuel() >= 99f);
    }

    /** The cockpit at GUI scale {@code scale}, and its zooms; {@code state} names the state in the stills' names. */
    private void stills(ClientGameTestContext context, int scale, String state) {
        context.runOnClient(client -> client.options.guiScale().set(scale));
        context.waitTicks(2); // tick-wait: the frame after the scale change lays the GUI out again
        // The first boarding completes a directive whose toast lands some ticks later, over the plate, and the
        // charter's welcome transmission covers the middle of the screen.
        context.runOnClient(client -> {
            client.gui.toastManager().clear();
            TransmissionOverlay.reset();
            // The hard landings' and the overload's lines in chat would cover the view the stills are about.
            client.gui.hud.getChat().clearMessages(false);
            client.gui.hud.setOverlayMessage(Component.empty(), false);
        });
        context.waitTicks(2); // tick-wait: a frame without the cleared toast
        String still = "cockpit-titles-" + state + "gui" + scale;
        screenshot(context, still);
        int width = context.computeOnClient(client -> client.getWindow().getGuiScaledWidth());
        int height = context.computeOnClient(client -> client.getWindow().getGuiScaledHeight());
        Decal band = CockpitLook.current().ribbon().band();
        int half = band.width() / 2;
        zoomStill(context, still, still + "-zoom-left", band.left(width), band.top(height), half, BAND_ZOOM_HEIGHT);
        zoomStill(
                context,
                still,
                still + "-zoom-right",
                band.left(width) + half,
                band.top(height),
                band.width() - half,
                BAND_ZOOM_HEIGHT);
        zoomStill(
                context,
                still,
                still + "-zoom-plate",
                width - PLATE_ZOOM_WIDTH,
                PLATE_ZOOM_TOP,
                PLATE_ZOOM_WIDTH,
                PLATE_ZOOM_HEIGHT);
    }
}
