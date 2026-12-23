package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.pad.PadScreen;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.OutpostScene;
import io.github.pkeppeler.deepcharter.test.support.PadScene;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/**
 * The pads on a real client (#2208): PADS opens the page from the pump, a refused press leaves it open with the row
 * greyed, CLOSE goes back to the pump, and a press that goes closes the page and takes the pilot to Prosperity.
 */
public class PadClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitTicks(40);
            OutpostScene.Scene scene = singleplayer.getServer().computeOnServer(OutpostScene::stage);
            ClientWait.until(
                    context,
                    "the player in layer 1",
                    client -> client.player != null && TestLayers.clientIsIn(client, 1));
            singleplayer.getServer().runOnServer(server -> PadScene.build(server, scene));
            ClientWait.lightSettled(
                    context,
                    singleplayer.getServer(),
                    1,
                    scene.floor().getX(),
                    scene.floor().getZ(),
                    8);
            PodEntity pod = singleplayer.getServer().computeOnServer(server -> PadScene.seatOnPlate(server, scene));
            context.waitTicks(20);

            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.pump())));
            ClientWait.screen(context, FuelPumpScreen.class);
            context.clickScreenButton("PADS");
            ClientWait.screen(context, PadScreen.class);
            String label = context.computeOnClient(client -> ClientSession.screen(client, PadScreen.class)
                    .destinationButtons()
                    .getFirst()
                    .getMessage()
                    .getString());
            if (!label.startsWith("PROSPERITY $")) {
                throw new AssertionError("the row should go to Prosperity at a fare, it reads " + label);
            }

            // Ore goes in the hold behind the page's back: the press is refused, and the page shows why.
            singleplayer.getServer().runOnServer(server -> pod.cargo().tryAdd(pod, OreRegistry.stack(OreType.IRONIUM)));
            context.clickScreenButton(label);
            ClientWait.until(
                    context,
                    "the page still open with its row greyed",
                    client -> client.gui.screen() instanceof PadScreen open
                            && !open.destinationButtons().getFirst().active);

            context.clickScreenButton("CLOSE");
            ClientWait.screen(context, FuelPumpScreen.class);

            singleplayer.getServer().runOnServer(server -> pod.cargo().takeAll(pod));
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.pump())));
            ClientWait.screen(context, FuelPumpScreen.class);
            context.waitTicks(5);
            context.clickScreenButton("PADS");
            ClientWait.screen(context, PadScreen.class);
            context.clickScreenButton(label);
            ClientWait.until(context, "the page closed for the count", client -> client.gui.screen() == null);
            ClientWait.until(
                    context,
                    "the pilot in Prosperity",
                    client -> client.level != null && TestLayers.clientIsIn(client, LayerChain.SURFACE));
        }
    }
}
