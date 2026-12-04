package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.PodCoolant;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.FuelPumpClientTest;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Evidence scenario "pod-coolant" (#1666): a pod with a tier 2 coolant system and a full rack of 2 canisters sits in
 * the sealed stone room of the heat shield scenarios, and lava floods its floor. The HUD reads "COOLANT 2.0 / 2
 * CANISTERS" and, for the quarter second of the prime, "HULL BURNING" and "COOLANT PRIMING"; then the nozzles fire, the
 * floor round the pod sets to the layer's rock and the rack reads empty ("COOLANT LOW"), with the hull near full. A
 * second flood, poured from above, finds the rack dry: "COOLANT DRY" and "HULL BURNING", and the hull falls. Then, in
 * a world of its own, the fuel pump at GUI scale 4 with a tier 2 pod parked at it, half its rack spent.
 */
public class PodCoolantScenario extends EvidenceScenario {
    private static final int X = PodHeatShieldScenario.X;
    private static final int Z = PodHeatShieldScenario.Z;
    private static final int FLOOR_Y = PodHeatShieldScenario.FLOOR_Y;
    private static final int TICKS_PER_FRAME = 4;
    private static final int MAX_TICKS = 600;
    private static final float LOOK_DOWN = 25f;

    @Override
    protected String name() {
        return "pod-coolant";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                PodHeatShieldScenario.carveRoom(one, FLOOR_Y);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                player.teleportTo(one, X, FLOOR_Y, Z, Set.of(), 0, LOOK_DOWN, true);
            });
            ClientWait.lightSettled(context, singleplayer.getServer(), 1, X, Z, 6);
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerLevel one = TestLayers.level(server, 1);
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, one);
                pod.setPos(X, FLOOR_Y, Z);
                one.addFreshEntity(pod);
                ScannerPods.fit(server, player, pod, ComponentTrack.COOLANT, 2);
                PodCoolant.setQuenches(pod, PodCoolant.capacity(pod));
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the pod");
                }
            });
            ClientWait.until(
                    context,
                    "the pilot seated in the cooled pod in layer 1, its rack synced full",
                    client -> client.player != null
                            && client.player.getVehicle() instanceof PodEntity pod
                            && PodCoolant.quenches(pod) == PodCoolant.capacity(pod)
                            && PodCoolant.capacity(pod) > 0
                            && TestLayers.clientIsIn(client, 1));
            context.runOnClient(client -> {
                client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                ClientSession.player(client).setXRot(LOOK_DOWN);
            });
            context.waitTicks(30);
            // Founding the charter queued the employer's transmission; it would cover the HUD lines shown here.
            context.runOnClient(client -> {
                TransmissionOverlay.reset();
                client.gui.toastManager().clear();
            });
            for (int i = 0; i < 6; i++) {
                frame(context);
                context.waitTicks(TICKS_PER_FRAME);
            }
            screenshot(context, "pod-coolant-before");

            flood(singleplayer, FLOOR_Y);
            ClientWait.until(
                    context,
                    "the nozzles to fire and the rack to read empty",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && PodCoolant.quenches(pod) < PodCoolant.capacity(pod));
            context.runOnClient(client -> {
                TransmissionOverlay.reset();
                client.gui.toastManager().clear();
            });
            for (int i = 0; i < 8; i++) {
                frame(context);
                context.waitTicks(TICKS_PER_FRAME);
            }
            screenshot(context, "pod-coolant-quenched");
            boolean basalt = singleplayer
                    .getServer()
                    .computeOnServer(server -> TestLayers.level(server, 1)
                            .getBlockState(new BlockPos(X + 1, FLOOR_Y, Z))
                            .is(LayerBlocks.layerGround(1)));
            float quenchedHull = PodHeatShieldScenario.podHull(singleplayer);
            if (!basalt || quenchedHull < 90f) {
                throw new AssertionError(
                        "the floor beside the pod should be layer 1 rock and the hull near full: basalt " + basalt
                                + ", hull " + quenchedHull);
            }

            // A second flood from above: the rack is dry, so it burns.
            singleplayer
                    .getServer()
                    .runOnServer(server -> TestLayers.level(server, 1)
                            .setBlock(new BlockPos(X, FLOOR_Y + 4, Z), Blocks.LAVA.defaultBlockState(), 3));
            int ticks = 0;
            while (PodHeatShieldScenario.podHull(singleplayer) > quenchedHull - 20f && ticks < MAX_TICKS) {
                context.waitTicks(TICKS_PER_FRAME);
                ticks += TICKS_PER_FRAME;
                frame(context);
            }
            screenshot(context, "pod-coolant-dry");
            if (PodHeatShieldScenario.podHull(singleplayer) > quenchedHull - 20f) {
                throw new AssertionError(
                        "lava on a dry rack should burn the hull, hull " + PodHeatShieldScenario.podHull(singleplayer));
            }
        }
        pumpStill(context);
    }

    /** The pump screen at GUI scale 4, over a tier 2 pod whose rack holds 1 of its 2 canisters. */
    private void pumpStill(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            FuelPumpClientTest.Scene scene = singleplayer.getServer().computeOnServer(server -> {
                FuelPumpClientTest.Scene staged = FuelPumpClientTest.setUp(server);
                PodEntity pod = FuelPumpClientTest.pod(server);
                ScannerPods.fit(server, server.getPlayerList().getPlayers().getFirst(), pod, ComponentTrack.COOLANT, 2);
                PodCoolant.setQuenches(pod, PodCoolant.capacity(pod) / 2);
                return staged;
            });
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.pump())));
            ClientWait.screen(context, FuelPumpScreen.class);
            FuelPumpScreen screen =
                    context.computeOnClient(client -> ClientSession.screen(client, FuelPumpScreen.class));
            ClientWait.until(
                    context,
                    "the pump typed out over a pod with half a coolant rack",
                    client -> screen.typewriter().done()
                            && Terminals.parkedPods(ClientLight.clientLevel(client), scene.pump()).stream()
                                    .anyMatch(pod -> PodCoolant.quenches(pod) > 0));
            context.runOnClient(client -> {
                client.options.guiScale().set(4);
                // The handbook's step toasts would cover the readouts this still shows.
                client.gui.toastManager().clear();
            });
            for (int i = 0; i < 6; i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            screenshot(context, "pod-coolant-pump");
            context.setScreen(() -> null);
            context.runOnClient(client -> client.options.guiScale().set(2));
        }
    }

    private static void flood(TestSingleplayerContext singleplayer, int y) {
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            for (int x = X - 2; x <= X + 1; x++) {
                for (int z = Z - 2; z <= Z + 1; z++) {
                    one.setBlock(new BlockPos(x, y, z), Blocks.LAVA.defaultBlockState(), 3);
                }
            }
        });
    }
}
