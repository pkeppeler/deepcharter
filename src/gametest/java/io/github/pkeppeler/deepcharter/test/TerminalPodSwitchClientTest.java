package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.pod.PodCoat;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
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
    /** The pod switch's label: a pod's name, then its place in the list ({@code MOLE-0001 PLUM  1/2 >}). */
    private static final Pattern SWITCH = Pattern.compile(".+  \\d+/\\d+ >");
    /** Marks the test's pods, which burn no fuel while it waits, so the tank lines stay put. */
    private static final String FROZEN = "pod-switch-test-frozen";

    static {
        PodEvents.IS_POWERED.register(pod -> !pod.entityTags().contains(FROZEN));
    }

    /** The four terminals beside the two pods, and the pods' serials, the nearer first. */
    public record Scene(
            BlockPos pump, BlockPos station, BlockPos upgrade, BlockPos processor, String nearName, String farName) {}

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            OpenGround.prepare(context, singleplayer.getServer());
            Scene scene = singleplayer.getServer().computeOnServer(TerminalPodSwitchClientTest::setUp);
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.pump())));
            ClientWait.screen(context, FuelPumpScreen.class);
            String first = scene.nearName() + "  1/2 >";
            awaitSwitch(context, first);
            ClientWait.until(
                    context,
                    "the tank line of the nearer pod",
                    client -> tank(ClientSession.screen(client, FuelPumpScreen.class))
                            .contains("2.0"),
                    client -> tank(ClientSession.screen(client, FuelPumpScreen.class)));

            context.clickScreenButton(first);
            awaitSwitch(context, scene.farName() + "  2/2 >");
            ClientWait.until(
                    context,
                    "the tank line of the farther pod",
                    client -> tank(ClientSession.screen(client, FuelPumpScreen.class))
                            .contains("8.0"),
                    client -> tank(ClientSession.screen(client, FuelPumpScreen.class)));

            // A buy leaves the pod switch as it was, so the screen keeps its buttons and the focus on the one pressed.
            Button buy = context.computeOnClient(
                    client -> ClientChecks.button(ClientSession.screen(client, FuelPumpScreen.class), "BUY 1 L"));
            context.clickScreenButton("BUY 1 L");
            ClientWait.until(
                    context,
                    "the litre in the farther pod",
                    client -> tank(ClientSession.screen(client, FuelPumpScreen.class))
                            .contains("9.0"),
                    client -> tank(ClientSession.screen(client, FuelPumpScreen.class)));
            require(
                    context.computeOnClient(client -> ClientSession.screen(client, FuelPumpScreen.class)
                            .children()
                            .contains(buy)),
                    "a buy should not rebuild the pump's buttons");

            // The pick is the player's active pod: the repair station serves it too.
            context.setScreen(() -> null);
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.station())));
            ClientWait.screen(context, RepairStationScreen.class);
            awaitSwitch(context, scene.farName() + "  2/2 >");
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
                        .filter(button ->
                                SWITCH.matcher(button.getMessage().getString()).matches())
                        .findFirst();
    }

    /** The tank line the screen draws now, or what it draws instead when it draws none. */
    private static String tank(FuelPumpScreen screen) {
        List<DrawnText.Drawn> drawn = DrawnText.of(screen);
        return drawn.stream()
                .map(DrawnText.Drawn::text)
                .filter(text -> text.startsWith("TANK"))
                .findFirst()
                .orElseGet(() -> "no tank line among "
                        + drawn.stream().map(DrawnText.Drawn::shortText).toList());
    }

    /**
     * On the server: a charter with $20, a powered pump two blocks east of the player, a repair station north, an
     * upgrade terminal south and an ore processor north-east, and two of its pods parked west, the nearer with 2
     * litres and the farther with 8.
     */
    public static Scene setUp(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        require(
                Charters.found(server, player.getUUID(), "Pod Switch Charter").isEmpty(),
                "founding the charter should succeed");
        CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                .orElseThrow()
                .id();
        require(TestMoney.deposit(server, charter, 20).isEmpty(), "the deposit should succeed");
        BlockPos at = player.blockPosition();
        BlockPos pump = terminal(server, TerminalTypes.FUEL_PUMP, at.relative(Direction.EAST, 2));
        BlockPos processor = terminal(
                server,
                TerminalTypes.ORE_PROCESSOR,
                at.relative(Direction.EAST, 2).relative(Direction.NORTH, 2));
        BlockPos upgrade = terminal(server, TerminalTypes.UPGRADE_TERMINAL, at.relative(Direction.SOUTH, 2));
        BlockPos station = terminal(server, TerminalTypes.REPAIR_STATION, at.relative(Direction.NORTH, 2));
        PodEntity near = pod(player, charter, 2, 20f);
        PodEntity far = pod(player, charter, 5, 80f);
        return new Scene(pump, station, upgrade, processor, name(near), name(far));
    }

    /** Places a terminal of {@code type} at {@code pos}, with the town powered. */
    private static BlockPos terminal(MinecraftServer server, TerminalType type, BlockPos pos) {
        TownPowers.switchOn(server);
        server.overworld().setBlock(pos, type.block().defaultBlockState(), 3);
        return pos;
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

    /** What the switch calls {@code pod}: its serial and its paint's name, which matches the paint's id. */
    private static String name(PodEntity pod) {
        return PodComponents.registration(pod).orElseThrow().serial().toUpperCase(Locale.ROOT) + " "
                + PodCoat.paintOf(pod).orElseThrow().id().toUpperCase(Locale.ROOT);
    }
}
