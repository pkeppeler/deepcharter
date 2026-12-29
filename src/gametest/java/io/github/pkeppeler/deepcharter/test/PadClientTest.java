package io.github.pkeppeler.deepcharter.test;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.pad.PadScreen;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pad.PadData;
import io.github.pkeppeler.deepcharter.pad.PadRegistry;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.OutpostScene;
import io.github.pkeppeler.deepcharter.test.support.PadScene;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.RefusalScene;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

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
            theDeskSaysTheHallHasItsPlate(context, singleplayer.getServer(), scene);
            PodEntity pod = singleplayer.getServer().computeOnServer(server -> PadScene.seatOnPlate(server, scene));
            context.waitTicks(20);

            PadScene.openPads(context, scene.pump());
            String label = context.computeOnClient(client -> ClientSession.screen(client, PadScreen.class)
                    .destinationButtons()
                    .getFirst()
                    .getMessage()
                    .getString());
            if (!label.startsWith("PROSPERITY $")) {
                throw new AssertionError("the row should go to Prosperity at a fare, it reads " + label);
            }

            // Ore goes in the hold behind the page's back: the press is refused, and the page shows why.
            singleplayer
                    .getServer()
                    .runOnServer(
                            server -> pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM)));
            context.clickScreenButton(label);
            ClientWait.until(
                    context,
                    "the page still open with its row greyed",
                    client -> client.gui.screen() instanceof PadScreen open
                            && !open.destinationButtons().getFirst().active);

            context.clickScreenButton("BACK");
            ClientWait.screen(context, FuelPumpScreen.class);

            // A press the server refuses says why on the page, which covers the bar: mined goods in the pack first.
            singleplayer.getServer().runOnServer(server -> {
                pod.cargo().takeAll(pod, HoldReason.DUMPED);
                server.getPlayerList().getPlayers().getFirst().getInventory().add(OreRegistry.stack(OreType.IRONIUM));
            });
            PadScene.openPads(context, scene.pump());
            context.clickScreenButton(label);
            untilPageSays(context, "You carry");

            // Then beside the plate, with nothing mined aboard.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.getInventory().clearContent();
                player.stopRiding();
                pod.setPos(pod.position().add(2, 0, -2));
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the pilot should mount the pod again");
                }
            });
            context.waitTicks(20);
            context.clickScreenButton(label);
            untilPageSays(context, "Park on the pad plate");
            context.clickScreenButton("BACK");
            ClientWait.screen(context, FuelPumpScreen.class);
            // The refusal was the pads' page's: it may be untrue by now, so neither the pump nor a fresh page says it.
            expectNotSaid(context, "Park on the pad plate");
            context.clickScreenButton("PADS");
            ClientWait.screen(context, PadScreen.class);
            expectNotSaid(context, "Park on the pad plate");
            // Escape does what BACK does (#2736).
            RealInput.key(context, InputConstants.KEY_ESCAPE, 0);
            ClientWait.screen(context, FuelPumpScreen.class);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.stopRiding();
                pod.setPos(pod.position().add(-2, 0, 2));
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the pilot should mount the pod again");
                }
            });
            context.waitTicks(20);

            PadScene.openPads(context, scene.pump());
            context.clickScreenButton(label);
            ClientWait.until(context, "the page closed for the count", client -> client.gui.screen() == null);
            ClientWait.until(
                    context,
                    "the pilot in Prosperity",
                    client -> client.level != null && TestLayers.clientIsIn(client, LayerChain.SURFACE));
        }
    }

    /** #2431: a crew mate sets the charter's last plate while the desk's page still offers one. */
    private static void theDeskSaysTheHallHasItsPlate(
            ClientGameTestContext context, TestServerContext server, OutpostScene.Scene scene) {
        BlockPos desk = scene.pump().above(2);
        server.runOnServer(world -> {
            PadData.Plate plate = PadData.get(world).all().getFirst();
            ServerLevel level = TestLayers.level(world, scene.layer());
            world.getPlayerList().getPlayers().getFirst().gameMode.destroyBlock(plate.pos());
            level.setBlock(desk, PadRegistry.HOIST_HOUSE.block().defaultBlockState(), 3);
        });
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(desk)));
        ClientWait.screen(context, PadScreen.class);
        server.runOnServer(world -> PadScene.setPlate(world, scene));
        RefusalScene.press(context, "BUY");
        RefusalScene.awaitRefusal(context, "Every outpost of yours has its plate");
        context.setScreen(() -> null);
        server.runOnServer(
                world -> TestLayers.level(world, scene.layer()).setBlock(desk, Blocks.AIR.defaultBlockState(), 3));
    }

    private static void untilPageSays(ClientGameTestContext context, String words) {
        ClientWait.until(
                context,
                "the pads' page saying " + words,
                client -> client.gui.screen() instanceof PadScreen open
                        && DrawnText.of(open).stream()
                                .anyMatch(line -> line.text().contains(words)));
    }

    private static void expectNotSaid(ClientGameTestContext context, String words) {
        context.waitTicks(2);
        context.runOnClient(client -> {
            if (DrawnText.of(Objects.requireNonNull(client.gui.screen(), words)).stream()
                    .anyMatch(line -> line.text().contains(words))) {
                throw new AssertionError("the page should no longer say " + words);
            }
        });
    }
}
