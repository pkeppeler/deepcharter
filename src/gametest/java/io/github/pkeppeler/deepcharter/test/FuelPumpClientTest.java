package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.client.ui.AboutTip;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.fuel.FuelCan;
import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.outpost.OutpostHabitability;
import io.github.pkeppeler.deepcharter.outpost.OutpostRiskNotices;
import io.github.pkeppeler.deepcharter.outpost.OutpostRiskNotices.Unattended;
import io.github.pkeppeler.deepcharter.outpost.Ratings;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodCoolantTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.suit.OutpostRisks;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.SlotClicks;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Client GameTest for #69: the pump screen shows the account and the parked pod's tank, its buttons are live only when a press
 * could work, a press buys through the server, and an account that cannot pay changes nothing.
 */
public class FuelPumpClientTest implements FabricClientGameTest {
    /** Dollars the charter starts with. */
    public static final long START_BALANCE = 20;
    /** The pod starts with 2 of its 10 litres. */
    public static final float START_FUEL_PERCENT = 20f;

    private static final float EPSILON = 0.01f;
    /** Marks the pod that burns no fuel while the test waits, so the litres can be compared exactly. */
    private static final String FROZEN = "fuel-pump-test-frozen";

    static {
        PodEvents.IS_POWERED.register(pod -> !pod.entityTags().contains(FROZEN));
    }

    /** What the scene gives the test. */
    public record Scene(BlockPos pump, CharterId charter, UUID pod) {}

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            OpenGround.prepare(context, singleplayer.getServer());
            Scene scene = singleplayer.getServer().computeOnServer(FuelPumpClientTest::setUp);
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.pump())));
            ClientWait.screen(context, FuelPumpScreen.class);
            FuelPumpScreen screen =
                    context.computeOnClient(client -> ClientSession.screen(client, FuelPumpScreen.class));
            ClientWait.until(
                    context,
                    "the fuel pump screen finished typing",
                    client -> screen.typewriter().done(),
                    client -> "typewriter text '" + screen.typewriter().text() + "'");
            require(
                    screen.typewriter().text().contains("$1 A LITRE"),
                    "the screen names the price, got '" + screen.typewriter().text() + "'");
            ClientWait.until(
                    context,
                    "the starting balance and a parked pod",
                    client -> ClientCharter.view().isPresent()
                            && ClientCharter.view().get().balance() == START_BALANCE
                            && !Terminals.parkedPods(ClientLight.clientLevel(client), scene.pump())
                                    .isEmpty(),
                    client -> "charter " + ClientCharter.view());

            // 2 of 10 litres: there is room for 5 but not for 10.
            require(
                    live(context, screen, "BUY 1 L")
                            && live(context, screen, "BUY 5 L")
                            && !live(context, screen, "BUY 10 L")
                            && live(context, screen, "FILL UP"),
                    "with 8 litres of room and $20, the 1 and 5 litre buttons and FILL UP are live and the 10 litre button is not");

            context.clickScreenButton("BUY 5 L");
            ClientWait.until(
                    context,
                    "the balance after the first purchase",
                    client -> ClientCharter.view().get().balance() == START_BALANCE - 5,
                    client -> "charter " + ClientCharter.view());
            ClientWait.until(
                    context,
                    "7 L in the pod's tank",
                    client -> Math.abs(litres(client, scene) - 7f) < EPSILON,
                    client -> "litres " + litres(client, scene));
            require(
                    context.computeOnClient(client -> client.gui.screen() == screen),
                    "the server's answer must not replace the screen");

            context.clickScreenButton("FILL UP");
            ClientWait.until(
                    context,
                    "the balance after the second purchase",
                    client -> ClientCharter.view().get().balance() == START_BALANCE - 5 - 3,
                    client -> "charter " + ClientCharter.view());
            ClientWait.until(
                    context,
                    "10 L in the pod's tank",
                    client -> Math.abs(litres(client, scene) - 10f) < EPSILON,
                    client -> "litres " + litres(client, scene));
            context.waitTicks(2);
            require(
                    !live(context, screen, "BUY 1 L") && !live(context, screen, "FILL UP"),
                    "with a full tank no buy button is live");

            // An empty account: nothing is live, and a press sent anyway is refused and changes nothing.
            singleplayer.getServer().runOnServer(server -> {
                TestMoney.spend(
                        server,
                        scene.charter(),
                        Charters.findOrThrow(server, scene.charter())
                                .orElseThrow()
                                .account());
                pod(server, scene).setFuel(0f);
            });
            ClientWait.until(
                    context,
                    "an empty account and a full-priced tank",
                    client -> ClientCharter.view().get().balance() == 0 && litres(client, scene) < EPSILON,
                    client -> "charter " + ClientCharter.view() + ", litres " + litres(client, scene));
            context.waitTicks(2);
            require(
                    !live(context, screen, "BUY 1 L") && !live(context, screen, "FILL UP"),
                    "with an empty account no buy button is live");
            CompoundTag args = new CompoundTag();
            args.putInt(FuelPump.LITRES_KEY, 1);
            Optional<UUID> shown = Optional.of(singleplayer
                    .getServer()
                    .computeOnServer(server -> pod(server).getUUID()));
            context.runOnClient(client ->
                    ClientPlayNetworking.send(new TerminalActionPayload(scene.pump(), shown, FuelPump.BUY, args)));
            context.waitTicks(20);
            float afterRefusal = singleplayer
                    .getServer()
                    .computeOnServer(server -> pod(server, scene).fuel());
            require(
                    afterRefusal == 0f,
                    "a purchase with an empty account must not fuel the pod, fuel is " + afterRefusal);
            coolantRow(context, singleplayer, screen, scene);
            canButton(context, singleplayer, screen);
            wreckAtThePump(context, singleplayer, screen, scene);
            debtAtTheSmallestGui(
                    context,
                    singleplayer,
                    context.computeOnClient(client -> ClientSession.screen(client, FuelPumpScreen.class)),
                    scene);
            context.setScreen(() -> null);
        }
    }

    /**
     * The COOLANT row (#1666): greyed with its reason while the pod has no coolant system, live once it has one
     * and the account pays, greyed again on a full rack; inside the content and clear of CLOSE at the window's GUI and
     * the narrowest; the coolant line fits there, and the tip's readout rect is where the line is drawn. The tip
     * names the cells a canister quenches.
     */
    private static void coolantRow(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, FuelPumpScreen screen, Scene scene) {
        context.waitTicks(2);
        require(
                context.computeOnClient(client -> !screen.coolantButton().active
                        && screen.coolantGreyed(clientPod(client, scene))
                                .equals(Optional.of("screen.deepcharter.fuel_pump.coolant_greyed.no_part"))),
                "with no coolant system COOLANT is greyed and says why");
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ScannerPods.fit(server, player, pod(server, scene), ComponentTrack.COOLANT, 2);
            CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                    .orElseThrow()
                    .id();
            TestMoney.deposit(server, charter, 1_000);
        });
        ClientWait.until(
                context,
                "a coolant system on the pod and money to load it",
                client -> screen.coolantButton().active,
                client -> "greyed " + screen.coolantGreyed(clientPod(client, scene)));
        String about = context.computeOnClient(client ->
                screen.coolantButton().about().map(Component::getString).orElse(""));
        require(
                about.contains(Integer.toString(PodCoolantTuning.DEFAULT.quenchesPerCanister())),
                "the coolant tip names the cells a canister quenches, got '" + about + "'");
        for (int[] size : new int[][] {{427, 240}, {320, 240}}) {
            context.runOnClient(client -> screen.resize(size[0], size[1]));
            context.waitTicks(2);
            context.runOnClient(client -> {
                CrtButton load = screen.coolantButton();
                Button close = ClientChecks.button(screen, "CLOSE");
                AboutTip.Bounds content = screen.tipBounds();
                require(
                        load.getX() >= close.getX() + close.getWidth()
                                && load.getX() >= content.left()
                                && load.getX() + load.getWidth() <= content.right(),
                        "at " + size[0] + " wide COOLANT sits right of CLOSE and inside the content: load "
                                + AboutTip.Rect.of(load) + ", close at " + close.getX() + "+" + close.getWidth()
                                + ", content "
                                + content);
                String line = FuelPumpScreen.coolantLine(clientPod(client, scene));
                require(
                        client.font.width(line) <= content.right() - content.left(),
                        "at " + size[0] + " wide the coolant line '" + line + "' fits the content");
                AboutTip.Rect readout = screen.tipReadouts().get(2);
                require(
                        readout.y() == screen.coolantLineY(),
                        "the coolant tip rect is at y " + readout.y() + ", the line is drawn at "
                                + screen.coolantLineY());
            });
        }
        context.clickScreenButton("COOLANT");
        // The button is inactive from the press: only the rack reading full says the answer has come.
        ClientWait.until(
                context,
                "a full coolant rack",
                client -> screen.coolantGreyed(clientPod(client, scene))
                        .equals(Optional.of("screen.deepcharter.fuel_pump.coolant_greyed.full")),
                client -> "greyed " + screen.coolantGreyed(clientPod(client, scene)));
        context.waitTicks(2);
        require(context.computeOnClient(client -> !screen.coolantButton().active), "a full rack greys COOLANT");
    }

    /**
     * The fuel can button (#2275): it sells a can to a player with none, then fills the one they carry, and greys out
     * with the reason once that is full. The four buttons of its row stand clear of each other and hold their labels at
     * the window's GUI and the narrowest.
     */
    private static void canButton(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, FuelPumpScreen screen) {
        long before =
                context.computeOnClient(client -> ClientCharter.view().get().balance());
        long price = Consumable.FUEL_CAN.price();
        String buy = "CAN $" + price;
        require(live(context, screen, buy), "with no can in the pack '" + buy + "' is live");
        rowFits(context, screen, buy);
        context.clickScreenButton(buy);
        ClientWait.until(
                context,
                "a can in the pack and FILL CAN live",
                client -> screen.canButton().active
                        && screen.canButton().getMessage().getString().equals("FILL CAN"),
                client -> screen.canButton().getMessage().getString() + ", live " + screen.canButton().active);
        rowFits(context, screen, "FILL CAN");
        String fillLine = TerminalWares.about(TerminalTypes.FUEL_PUMP, FuelPump.ware(FuelCan.FILL))
                .getString();
        require(
                context.computeOnClient(client -> screen.canButton()
                                .about()
                                .map(Component::getString)
                                .orElse(""))
                        .equals(fillLine),
                "FILL CAN says what a fill does and costs");
        context.clickScreenButton("FILL CAN");
        ClientWait.until(
                context,
                "a full can, and the button greyed",
                client -> !screen.canButton().active && FuelCan.carriesFuel(ClientSession.player(client)),
                client -> "live " + screen.canButton().active);
        require(
                context.computeOnClient(client -> screen.canButton()
                                .about()
                                .map(Component::getString)
                                .orElse(""))
                        .equals("The fuel can is full"),
                "a full can greys FILL CAN and says so");
        rowFits(context, screen, "CAN FULL");
        // #2372: a can another version saved is no can: the button sells a new one, which it then fills.
        singleplayer.getServer().runOnServer(server -> {
            for (ItemStack stack :
                    server.getPlayerList().getPlayers().getFirst().getInventory()) {
                if (stack.is(FuelRegistry.FUEL_CAN)) {
                    stack.set(FuelRegistry.FUEL_LITRES, new Versioned.Unreadable<>(UnreadableChecks.futureData()));
                }
            }
        });
        ClientWait.until(
                context,
                "'" + buy + "' offered to a player with only an unreadable can",
                client -> screen.canButton().active
                        && screen.canButton().getMessage().getString().equals(buy),
                client -> screen.canButton().getMessage().getString() + ", live " + screen.canButton().active);
        long paid = before
                - context.computeOnClient(client -> ClientCharter.view().get().balance());
        long due = price + FuelTuning.DEFAULT.can().shownLitres() * FuelTuning.DEFAULT.pricePerLitre();
        require(paid == due, "the can and its litres cost $" + due + ", paid $" + paid);
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .getInventory()
                        .clearContent());
    }

    /**
     * #2372: a wreck at the pump greys every fuel button, whose tips say why, and its fuel slot refuses coal with the
     * same line, drawn inside the screen at the window's GUI and the narrowest. Puts the pod back as it was.
     */
    private static void wreckAtThePump(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, FuelPumpScreen screen, Scene scene) {
        String line = Component.translatable("message.deepcharter.fuel.wreck").getString();
        float hull = singleplayer.getServer().computeOnServer(server -> {
            PodEntity pod = pod(server, scene);
            float full = pod.hull();
            pod.setFuel(START_FUEL_PERCENT);
            TestMoney.deposit(server, scene.charter(), 1_000);
            pod.damageHull(pod.maxHull());
            return full;
        });
        ClientWait.until(
                context, "FILL UP greyed on a wreck", client -> !ClientChecks.button(screen, "FILL UP").active);
        for (String label : List.of("BUY 1 L", "BUY 5 L", "BUY 10 L", "FILL UP")) {
            require(!live(context, screen, label), label + " is greyed on a wreck");
            require(
                    context.computeOnClient(client -> ((CrtButton) ClientChecks.button(screen, label))
                                    .about()
                                    .map(Component::getString)
                                    .orElse(""))
                            .equals(line),
                    label + " says why it is greyed");
        }
        context.setScreen(() -> null);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.getInventory().add(new ItemStack(Items.COAL, 3));
            require(PodMenu.open(player, pod(server, scene)).isEmpty(), "the pod screen should open");
        });
        ClientWait.screen(context, PodScreen.class);
        PodScreen pod = context.computeOnClient(client -> ClientSession.screen(client, PodScreen.class));
        SlotClicks.click(context, pod, SlotClicks.inventorySlot(context, pod, Items.COAL));
        for (int[] size : new int[][] {{427, 240}, {320, 240}}) {
            context.runOnClient(client -> pod.resize(size[0], size[1]));
            context.waitTicks(2);
            SlotClicks.click(context, pod, pod.getMenu().fuelSlot());
            ClientWait.until(
                    context,
                    "the refusal on the pod screen",
                    client -> pod.getMenu().refusal().isPresent());
            context.waitTicks(2);
            // The pod screen draws its lines in capitals, and wraps them.
            List<DrawnText.Drawn> drawn = context.computeOnClient(client -> DrawnText.of(pod));
            String joined = drawn.stream().map(DrawnText.Drawn::text).collect(Collectors.joining(" "));
            String said = line.toUpperCase(Locale.ROOT);
            require(
                    joined.replace(" ", "").contains(said.replace(" ", "")),
                    "the pod screen says '" + said + "' at " + size[0] + ", it draws '" + joined + "'");
            context.runOnClient(client -> drawn.stream()
                    .filter(text -> said.contains(text.text()))
                    .forEach(text -> ClientChecks.textLeavesScreen(
                                    pod,
                                    "the refusal",
                                    text.box().x(),
                                    text.box().y(),
                                    text.text())
                            .ifPresent(problem -> require(false, problem))));
        }
        context.setScreen(() -> null);
        singleplayer.getServer().runOnServer(server -> {
            Wrecks.restore(pod(server, scene), hull);
            server.getPlayerList().getPlayers().getFirst().getInventory().clearContent();
        });
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.pump())));
        ClientWait.screen(context, FuelPumpScreen.class);
    }

    private static void rowFits(ClientGameTestContext context, FuelPumpScreen screen, String can) {
        for (int[] size : new int[][] {{427, 240}, {320, 240}}) {
            context.runOnClient(client -> screen.resize(size[0], size[1]));
            context.waitTicks(2);
            context.runOnClient(client -> {
                int right = screen.tipBounds().left();
                for (String label : List.of("CLOSE", "COOLANT", can, "TANK $" + Consumable.RESERVE_FUEL_TANK.price())) {
                    Button button = ClientChecks.button(screen, label);
                    require(button.getX() >= right, label + " overlaps the button before it at " + size[0]);
                    require(
                            client.font.width(label) <= button.getWidth() - 4,
                            label + " is wider than its button at " + size[0]);
                    right = button.getX() + button.getWidth();
                }
                require(right <= screen.tipBounds().right(), "the row leaves the content at " + size[0]);
            });
        }
    }

    /**
     * In debt (#2196) the pump keeps its price line and draws what is owed under the account. At 320 by 240, under the
     * longest risk notice and with the coolant line showing, every line stays on the screen and clear of the buttons.
     */
    private static void debtAtTheSmallestGui(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, FuelPumpScreen screen, Scene scene) {
        singleplayer
                .getServer()
                .runOnServer(server -> require(
                        TestMoney.borrow(server, scene.charter(), 999_999).isEmpty(), "borrowing should succeed"));
        ClientWait.until(
                context,
                "the debt on the client",
                client ->
                        ClientCharter.view().map(charter -> charter.debt() > 0).orElse(false),
                client -> "charter " + ClientCharter.view());
        context.runOnClient(client -> {
            PodEntity pod = clientPod(client, scene).orElseThrow();
            PodChoice.Option shown = new PodChoice.Option(pod.getUUID(), "MOLE-0001", Optional.empty());
            screen.take(new TerminalView(
                    scene.pump(),
                    TerminalTypes.FUEL_PUMP.id(),
                    Optional.empty(),
                    Stream.concat(
                                    OutpostRisks.lines(
                                            Optional.of(new Ratings(5, 5, 5, 5)),
                                            new OutpostHabitability.Status(false, 442, 442, OutpostHabitability.AXES))
                                            .stream(),
                                    OutpostRiskNotices.lines(new Unattended(9999, 442, true, 9999)).stream())
                            .toList(),
                    new PodChoice(List.of(shown), Optional.of(shown.id()))));
            screen.resize(320, 240);
        });
        context.waitTicks(2);
        context.runOnClient(client -> {
            List<DrawnText.Drawn> drawn = DrawnText.of(screen);
            require(
                    drawn.stream().anyMatch(line -> line.text().startsWith("DEBT $")),
                    "the pump shows the debt: " + drawn);
            String coolant = FuelPumpScreen.coolantLine(clientPod(client, scene));
            require(
                    !coolant.isEmpty() && drawn.stream().anyMatch(line -> coolant.equals(line.text())),
                    "the coolant line shows: " + drawn);
            List<Button> buttons = ClientChecks.buttons(screen);
            for (DrawnText.Drawn line : drawn) {
                ClientChecks.textLeavesScreen(
                                screen,
                                "a pump line",
                                line.box().x(),
                                line.box().y(),
                                line.text())
                        .or(() -> ClientChecks.textUnderButton(
                                "a pump line", line.box().x(), line.box().y(), line.text(), buttons))
                        .ifPresent(problem -> require(
                                false,
                                "in debt at 320 by 240: " + problem + " | " + drawn + " | "
                                        + buttons.stream()
                                                .map(b -> b.getMessage().getString() + "@" + b.getY())
                                                .toList()));
            }
        });
    }

    /**
     * The player founds a charter with {@link #START_BALANCE} dollars, with a powered pump two blocks east and its own
     * pod three blocks west, which has {@link #START_FUEL_PERCENT} of its tank. Public for the evidence scenario.
     */
    // seats-pod: parks the pump's pod beside the player on the world's own ground, which no carve has touched
    public static Scene setUp(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        require(
                Charters.found(server, player.getUUID(), "Pump Test Charter").isEmpty(),
                "founding the charter should succeed");
        CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                .orElseThrow()
                .id();
        require(TestMoney.deposit(server, charter, START_BALANCE).isEmpty(), "the deposit should succeed");
        TownPowers.switchOn(server);
        BlockPos pump = player.blockPosition().relative(Direction.EAST, 2);
        server.overworld().setBlock(pump, TerminalTypes.FUEL_PUMP.block().defaultBlockState(), 3);
        PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
        pod.setPos(player.position().relative(Direction.WEST, 3));
        player.level().addFreshEntity(pod);
        PodComponents.register(pod, charter);
        pod.setFuel(START_FUEL_PERCENT);
        pod.addTag(FROZEN);
        return new Scene(pump, charter, pod.getUUID());
    }

    /** The pod {@link #setUp} parked, not the colony's derelict Mole. Public for the evidence scenarios. */
    public static PodEntity pod(MinecraftServer server, Scene scene) {
        return TestEntities.require(server.overworld(), scene.pod(), PodEntity.class);
    }

    private static float litres(Minecraft client, Scene scene) {
        List<PodEntity> pods = Terminals.parkedPods(ClientLight.clientLevel(client), scene.pump());
        return pods.isEmpty() ? -1f : FuelPump.litres(pods.getFirst());
    }

    /** The pod parked at the pump as this client sees it. */
    private static Optional<PodEntity> clientPod(Minecraft client, Scene scene) {
        return Terminals.parkedPods(ClientLight.clientLevel(client), scene.pump()).stream()
                .findFirst();
    }

    private static boolean live(ClientGameTestContext context, FuelPumpScreen screen, String label) {
        return context.computeOnClient(client -> ClientChecks.button(screen, label).active);
    }
}
