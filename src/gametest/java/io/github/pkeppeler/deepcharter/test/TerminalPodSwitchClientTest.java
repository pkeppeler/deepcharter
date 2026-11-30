package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.RepairState;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.Locale;
import java.util.Optional;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

/**
 * Client GameTest for #1657: two of the charter's pods are parked at a fuel pump. The screen's switch names the nearer
 * one, which the pump fills, and a press moves the pump to the other: the switch and the tank line follow the server.
 */
public class TerminalPodSwitchClientTest implements FabricClientGameTest {
    /** Marks the test's pods, which burn no fuel while it waits, so the tank lines stay put. */
    private static final String FROZEN = "pod-switch-test-frozen";

    static {
        PodEvents.IS_POWERED.register(pod -> !pod.entityTags().contains(FROZEN));
    }

    /** The pump and the serials of its two pods, the nearer first. */
    public record Scene(BlockPos pump, String nearSerial, String farSerial) {}

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            Scene scene = singleplayer.getServer().computeOnServer(TerminalPodSwitchClientTest::setUp);
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.pump())));
            ClientWait.screen(context, FuelPumpScreen.class);
            String first = "POD " + scene.nearSerial() + "  1/2 >";
            awaitSwitch(context, first);
            ClientWait.until(
                    context,
                    "the tank line of the nearer pod",
                    client -> tank(ClientSession.screen(client, FuelPumpScreen.class))
                            .contains("2.0"),
                    client -> tank(ClientSession.screen(client, FuelPumpScreen.class)));

            context.clickScreenButton(first);
            awaitSwitch(context, "POD " + scene.farSerial() + "  2/2 >");
            ClientWait.until(
                    context,
                    "the tank line of the farther pod",
                    client -> tank(ClientSession.screen(client, FuelPumpScreen.class))
                            .contains("8.0"),
                    client -> tank(ClientSession.screen(client, FuelPumpScreen.class)));
            context.setScreen(() -> null);
        }
    }

    /** Waits until the pump's screen shows the switch reading {@code label}. */
    public static void awaitSwitch(ClientGameTestContext context, String label) {
        ClientWait.until(
                context,
                "the pod switch reading '" + label + "'",
                client -> podSwitch(client.gui.screen())
                        .filter(button -> button.getMessage().getString().equals(label))
                        .isPresent(),
                client -> "the switch reads " + podSwitch(client.gui.screen()).map(ClientChecks::labelOf));
    }

    private static Optional<Button> podSwitch(@Nullable Screen screen) {
        return screen == null
                ? Optional.empty()
                : ClientChecks.buttons(screen).stream()
                        .filter(button -> button.getMessage().getString().startsWith("POD "))
                        .findFirst();
    }

    /** The tank line as the screen would draw it now. */
    private static String tank(FuelPumpScreen screen) {
        return screen.tankLine();
    }

    /**
     * On the server: a charter with $20, a repaired pump two blocks east of the player, and two of its pods parked
     * west of it, the nearer with 2 litres and the farther with 8.
     */
    public static Scene setUp(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        require(
                Charters.found(server, player.getUUID(), "Pod Switch Charter").isEmpty(),
                "founding the charter should succeed");
        CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                .orElseThrow()
                .id();
        require(Charters.deposit(server, charter, 20).isEmpty(), "the deposit should succeed");
        RepairState repairs = RepairState.get(server);
        TerminalTypes.FUEL_PUMP.parts().forEach(part -> repairs.insert(TerminalTypes.FUEL_PUMP, part));
        BlockPos pump = player.blockPosition().relative(Direction.EAST, 2);
        server.overworld().setBlock(pump, TerminalTypes.FUEL_PUMP.block().defaultBlockState(), 3);
        PodEntity near = pod(player, charter, 2, 20f);
        PodEntity far = pod(player, charter, 5, 80f);
        return new Scene(pump, serial(near), serial(far));
    }

    private static PodEntity pod(ServerPlayer player, CharterId charter, int west, float fuelPercent) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
        pod.setPos(player.position().relative(Direction.WEST, west));
        player.level().addFreshEntity(pod);
        PodComponents.register(pod, charter);
        pod.setFuel(fuelPercent);
        pod.addTag(FROZEN);
        return pod;
    }

    private static String serial(PodEntity pod) {
        return PodComponents.registration(pod).orElseThrow().serial().toUpperCase(Locale.ROOT);
    }
}
