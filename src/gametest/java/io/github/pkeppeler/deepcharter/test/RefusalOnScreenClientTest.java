package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminal;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.charter.terminal.ContractScreen;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

/**
 * #2431: a press the server refuses is read on the page it was made on, at each terminal, where the action bar is
 * covered. Each refusal has a cause the page did not know of when it was drawn. The pads are in {@code PadClientTest},
 * the write-off in {@code HangarClientTest}.
 */
public class RefusalOnScreenClientTest implements FabricClientGameTest {
    private static final long FUNDS = 100_000;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            OpenGround.prepare(context, server);
            BlockPos at = server.computeOnServer(world -> {
                TownPowers.switchOn(world);
                TownPowers.openBuildings(world);
                return player(world).blockPosition().east(2);
            });

            theContractTerminalSaysTheNameIsTaken(context, server, at);
            UUID pod = server.computeOnServer(RefusalOnScreenClientTest::charterWithAPod);
            thePumpSaysThePackIsFull(context, server, at);
            theUpgradeTerminalSaysThePodIsGone(context, server, at, pod);
            theOreProcessorSaysThereIsNothingToSell(context, server, at);
            // From here the crew has spent the account.
            server.runOnServer(world -> require(
                    TestMoney.spend(world, charter(world), account(world)).isEmpty(), "spending should succeed"));
            ClientWait.until(
                    context,
                    "the empty account",
                    client -> ClientCharter.view()
                            .filter(found -> found.balance() == 0)
                            .isPresent());
            pressIsRefused(
                    context,
                    server,
                    at,
                    TerminalTypes.REPAIR_STATION,
                    RepairStationScreen.class,
                    "REPAIR 10 HP",
                    "The account does not hold that much");
            pressIsRefused(
                    context,
                    server,
                    at,
                    TerminalTypes.COMPANY_STORE,
                    RepairStationScreen.class,
                    "BUY ",
                    "The account does not hold that much");
            pressIsRefused(
                    context,
                    server,
                    at,
                    HangarTerminal.TYPE,
                    HangarScreen.class,
                    "MOVE",
                    "Need 2 empty pods at the bay");
            context.setScreen(() -> null);
        }
    }

    private static void theContractTerminalSaysTheNameIsTaken(
            ClientGameTestContext context, TestServerContext server, BlockPos at) {
        open(context, server, at, ContractTerminal.TYPE, ContractScreen.class);
        // Someone else founds under the name the moment before.
        server.runOnServer(world ->
                require(Charters.found(world, UUID.randomUUID(), "Taken Name").isEmpty(), "founding should succeed"));
        ClientWait.until(
                context,
                "the name field",
                client -> client.gui.screen() instanceof ContractScreen screen
                        && screen.children().stream().anyMatch(EditBox.class::isInstance));
        context.runOnClient(client -> screen(client).children().stream()
                .filter(EditBox.class::isInstance)
                .map(EditBox.class::cast)
                .forEach(field -> field.setValue("Taken Name")));
        press(context, "FOUND CHARTER");
        awaitRefusal(context, "Another charter has that name");
    }

    private static void thePumpSaysThePackIsFull(ClientGameTestContext context, TestServerContext server, BlockPos at) {
        open(context, server, at, TerminalTypes.FUEL_PUMP, FuelPumpScreen.class);
        server.runOnServer(world -> {
            for (int slot = 0; slot < 36; slot++) {
                player(world).getInventory().setItem(slot, new ItemStack(Items.DIRT, 64));
            }
        });
        press(context, "TANK $");
        awaitRefusal(context, "Your inventory is full");
        // The next press that works clears it.
        server.runOnServer(world -> player(world).getInventory().clearContent());
        press(context, "TANK $");
        awaitNoRefusal(context, "Your inventory is full");
    }

    private static void theUpgradeTerminalSaysThePodIsGone(
            ClientGameTestContext context, TestServerContext server, BlockPos at, UUID pod) {
        open(context, server, at, TerminalTypes.UPGRADE_TERMINAL, UpgradeScreen.class);
        // A crew mate flies the pod off while the page still shows it.
        server.runOnServer(
                world -> pod(world, pod).setPos(pod(world, pod).position().add(0, 0, 30)));
        press(context, "BUY TIER 1");
        awaitRefusal(context, "Park a pod of your charter at the terminal first");
        server.runOnServer(
                world -> pod(world, pod).setPos(pod(world, pod).position().add(0, 0, -30)));
    }

    private static void theOreProcessorSaysThereIsNothingToSell(
            ClientGameTestContext context, TestServerContext server, BlockPos at) {
        open(context, server, at, TerminalTypes.ORE_PROCESSOR, OreProcessorScreen.class);
        press(context, "SELL ALL CARRIED CARGO");
        awaitRefusal(context, "There is no ore or find to sell");
        press(context, "WITHDRAW ORE");
        awaitNoRefusal(context, "There is no ore or find to sell");
    }

    private static void pressIsRefused(
            ClientGameTestContext context,
            TestServerContext server,
            BlockPos at,
            TerminalType type,
            Class<? extends Screen> page,
            String button,
            String line) {
        open(context, server, at, type, page);
        press(context, button);
        awaitRefusal(context, line);
    }

    private static void open(
            ClientGameTestContext context,
            TestServerContext server,
            BlockPos at,
            TerminalType type,
            Class<? extends Screen> page) {
        context.setScreen(() -> null);
        server.runOnServer(world -> {
            world.overworld().setBlock(at, Blocks.AIR.defaultBlockState(), 3);
            world.overworld().setBlock(at, type.block().defaultBlockState(), 3);
        });
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(at)));
        ClientWait.screen(context, page);
    }

    /** Presses the first live button whose label starts with {@code label}. */
    private static void press(ClientGameTestContext context, String label) {
        ClientWait.until(
                context,
                "the button " + label,
                client -> client.gui.screen() != null && button(client, label).isPresent(),
                client -> ClientChecks.buttons(screen(client)).stream()
                        .map(ClientChecks::labelOf)
                        .toList()
                        .toString());
        context.clickScreenButton(context.computeOnClient(
                client -> button(client, label).orElseThrow().getMessage().getString()));
    }

    private static Optional<Button> button(Minecraft client, String label) {
        return ClientChecks.buttons(screen(client)).stream()
                .filter(button ->
                        button.active && button.getMessage().getString().startsWith(label))
                .findFirst();
    }

    private static void awaitRefusal(ClientGameTestContext context, String words) {
        ClientWait.until(
                context,
                "the page saying '" + words + "' in the refusal's colour",
                client -> client.gui.screen() != null && refusals(client).contains(words),
                client -> "the page says " + drawn(client));
    }

    private static void awaitNoRefusal(ClientGameTestContext context, String words) {
        ClientWait.until(
                context,
                "the page no longer saying '" + words + "'",
                client -> client.gui.screen() != null && !refusals(client).contains(words),
                client -> "the page says " + drawn(client));
    }

    /** What the page draws in the refusal's colour, its rows joined. */
    private static String refusals(Minecraft client) {
        int colour = CrtTuning.current().refusalColor();
        return DrawnText.of(screen(client)).stream()
                .filter(line -> line.color() == colour)
                .map(DrawnText.Drawn::text)
                .collect(Collectors.joining(" "));
    }

    private static List<String> drawn(Minecraft client) {
        return DrawnText.of(screen(client)).stream().map(DrawnText.Drawn::text).toList();
    }

    private static Screen screen(Minecraft client) {
        return Objects.requireNonNull(client.gui.screen(), "a terminal's page is open");
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static CharterId charter(MinecraftServer server) {
        return Charters.charterOfOrThrow(server, player(server).getUUID())
                .orElseThrow()
                .id();
    }

    private static long account(MinecraftServer server) {
        return Charters.findOrThrow(server, charter(server)).orElseThrow().account();
    }

    private static PodEntity pod(MinecraftServer server, UUID id) {
        return (PodEntity) Objects.requireNonNull(server.overworld().getEntity(id), "the pod is in the level");
    }

    /** The player's charter with {@link #FUNDS}, and its damaged pod parked beside them. */
    private static UUID charterWithAPod(MinecraftServer server) {
        ServerPlayer player = player(server);
        require(Charters.found(server, player.getUUID(), "Refused Crew").isEmpty(), "founding should succeed");
        require(TestMoney.deposit(server, charter(server), FUNDS).isEmpty(), "funding should succeed");
        PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
        pod.setPos(player.position().add(0, 0, 4));
        server.overworld().addFreshEntity(pod);
        PodComponents.register(pod, charter(server));
        pod.setHull(pod.maxHull() - 40f);
        return pod.getUUID();
    }
}
