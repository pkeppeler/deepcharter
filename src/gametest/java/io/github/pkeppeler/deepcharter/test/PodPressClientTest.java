package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodPress;
import io.github.pkeppeler.deepcharter.pod.PodPressTuning;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.PressButton;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Client GameTest for the brick press (#2508), with the real cursor and keyboard: a pilot opens the pod screen from the
 * seat and clicks the button beside the rack. It counts the batch and takes no second press, and the screen says what
 * came of it. With the screen closed the readout counts, and driving off ends the batch.
 */
public class PodPressClientTest implements FabricClientGameTest {
    private static final int BATCH = PodPressTuning.DEFAULT.batch();
    private static final int SPOIL = 60;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(PodPressClientTest::board);
            ClientWait.until(
                    context,
                    "the pilot in a pod with a press, on the client",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && PodPress.fitted(pod)
                            && PodLining.of(pod).spoil() == SPOIL);

            PodScreen screen = openWithTheKey(context);
            String idle = context.computeOnClient(client -> PressButton.label(screen));
            require(idle.equals("Brick x" + BATCH), "the button says what a press makes, not '" + idle + "'");
            PressButton.hover(context, screen);
            require(tipShows(context, screen), "the button says under the cursor what a press takes");
            PressButton.click(context, screen);
            ClientWait.until(
                    context,
                    "the button counting the batch",
                    client ->
                            PressButton.label(screen).equals("2/" + BATCH + " brick") && !PressButton.of(screen).active,
                    client -> "the button says '" + PressButton.label(screen) + "'");
            context.waitTicks(1);
            require(!tipShows(context, screen), "the button's tip lies on the rack's count while the batch runs");
            // A second click during the batch starts nothing: the count below stays one batch.
            PressButton.click(context, screen);
            String done = Component.translatable("deepcharter.pod.press.done", BATCH, SPOIL - 2 * BATCH)
                    .getString()
                    .toUpperCase(Locale.ROOT);
            ClientWait.until(
                    context,
                    "the screen saying '" + done + "'",
                    client -> texts(screen).contains(done),
                    client -> "it says " + texts(screen));
            context.waitTicks(3 * PodPressTuning.DEFAULT.ticksPerBrick());
            require(
                    context.computeOnClient(client -> PodLining.of(pod(client)).bricks()) == BATCH,
                    "two clicks in one batch make one batch");
            require(!tipShows(context, screen), "the button's tip lies on what came of the batch");

            PressButton.click(context, screen);
            ClientWait.until(
                    context,
                    "the second batch under way",
                    client -> PodPress.of(pod(client)).working());
            RealInput.key(context, InputConstants.KEY_ESCAPE, 0);
            ClientWait.until(
                    context,
                    "the readout counting the batch with the screen closed",
                    client -> client.gui.screen() == null
                            && PodStatusHud.readout(ClientSession.player(client), pod(client)).stream()
                                    .anyMatch(line -> line.text().getString().startsWith("PRESSING BRICK")));
            context.getInput().holdKey(options -> options.keyUp);
            ClientWait.until(
                    context,
                    "driving off ends the batch",
                    client -> !PodPress.of(pod(client)).working());
            context.getInput().releaseKey(options -> options.keyUp);
            int bricks =
                    context.computeOnClient(client -> PodLining.of(pod(client)).bricks());
            int spoil =
                    context.computeOnClient(client -> PodLining.of(pod(client)).spoil());
            require(
                    bricks < 2 * BATCH && spoil == SPOIL - 2 * bricks,
                    "what was not pressed stays spoil: " + bricks + " bricks, " + spoil + " spoil");
        }
    }

    private static PodScreen openWithTheKey(ClientGameTestContext context) {
        context.getInput().pressKey(options -> options.keyInventory);
        ClientWait.screen(context, PodScreen.class);
        PodScreen screen = context.computeOnClient(client -> ClientSession.screen(client, PodScreen.class));
        ClientWait.until(
                context, "the hopper on the screen", client -> screen.getMenu().spoil() == SPOIL);
        return screen;
    }

    private static boolean tipShows(ClientGameTestContext context, PodScreen screen) {
        return context.computeOnClient(client ->
                DrawnText.atCursor(screen).stream().anyMatch(text -> text.text().startsWith("Presses up to")));
    }

    private static List<String> texts(PodScreen screen) {
        return DrawnText.of(screen).stream().map(DrawnText.Drawn::text).toList();
    }

    private static PodEntity pod(Minecraft client) {
        return TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
    }

    private static void board(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        require(Charters.found(server, player.getUUID(), "Press Charter").isEmpty(), "founding should succeed");
        CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                .orElseThrow()
                .id();
        PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
        pod.setPos(player.position());
        player.level().addFreshEntity(pod);
        PodComponents.register(pod, charter);
        pod.setFuel(100f);
        ScannerPods.fit(server, player, pod, ComponentTrack.SPOIL_HOPPER, 1);
        ScannerPods.fit(server, player, pod, ComponentTrack.BRICK_PRESS, 1);
        PodLining.modify(pod, state -> LiningStocks.state(SPOIL, 0, 0, false, false));
        require(player.startRiding(pod, true, false), "the pilot should board");
    }
}
