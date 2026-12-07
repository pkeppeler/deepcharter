package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.fuel.ReturnChime;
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
 * Evidence scenario "return-gauge" (#1275): a Mole with a tier 2 return gauge in an open shaft from the colony's
 * ground down into layer 2, deep enough that the climb home takes about a quarter of a stock tank. The pod is lowered
 * down the shaft from the pad's height, set on a ledge at each step, and the mark walks out along the fuel bar; at the
 * foot the pilot holds the rotor and climbs home, and the mark walks back (a still half way) and is gone at the pad.
 * Then, at the foot again, the tank is set just inside the chime's headroom: the chime sounds and the mark flashes in
 * the warning colour. Last, the tank is set under the low-fuel beep, past the mark, and the one-time chat line names
 * what the climb costs. Each still at GUI scale 2 with a zoom of the left gauges, eight times.
 */
public class ReturnGaugeScenario extends EvidenceScenario {
    /** Blocks east and south of the colony's centre, clear of its pad and roads. */
    private static final int OFFSET = 200;
    /** The shaft's foot, in layer 2's own Y: mid-layer, far above the signal decay near its floor. */
    private static final int FOOT_LOCAL_Y = 128;
    /** Blocks the pod is lowered at each step of the descent. */
    private static final int STEP = 40;

    private static final int HOLD_FRAMES = 8;
    private static final int TICKS_PER_FRAME = 3;
    /** Ticks between two frames of the climb. */
    private static final int CLIMB_TICKS_PER_FRAME = 4;
    /** Frames the climb may take: about 450 blocks at the stock 7 a second is about 64 s, 320 frames. */
    private static final int MOST_CLIMB_FRAMES = 900;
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
            int foot = TestLayers.worldY(2, FOOT_LOCAL_Y);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel overworld = server.overworld();
                RoomCarver.carve(overworld, x - 3, x + 3, foot - 3, foot - 1, z - 3, z + 3, Blocks.STONE);
                RoomCarver.carve(overworld, x - 3, x + 3, foot, ground + 12, z - 3, z + 3, Blocks.AIR);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), TestLayers.SURFACE, x, z, 4);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(server.overworld(), x + 0.5, ground + 1, z + 0.5, Set.of(), -90f, 0f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ledge(server.overworld(), x, ground, z, Blocks.STONE);
                seatInAFittedPod(server, x, ground + 1, z);
            });
            EvidencePins.handsHidden = true;
            try {
                ClientWait.until(
                        context,
                        "the client's tier 2 return gauge",
                        client -> seatedMark(client).isPresent() && CockpitHud.showsReadout(client),
                        client -> "mark " + seatedMark(client));
                still(context, "seated-at-the-pad");

                // Lowered down the shaft from the pad's height, set on a ledge at each step so it does not fall: the
                // mark walks out along the bar.
                singleplayer.getServer().runOnServer(server -> ledge(server.overworld(), x, ground, z, Blocks.AIR));
                for (int y = ground + 1 - STEP; y > foot; y -= STEP) {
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
                still(context, "at-the-foot");

                // The pilot holds the rotor and climbs home: the mark walks back, and is gone at the pad.
                double halfWay = (foot + ground + 1) / 2.0;
                boolean halfShot = false;
                context.getInput().holdKey(options -> options.keyJump);
                try {
                    for (int frames = 0; podY(context) < ground + 1; frames++) {
                        if (frames > MOST_CLIMB_FRAMES) {
                            throw new AssertionError("the pod did not climb back to the pad's height");
                        }
                        context.waitTicks(CLIMB_TICKS_PER_FRAME); // tick-wait: one frame of the climb
                        frame(context);
                        if (!halfShot && podY(context) >= halfWay) {
                            halfShot = true;
                            screenshot(context, "climbing-half-way");
                            gaugesZoom(context, "climbing-half-way");
                        }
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

                // Back at the foot with a tank just inside the chime's headroom over the mark: the chime sounds and
                // the mark flashes in the warning colour.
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
                ClientWait.until(
                        context, "the return chime's flash", client -> ReturnChime.flashLit(), client -> "no flash");
                screenshot(context, "chime-flash");
                gaugesZoom(context, "chime-flash");
                tickFrames(context, ReturnChime.FLASH_TICKS);
                still(context, "near-the-mark");

                // Under the low-fuel beep and past the mark: the first low tank in a layer says what the climb costs.
                singleplayer
                        .getServer()
                        .runOnServer(server ->
                                pod(server).setFuel(PodTuning.DEFAULT.fuel().lowFuelPercent() - 1f));
                ClientWait.until(
                        context,
                        "the one-time line on the first low tank in a layer",
                        () -> singleplayer
                                .getServer()
                                .computeOnServer(server -> ReadMarks.isRead(
                                        server.getPlayerList().getPlayers().getFirst(), ClimbHomeHint.MARK)),
                        () -> "the line's read mark is not set");
                hold(context);
                still(context, "past-the-mark-low-fuel");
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

    /** A 3 x 3 ledge of {@code block} centred on ({@code x}, {@code y}, {@code z}), for the pod to rest on. */
    private static void ledge(ServerLevel level, int x, int y, int z, Block block) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                level.setBlockAndUpdate(new BlockPos(x + dx, y, z + dz), block.defaultBlockState());
            }
        }
    }

    private static double podY(ClientGameTestContext context) {
        return context.computeOnClient(
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod ? pod.getY() : Double.NaN);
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
        gaugesZoom(context, name);
    }

    /** The left gauges of the still {@code name} already taken, eight times: the fuel bar and its mark. */
    private void gaugesZoom(ClientGameTestContext context, String name) {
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
