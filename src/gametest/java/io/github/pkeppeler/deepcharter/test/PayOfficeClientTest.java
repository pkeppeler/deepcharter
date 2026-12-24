package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Client GameTest for #2205: a player presses through the fuse at the upgrade terminal and the spare tank at the pump,
 * then the Pay Office wakes over ticks: the shutter lifts, then its lamps come on.
 */
public class PayOfficeClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context,
                    "the colony",
                    () -> singleplayer
                            .getServer()
                            .computeOnServer(server -> Colony.placed(server).isPresent()),
                    () -> "no colony");
            singleplayer.getServer().runOnServer(PayOfficeClientTest::setUp);
            BlockPos upgrade = anchor(singleplayer, ColonyAnchor.UPGRADE_TERMINAL);
            BlockPos pump = anchor(singleplayer, ColonyAnchor.FUEL_PUMP);

            stand(singleplayer, upgrade.south(2));
            open(context, upgrade, UpgradeScreen.class);
            // The pod at the pump is in this terminal's reach too, so the screen opens on the parts.
            context.clickScreenButton("FUSES");
            context.clickScreenButton("PAY OFFICE FUSE  $100");
            awaitCarried(context, singleplayer, Building.PAY_OFFICE.fuse());
            context.waitTicks(5); // tick-wait: the pack reaches the client and the row is rebuilt
            context.takeScreenshot("pay-office-fuse-in-pack");
            context.setScreen(() -> null);

            stand(singleplayer, pump.south(2));
            open(context, pump, FuelPumpScreen.class);
            context.clickScreenButton("TANK $100");
            awaitCarried(context, singleplayer, RepairRegistry.item(Consumable.RESERVE_FUEL_TANK));
            context.setScreen(() -> null);

            wake(context, singleplayer);
        }
    }

    private static void setUp(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        require(Charters.found(server, player.getUUID(), "Fuse Crew").isEmpty(), "founding succeeds");
        var charter = Charters.readableCharterOf(server, player.getUUID()).orElseThrow();
        require(TestMoney.deposit(server, charter.id(), 1_000).isEmpty(), "funding succeeds");
        require(Terminals.powerOn(player), "the town powers");
        // Past layer 1, so the terminal sells the Pay Office's fuse: until then the tow job is how it is come by.
        int layerTwo = LayerChain.topDepth(server.overworld(), 2);
        Charters.recordDeepestPoint(server, charter.id(), layerTwo);
        // A pod at the pump, for the pump's screen.
        BlockPos pump = Colony.anchor(server, ColonyAnchor.FUEL_PUMP).orElseThrow();
        PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
        pod.setPos(Vec3.atBottomCenterOf(pump.east(3)));
        server.overworld().addFreshEntity(pod);
        PodComponents.register(pod, charter.id());
    }

    /** The lower cell of the doorway clears before the upper, and every lamp of the building comes on after. */
    private static void wake(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        List<BlockPos> door = singleplayer.getServer().computeOnServer(PayOfficeClientTest::door);
        List<BlockPos> lamps = singleplayer.getServer().computeOnServer(server -> {
            BlockPos centre = Colony.placed(server).orElseThrow().center();
            return ColonyLayout.read(server).power().orElseThrow().lights().stream()
                    .filter(light -> light.building().equals(Optional.of(Building.PAY_OFFICE.id())))
                    .map(light -> centre.offset(light.at()))
                    .toList();
        });
        stand(singleplayer, door.getFirst().relative(Direction.NORTH, 4));
        context.waitTicks(20); // tick-wait: the chunks round the door are loaded and ticking
        require(
                singleplayer.getServer().computeOnServer(server -> shut(server, door.getFirst())),
                "the door is shut before the fuse");
        singleplayer
                .getServer()
                .runOnServer(server -> require(
                        Buildings.wake(server.getPlayerList().getPlayers().getFirst(), Building.PAY_OFFICE),
                        "the Pay Office wakes"));
        ClientWait.until(
                context,
                "the lower cell up with the upper still down",
                () -> singleplayer
                        .getServer()
                        .computeOnServer(server -> !shut(server, door.getFirst()) && shut(server, door.getLast())),
                () -> "the shutter did not lift a cell at a time");
        ClientWait.until(
                context,
                "the doorway clear and every lamp on",
                () -> singleplayer
                        .getServer()
                        .computeOnServer(server -> !shut(server, door.getLast())
                                && lamps.stream()
                                        .allMatch(pos -> on(server.overworld().getBlockState(pos)))),
                () -> "the sweep did not reach the lamps");
    }

    private static List<BlockPos> door(MinecraftServer server) {
        BlockPos centre = Colony.placed(server).orElseThrow().center();
        return Objects.requireNonNull(ColonyLayout.read(server)
                        .power()
                        .orElseThrow()
                        .buildings()
                        .get(Building.PAY_OFFICE.id()))
                .door()
                .stream()
                .map(centre::offset)
                .toList();
    }

    private static boolean shut(MinecraftServer server, BlockPos pos) {
        return server.overworld().getBlockState(pos).is(ColonyKit.SHUTTER);
    }

    private static boolean on(BlockState state) {
        return state.hasProperty(TextureProperties.ACTIVE)
                ? state.getValue(TextureProperties.ACTIVE)
                : state.getLightEmission() > 0;
    }

    private static BlockPos anchor(TestSingleplayerContext singleplayer, ColonyAnchor anchor) {
        return singleplayer
                .getServer()
                .computeOnServer(server -> Colony.anchor(server, anchor).orElseThrow());
    }

    private static void stand(TestSingleplayerContext singleplayer, BlockPos pos) {
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .teleportTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5));
    }

    private static <T extends net.minecraft.client.gui.screens.Screen> void open(
            ClientGameTestContext context, BlockPos terminal, Class<T> screen) {
        context.waitTicks(5); // tick-wait: the player is where they were put before they ask
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(terminal)));
        ClientWait.screen(context, screen);
    }

    private static void awaitCarried(ClientGameTestContext context, TestSingleplayerContext singleplayer, Item item) {
        ClientWait.until(
                context,
                "one " + item + " in the pack",
                () -> singleplayer
                        .getServer()
                        .computeOnServer(server -> server.getPlayerList()
                                        .getPlayers()
                                        .getFirst()
                                        .getInventory()
                                        .countItem(item)
                                == 1),
                () -> "not bought");
    }
}
