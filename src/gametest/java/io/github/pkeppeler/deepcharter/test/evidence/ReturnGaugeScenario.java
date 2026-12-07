package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.fuel.ClimbHomeHint;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.fuel.ReturnGauge;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "return-gauge" (#1275): a Mole with a tier 2 return gauge in an open shaft under the colony's
 * ground. Seated at the shaft's foot, the fuel bar carries the return mark; the pod is lowered down the shaft, set on a
 * ledge at each step, and the mark walks out along the bar; the pilot holds the rotor and climbs home, and the mark
 * walks back and is gone at the pad's height. Then, at the foot again, the tank is set just inside the chime's headroom
 * (the chime sounds; a still shows the bar beside the mark). Last, a stock Mole in layer 1 runs low and the one-time
 * chat line names what the climb costs. Each still at GUI scale 2 with a zoom of the left gauges, eight times.
 */
public class ReturnGaugeScenario extends EvidenceScenario {
    /** Blocks east and south of the colony's centre, clear of its pad and roads. */
    private static final int OFFSET = 200;
    /** How far under the colony's ground the shaft's foot is. */
    private static final int SHAFT = 100;
    /** Blocks the pod is lowered at each step of the descent. */
    private static final int STEP = 10;

    private static final int HOLD_FRAMES = 8;
    private static final int TICKS_PER_FRAME = 3;
    /** Ticks between two frames of the climb. */
    private static final int CLIMB_TICKS_PER_FRAME = 2;
    /** Frames the climb may take: 100 blocks at the stock 7 a second is about 15 s, 150 frames. */
    private static final int MOST_CLIMB_FRAMES = 600;
    /** GUI pixels either side of the left gauges' zoom. */
    private static final int GAUGES_ZOOM_MARGIN = 4;

    @Override
    protected String name() {
        return "return-gauge";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            context.runOnClient(client -> client.options.guiScale().set(2));
            int[] site = singleplayer.getServer().computeOnServer(server -> {
                ColonySite.Placed colony =
                        Colony.placed(server).orElseThrow(() -> new AssertionError("the colony was not built"));
                return new int[] {
                    colony.center().getX() + OFFSET, colony.center().getZ() + OFFSET, colony.groundY()
                };
            });
            int x = site[0];
            int z = site[1];
            int ground = site[2];
            int foot = ground - SHAFT;
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel overworld = server.overworld();
                RoomCarver.carve(overworld, x - 3, x + 3, foot - 3, foot - 1, z - 3, z + 3, Blocks.STONE);
                RoomCarver.carve(overworld, x - 3, x + 3, foot, ground + 12, z - 3, z + 3, Blocks.AIR);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), TestLayers.SURFACE, x, z, 4);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(server.overworld(), x + 0.5, foot, z + 0.5, Set.of(), -90f, 0f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> seatInAFittedPod(server, x, foot, z));
            EvidencePins.handsHidden = true;
            try {
                ClientWait.until(
                        context,
                        "the client's return mark",
                        client -> seatedMark(client).isPresent() && CockpitHud.showsReadout(client),
                        client -> "mark " + seatedMark(client));
                still(context, "seated-at-the-foot");

                // Lowered down the shaft from the pad's height, set on a ledge at each step so it does not fall: the
                // mark walks out along the bar.
                for (int y = ground + 1; y > foot; y -= STEP) {
                    int at = y;
                    singleplayer.getServer().runOnServer(server -> {
                        ledge(server.overworld(), x, at - 1, z, Blocks.STONE);
                        PodEntity pod = pod(server);
                        pod.setDeltaMovement(Vec3.ZERO);
                        pod.setPos(x + 0.5, at, z + 0.5);
                    });
                    hold(context);
                    singleplayer.getServer().runOnServer(server -> ledge(server.overworld(), x, at - 1, z, Blocks.AIR));
                }
                singleplayer.getServer().runOnServer(server -> {
                    PodEntity pod = pod(server);
                    pod.setDeltaMovement(Vec3.ZERO);
                    pod.setPos(x + 0.5, foot, z + 0.5);
                });
                hold(context);
                still(context, "descended");

                // The pilot holds the rotor and climbs home: the mark walks back, and is gone at the pad.
                context.getInput().holdKey(options -> options.keyJump);
                try {
                    for (int frames = 0; !backAtThePad(context, ground); frames++) {
                        if (frames > MOST_CLIMB_FRAMES) {
                            throw new AssertionError("the pod did not climb back to the pad's height");
                        }
                        context.waitTicks(CLIMB_TICKS_PER_FRAME); // tick-wait: one frame of the climb
                        frame(context);
                    }
                } finally {
                    // A ledge at the pad's height holds it there once the rotor lets go.
                    singleplayer
                            .getServer()
                            .runOnServer(server -> ledge(server.overworld(), x, ground, z, Blocks.STONE));
                    context.getInput().releaseKey(options -> options.keyJump);
                }
                hold(context);
                still(context, "climbed-to-the-pad");

                // Back at the foot with a tank just inside the chime's headroom over the mark: the chime sounds.
                singleplayer.getServer().runOnServer(server -> {
                    ledge(server.overworld(), x, ground, z, Blocks.AIR);
                    PodEntity pod = pod(server);
                    pod.setDeltaMovement(Vec3.ZERO);
                    pod.setPos(x + 0.5, foot, z + 0.5);
                });
                hold(context);
                singleplayer.getServer().runOnServer(server -> {
                    PodEntity pod = pod(server);
                    float mark = ReturnGauge.mark(pod).orElseThrow().percent();
                    pod.setFuel(mark * (1f + FuelTuning.DEFAULT.returnGauge().chimeHeadroom() * 0.8f));
                });
                hold(context);
                still(context, "near-the-mark");

                lowTankInALayer(context, singleplayer, x, z);
                still(context, "deep-low-fuel");
            } finally {
                EvidencePins.reset();
            }
        }
    }

    /** A Mole for the player at the shaft's foot, owned by a charter they found, with a tier 2 return gauge fitted. */
    private static void seatInAFittedPod(MinecraftServer server, int x, int foot, int z) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
        pod.setPos(x + 0.5, foot, z + 0.5);
        server.overworld().addFreshEntity(pod);
        if (!player.startRiding(pod)) {
            throw new AssertionError("the player could not board the pod");
        }
        Charters.found(server, player.getUUID(), "Long Climb").ifPresent(refusal -> {
            throw new AssertionError("founding the charter was refused: " + refusal);
        });
        CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                .orElseThrow()
                .id();
        PodComponents.register(pod, charter);
        PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.RETURN_GAUGE, 2, charter));
    }

    /**
     * The by-hand rung: off the fitted pod, and into a stock Mole in a stone chamber of layer 1, with a tank just
     * under the low-fuel beep. The one-time line comes in the chat.
     */
    private void lowTankInALayer(ClientGameTestContext context, TestSingleplayerContext singleplayer, int x, int z) {
        singleplayer.getServer().runOnServer(server -> {
            pod(server).discard();
            stoneChamber(TestLayers.level(server, 1), x, z, LAYER_ROOM_Y);
        });
        ClientWait.lightSettled(context, singleplayer.getServer(), 1, x, z, 6);
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .teleportTo(
                                TestLayers.level(server, 1), x + 0.5, LAYER_ROOM_Y, z + 0.5, Set.of(), -90f, 0f, true));
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ServerLevel layer = TestLayers.level(server, 1);
            PodEntity pod = TestEntities.create(PodRegistry.POD, layer);
            pod.setPos(x + 0.5, LAYER_ROOM_Y, z + 0.5);
            layer.addFreshEntity(pod);
            if (!player.startRiding(pod)) {
                throw new AssertionError("the player could not board the layer's pod");
            }
            pod.setFuel(PodTuning.DEFAULT.fuel().lowFuelPercent() - 1f);
        });
        ClientWait.until(
                context,
                "the one-time line on the first low tank in a layer",
                () -> singleplayer
                        .getServer()
                        .computeOnServer(server -> ReadMarks.isRead(
                                server.getPlayerList().getPlayers().getFirst(), ClimbHomeHint.MARK)),
                () -> "the line's read mark is not set");
        hold(context);
    }

    /** A 3 x 3 ledge of {@code block} centred on ({@code x}, {@code y}, {@code z}), for the pod to rest on. */
    private static void ledge(ServerLevel level, int x, int y, int z, Block block) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                level.setBlockAndUpdate(new BlockPos(x + dx, y, z + dz), block.defaultBlockState());
            }
        }
    }

    private static boolean backAtThePad(ClientGameTestContext context, int ground) {
        return context.computeOnClient(client ->
                ClientSession.player(client).getVehicle() instanceof PodEntity pod && pod.getY() >= ground + 1);
    }

    private static PodEntity pod(MinecraftServer server) {
        if (server.getPlayerList().getPlayers().getFirst().getVehicle() instanceof PodEntity pod) {
            return pod;
        }
        throw new AssertionError("the player is not riding a pod");
    }

    private static Optional<ReturnGauge.Mark> seatedMark(Minecraft client) {
        return client.player != null && client.player.getVehicle() instanceof PodEntity pod
                ? ReturnGauge.mark(pod)
                : Optional.empty();
    }

    /** The still at GUI scale 2, with a zoom of the left gauges: the fuel bar and its mark. */
    private void still(ClientGameTestContext context, String name) {
        context.runOnClient(client -> {
            client.gui.toastManager().clear();
            TransmissionOverlay.reset();
        });
        context.waitTicks(2); // tick-wait: a frame without the cleared toast
        screenshot(context, name);
        int[] crop = context.computeOnClient(client -> {
            CockpitLook look = CockpitLook.current();
            int width = client.getWindow().getGuiScaledWidth();
            int height = client.getWindow().getGuiScaledHeight();
            CockpitHud.Box fuel =
                    CockpitHud.titleBox(client.font, look.ribbon(), look, CockpitHud.Meter.FUEL, width, height);
            CockpitHud.Box load =
                    CockpitHud.titleBox(client.font, look.ribbon(), look, CockpitHud.Meter.CARGO, width, height);
            int left = Math.max(0, fuel.left() - GAUGES_ZOOM_MARGIN);
            return new int[] {
                left, load.left() + load.width() + GAUGES_ZOOM_MARGIN - left, fuel.top() + fuel.height() + 2
            };
        });
        zoomStill(context, name, name + "-zoom-gauges", crop[0], 0, crop[1], crop[2]);
    }

    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME); // tick-wait: the recording's frame rate
            frame(context);
        }
    }
}
