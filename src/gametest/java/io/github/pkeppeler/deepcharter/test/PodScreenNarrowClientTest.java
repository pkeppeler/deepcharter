package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.LooseOreTuning;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuelSlot;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.FittedPods;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.SlotClicks;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartUnits;
import io.github.pkeppeler.deepcharter.upgrade.UnitTier;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Client GameTest for #2365, on a real window resized under the open pod screen: the same clicks with the real cursor
 * leave the server's pod the same in the wide layout and in the narrow one (shift-clicks into the hold, the hopper and
 * back, and a stack taken off the hold's second page), and a resize either way moves no item, the one on the cursor
 * included. It also holds what the narrow layout says of a shift-click into the view not shown.
 */
public class PodScreenNarrowClientTest implements FabricClientGameTest {
    /** The default window, and the smallest, both at GUI scale 2. */
    private static final int[] WIDE_WINDOW = {854, 480};

    private static final int[] NARROW_WINDOW = {640, 480};

    private static final Item GOLDIUM = OreRegistry.item(OreType.GOLDIUM);
    private static final int GOLD = 1; // ore does not stack
    private static final int SPOIL = 7;
    private static final int TORCHES = 9;
    private static final int COAL = 5;
    /** The hold slots past every bay, on the second page: what a hold keeps from before #2267 made the bays smaller. */
    private static final int TORCH_SLOT = PodMenu.HOLD_WINDOW + 2;

    private static final int LAST_SLOT = PodMenu.HOLD_WINDOW + 4;
    private static final int BRICKS = 3;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.arrived(context, singleplayer.getServer());
            String wide = clicked(context, singleplayer, false);
            String narrow = clicked(context, singleplayer, true);
            require(wide.equals(narrow), "the same clicks should leave the same pod: wide " + wide + ", " + narrow);
            saysWhatWentOutOfView(context, singleplayer);
            saysWhatASwapUsedUp(context, singleplayer);
        }
    }

    /** Stages a pod, makes the clicks in one layout and returns what the server holds after them. */
    private static String clicked(ClientGameTestContext context, TestSingleplayerContext singleplayer, boolean narrow) {
        clearPack(singleplayer);
        int id = FittedPods.stage(context, singleplayer, PodRegistry.BADGER);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            player.getInventory().add(new ItemStack(GOLDIUM, GOLD));
            player.getInventory().add(new ItemStack(Items.STONE, SPOIL));
            PodEntity pod = PodScreenLayoutClientTest.pod(player, id);
            pod.cargo().setAt(pod, HoldReason.GEAR, TORCH_SLOT, new ItemStack(Items.TORCH, TORCHES));
            pod.cargo().setAt(pod, HoldReason.GEAR, LAST_SLOT, new ItemStack(Items.STICK));
        });
        PodScreen screen = FittedPods.openScreen(context, singleplayer, id);
        ClientWait.until(context, "the pack on the client", client -> held(screen, Items.STONE) == SPOIL);
        resize(context, screen, narrow);

        // From the parts' view: the ore goes to the hold and the stone to the hopper, both out of sight when narrow.
        shiftFromPack(context, singleplayer, screen, GOLDIUM);
        shiftFromPack(context, singleplayer, screen, Items.STONE);
        if (narrow) {
            context.clickScreenButton("CARGO");
            require(
                    context.computeOnClient(
                            client -> screen.shows(screen.getMenu().holdSlot(0))),
                    "the tab should turn to the cargo view");
        }
        turnPage(context, singleplayer, screen, ">", 1);
        ClientWait.until(
                context,
                "the torches on the client's second page",
                client -> screen.getMenu().holdSlot(2).getItem().is(Items.TORCH));
        SlotClicks.click(
                context,
                screen,
                context.computeOnClient(client -> screen.getMenu().holdSlot(2)));
        onServer(
                context,
                singleplayer,
                "the torches on the cursor",
                player -> menu(player).getCarried().is(Items.TORCH));

        // A turn of the view and a resize either way, with a stack on the cursor and the second page open.
        if (narrow) {
            context.clickScreenButton("PARTS");
            context.clickScreenButton("CARGO");
        }
        resize(context, screen, !narrow);
        resize(context, screen, narrow);
        require(
                context.computeOnClient(client -> screen.getMenu().page() == 1
                        && screen.getMenu().getCarried().getCount() == TORCHES),
                "a turn or a resize should keep the page and the cursor's stack");
        if (narrow) {
            require(
                    context.computeOnClient(
                            client -> screen.shows(screen.getMenu().holdSlot(0))),
                    "a resize should keep the view");
        }
        // The slot it came from is past the bay's size, so the stack goes to the first page. It goes to another place
        // there, because two quick clicks on one slot are a double click.
        turnPage(context, singleplayer, screen, "<", 0);
        SlotClicks.click(
                context,
                screen,
                context.computeOnClient(client -> screen.getMenu().holdSlot(3)));
        onServer(
                context,
                singleplayer,
                "the torches in the hold",
                player -> PodScreenLayoutClientTest.pod(player, id)
                        .cargo()
                        .stackAt(3)
                        .is(Items.TORCH));
        // The ore back to the pack, from the hold's first slot, and in again.
        Slot first = context.computeOnClient(client -> screen.getMenu().holdSlot(0));
        SlotClicks.shiftClick(context, screen, first);
        onServer(
                context,
                singleplayer,
                "the ore back in the pack",
                player -> player.getInventory().countItem(GOLDIUM) == GOLD);
        ClientWait.until(context, "the ore back on the client", client -> held(screen, GOLDIUM) == GOLD);
        shiftFromPack(context, singleplayer, screen, GOLDIUM);

        resize(context, screen, false);
        PodScreenLayoutClientTest.close(context);
        return singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = player(server);
            PodEntity pod = PodScreenLayoutClientTest.pod(player, id);
            String found = "hold " + pod.cargo().occupied() + ", first "
                    + pod.cargo().stackAt(0) + ", fourth "
                    + pod.cargo().stackAt(3) + ", second page " + pod.cargo().stackAt(TORCH_SLOT) + " and "
                    + pod.cargo().stackAt(LAST_SLOT) + ", spoil "
                    + PodLining.readable(pod).orElseThrow().spoil() + ", pack torches "
                    + player.getInventory().countItem(Items.TORCH) + " stone "
                    + player.getInventory().countItem(Items.STONE) + " ore "
                    + player.getInventory().countItem(GOLDIUM);
            pod.discard();
            return found;
        });
    }

    /**
     * From the narrow cargo view, a shift-click into a slot of the other view is said on the message line: a unit that
     * fits, fuel and brick. A refused unit is not, nor is a shift-click into a slot in view.
     */
    private static void saysWhatWentOutOfView(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        clearPack(singleplayer);
        int id = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = player(server);
            PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
            pod.setPos(player.position().add(3, 0, 0));
            player.level().addFreshEntity(pod);
            PodComponents.register(
                    pod,
                    Charters.charterOfOrThrow(server, player.getUUID())
                            .orElseThrow()
                            .id());
            pod.setFuel(100f);
            player.getInventory().add(new ItemStack(PartUnits.unit(ComponentTrack.DRILL)));
            player.getInventory().add(new ItemStack(PartUnits.unit(ComponentTrack.HULL)));
            player.getInventory().add(new ItemStack(PartUnits.unit(ComponentTrack.SPOIL_HOPPER)));
            player.getInventory().add(new ItemStack(Items.STONE, SPOIL));
            player.getInventory().add(new ItemStack(Items.TORCH, TORCHES));
            player.getInventory().add(new ItemStack(Items.COAL, COAL));
            player.getInventory().add(new ItemStack(SlagBrick.item(), BRICKS));
            return pod.getId();
        });
        ClientWait.until(
                context,
                "the bare pod on the client",
                client -> ClientSession.player(client).level().getEntity(id) instanceof PodEntity);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            PodMenu.open(player, PodScreenLayoutClientTest.pod(player, id)).ifPresent(refusal -> {
                throw new AssertionError("the pod screen should open: " + refusal.getString());
            });
        });
        ClientWait.screen(context, PodScreen.class);
        PodScreen screen = context.computeOnClient(client -> ClientSession.screen(client, PodScreen.class));
        ClientWait.until(context, "the pack on the client", client -> held(screen, Items.COAL) == COAL);
        resize(context, screen, true);

        Component hullFitted = fitted("hull");
        Component drillFitted = fitted("drill");
        Component toFuel = Component.translatable("screen.deepcharter.pod.to_fuel_slot");
        Component toRack = Component.translatable("screen.deepcharter.pod.to_rack");
        Component toHold = Component.translatable("screen.deepcharter.pod.to_hold");
        Component toHopper = Component.translatable("screen.deepcharter.pod.to_hopper");

        // The parts' view. A unit fitted in view is not said; what goes to the hold or the hopper is, merged or not.
        shiftFromPack(context, singleplayer, screen, PartUnits.unit(ComponentTrack.HULL));
        saysNot(context, screen, hullFitted);
        shiftFromPack(context, singleplayer, screen, PartUnits.unit(ComponentTrack.SPOIL_HOPPER));
        shiftFromPack(context, singleplayer, screen, Items.STONE);
        says(context, screen, toHopper);
        shiftFromPack(context, singleplayer, screen, Items.TORCH);
        says(context, screen, toHold);
        give(context, singleplayer, screen, Items.TORCH);
        saysNot(context, screen, toHopper);
        shiftFromPack(context, singleplayer, screen, Items.TORCH);
        says(context, screen, toHold);

        // The cargo view. The hold is in view; the fitting, the fuel slot and the rack are not.
        context.clickScreenButton("CARGO");
        saysNot(context, screen, toHold);
        give(context, singleplayer, screen, Items.TORCH);
        shiftFromPack(context, singleplayer, screen, Items.TORCH);
        saysNot(context, screen, toHold);
        shiftFromPack(context, singleplayer, screen, PartUnits.unit(ComponentTrack.DRILL));
        says(context, screen, drillFitted);
        shiftFromPack(context, singleplayer, screen, Items.COAL);
        says(context, screen, toFuel);
        context.clickScreenButton("PARTS");
        context.clickScreenButton("CARGO");
        saysNot(context, screen, toFuel);
        shiftFromPack(context, singleplayer, screen, SlagBrick.item());
        says(context, screen, toRack);

        // The offhand goes to the pack, so nothing was loaded or fitted and nothing is said.
        shiftFromOffhand(context, singleplayer, screen, Items.COAL);
        saysNot(context, screen, toFuel);
        shiftFromOffhand(context, singleplayer, screen, SlagBrick.item());
        saysNot(context, screen, toRack);
        shiftFromOffhand(context, singleplayer, screen, PartUnits.unit(ComponentTrack.DRILL));
        saysNot(context, screen, drillFitted);

        // Refused: a second drill unit stays in the pack. The offhand left one there.
        SlotClicks.shiftClick(
                context, screen, SlotClicks.inventorySlot(context, screen, PartUnits.unit(ComponentTrack.DRILL)));
        onServer(
                context,
                singleplayer,
                "the refusal",
                player -> menu(player).refusal().isPresent());

        sendsAWrecksCoalPastItsFuelSlot(context, singleplayer, screen, id);

        resize(context, screen, false);
        PodScreenLayoutClientTest.close(context);
        singleplayer
                .getServer()
                .runOnServer(server ->
                        PodScreenLayoutClientTest.pod(player(server), id).discard());
    }

    /**
     * #2407: in the cargo view, coal shift-clicked in a wreck whose fuel slot holds coal goes to the hold, and the
     * screen does not say it was loaded.
     */
    private static void sendsAWrecksCoalPastItsFuelSlot(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodScreen screen, int id) {
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod = PodScreenLayoutClientTest.pod(player(server), id);
            pod.damageHull(pod.maxHull());
            PodFuelSlot.container(pod).setItem(0, new ItemStack(Items.COAL, 2));
        });
        ClientWait.until(
                context,
                "the wreck and its fuel slot on the client",
                client -> ClientSession.player(client).level().getEntity(id) instanceof PodEntity pod
                        && Wrecks.isWreck(pod)
                        && screen.getMenu().fuelSlot().getItem().getCount() == 2);
        give(context, singleplayer, screen, Items.COAL);
        shiftFromPack(context, singleplayer, screen, Items.COAL);
        saysNot(context, screen, Component.translatable("screen.deepcharter.pod.to_fuel_slot"));
        onServer(
                context,
                singleplayer,
                "the fuel slot as it was",
                player -> menu(player).fuelSlot().getItem().getCount() == 2);
        require(
                context.computeOnClient(
                        client -> screen.getMenu().fuelSlot().getItem().getCount() == 2),
                "the client's fuel slot should be as it was");
    }

    /**
     * #2412: a part swapped by a shift-click or by a click is said in either layout, its slot in view or not, and
     * the unit and the carried unit over its slot say beforehand what goes. With ore in a seated pilot's pack a line,
     * of a swap or of a move, takes the loose-ore warning's place until the next click or view.
     */
    private static void saysWhatASwapUsedUp(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        clearPack(singleplayer);
        int id = FittedPods.stage(context, singleplayer, PodRegistry.BADGER);
        PodScreen screen = FittedPods.openScreen(context, singleplayer, id);
        saysBeforehand(context, singleplayer, screen, id);
        saysWhatBecomesOfThePartUnder(context, singleplayer, screen, id);
        Component swapped = Component.translatable(
                "screen.deepcharter.pod.swapped", Component.translatable("item.deepcharter.part_drill"), 2, 1);
        for (boolean narrow : new boolean[] {false, true}) {
            resize(context, screen, narrow);
            for (boolean shift : new boolean[] {false, true}) {
                swapsIn(context, singleplayer, screen, id, shift);
                says(context, screen, swapped);
            }
        }
        resize(context, screen, false);
        PodScreenLayoutClientTest.close(context);

        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            player.startRiding(PodScreenLayoutClientTest.pod(player, id));
        });
        ClientWait.until(
                context,
                "the pilot seated",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity);
        PodScreen seated = FittedPods.openScreen(context, singleplayer, id);
        give(context, singleplayer, seated, GOLDIUM);
        Component loose = Component.translatable(
                "screen.deepcharter.pod.loose", Math.round(LooseOreTuning.DEFAULT.weightFactor()));
        says(context, seated, loose);
        swapsIn(context, singleplayer, seated, id, true);
        says(context, seated, swapped);
        saysNot(context, seated, loose);
        // The next click brings the warning back.
        SlotClicks.click(context, seated, SlotClicks.inventorySlot(context, seated, Items.AIR));
        says(context, seated, loose);
        // A move into the view not shown says so over the warning, until the view turns.
        resize(context, seated, true);
        give(context, singleplayer, seated, Items.TORCH);
        shiftFromPack(context, singleplayer, seated, Items.TORCH);
        Component toHold = Component.translatable("screen.deepcharter.pod.to_hold");
        says(context, seated, toHold);
        saysNot(context, seated, loose);
        context.clickScreenButton("CARGO");
        says(context, seated, loose);
        resize(context, seated, false);
        PodScreenLayoutClientTest.close(context);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            player.stopRiding();
            PodScreenLayoutClientTest.pod(player, id).discard();
        });
    }

    /** The tooltip of a unit in the pack, and of its filled slot under the carried unit, over a fitted drill. */
    private static void saysBeforehand(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodScreen screen, int id) {
        giveDrillUnit(context, singleplayer, screen, id);
        Item unit = PartUnits.unit(ComponentTrack.DRILL);
        Component replaces = Component.translatable("screen.deepcharter.pod.replaces", 1);
        SlotClicks.hover(context, screen, SlotClicks.inventorySlot(context, screen, unit));
        tooltipSays(context, screen, replaces);
        SlotClicks.click(context, screen, SlotClicks.inventorySlot(context, screen, unit));
        SlotClicks.hover(
                context,
                screen,
                context.computeOnClient(client -> screen.getMenu().partSlot(ComponentTrack.DRILL)));
        tooltipSays(context, screen, replaces);
        clearPack(singleplayer);
        singleplayer.getServer().runOnServer(server -> menu(player(server)).setCarried(ItemStack.EMPTY));
        ClientWait.until(
                context,
                "the unit gone from the cursor",
                client -> screen.getMenu().getCarried().isEmpty());
    }

    /**
     * #2482: a loose part over the charter's own lower one hands it back; over another charter's void part it promises
     * nothing, since that one drops at the pod.
     */
    private static void saysWhatBecomesOfThePartUnder(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodScreen screen, int id) {
        for (boolean own : new boolean[] {true, false}) {
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = player(server);
                PodEntity pod = PodScreenLayoutClientTest.pod(player, id);
                CharterId charter =
                        PodComponents.registration(pod).orElseThrow().owner();
                PodComponents.install(
                        pod,
                        ComponentItems.mint(
                                server, ComponentTrack.DRILL, 1, own ? charter : new CharterId(UUID.randomUUID())));
                player.getInventory().add(ComponentItems.mint(server, ComponentTrack.DRILL, 2, charter));
            });
            Item part = ComponentItems.item(ComponentTrack.DRILL);
            ClientWait.until(
                    context,
                    "the loose drill and the " + (own ? "own" : "void") + " one under it on the client",
                    client -> held(screen, part) == 1
                            && ComponentItems.labelOf(screen.getMenu()
                                            .partSlot(ComponentTrack.DRILL)
                                            .getItem())
                                    .map(label -> label.tier() == 1
                                            && ClientCharter.view()
                                                    .map(view -> view.id().equals(label.charter()) == own)
                                                    .orElse(false))
                                    .orElse(false));
            SlotClicks.hover(context, screen, SlotClicks.inventorySlot(context, screen, part));
            tooltipSays(
                    context,
                    screen,
                    Component.translatable(
                            own ? "screen.deepcharter.pod.replaces_dropped" : "screen.deepcharter.pod.replaces_void"));
            clearPack(singleplayer);
        }
    }

    private static void tooltipSays(ClientGameTestContext context, PodScreen screen, Component line) {
        context.waitTicks(2);
        String said = context.computeOnClient(client -> line.getString());
        String drawn = context.computeOnClient(client ->
                DrawnText.atCursor(screen).stream().map(DrawnText.Drawn::text).collect(Collectors.joining(" ")));
        require(drawn.contains(said), "the tooltip should say '" + said + "', the screen draws " + drawn);
    }

    /** A fitted tier 1 drill on the pod and a tier 2 drill unit in the pack, both seen by the client. */
    private static void giveDrillUnit(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodScreen screen, int id) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            ScannerPods.fit(server, player, PodScreenLayoutClientTest.pod(player, id), ComponentTrack.DRILL, 1);
            ItemStack unit = new ItemStack(PartUnits.unit(ComponentTrack.DRILL));
            unit.set(PartUnits.UNIT_TIER, new UnitTier(2));
            player.getInventory().add(unit);
        });
        ClientWait.until(
                context,
                "the unit and the tier 1 drill on the client",
                client -> held(screen, PartUnits.unit(ComponentTrack.DRILL)) == 1
                        && ComponentItems.labelOf(screen.getMenu()
                                        .partSlot(ComponentTrack.DRILL)
                                        .getItem())
                                .map(label -> label.tier() == 1)
                                .orElse(false));
    }

    /** A tier 2 drill unit over a fitted tier 1 drill, by a shift-click or by a click of the unit on the slot. */
    private static void swapsIn(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            PodScreen screen,
            int id,
            boolean shift) {
        giveDrillUnit(context, singleplayer, screen, id);
        Item unit = PartUnits.unit(ComponentTrack.DRILL);
        if (shift) {
            shiftFromPack(context, singleplayer, screen, unit);
        } else {
            // The part slots are in the parts view.
            if (context.computeOnClient(client -> !screen.shows(screen.getMenu().partSlot(ComponentTrack.DRILL)))) {
                context.clickScreenButton("PARTS");
            }
            SlotClicks.click(context, screen, SlotClicks.inventorySlot(context, screen, unit));
            SlotClicks.click(
                    context,
                    screen,
                    context.computeOnClient(client -> screen.getMenu().partSlot(ComponentTrack.DRILL)));
        }
    }

    private static Component fitted(String part) {
        return Component.translatable(
                "message.deepcharter.upgrade.fitting.fitted",
                Component.translatable("item.deepcharter.part_" + part),
                1);
    }

    /** Puts one more {@code item} in the pack and waits for it on the client. */
    private static void give(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodScreen screen, Item item) {
        singleplayer
                .getServer()
                .runOnServer(server -> player(server).getInventory().add(new ItemStack(item)));
        ClientWait.until(context, item + " in the pack", client -> held(screen, item) > 0);
    }

    /** Shift-clicks one {@code item} out of the offhand and waits until it has left on both sides. */
    private static void shiftFromOffhand(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodScreen screen, Item item) {
        singleplayer
                .getServer()
                .runOnServer(server -> player(server).setItemInHand(InteractionHand.OFF_HAND, new ItemStack(item)));
        ClientWait.until(
                context,
                item + " in the offhand",
                client -> screen.getMenu().offhandSlot().getItem().is(item));
        SlotClicks.shiftClick(
                context,
                screen,
                context.computeOnClient(client -> screen.getMenu().offhandSlot()));
        onServer(
                context,
                singleplayer,
                item + " out of the offhand",
                player -> player.getOffhandItem().isEmpty());
        ClientWait.until(
                context,
                item + " out of the client's offhand",
                client -> !screen.getMenu().offhandSlot().hasItem());
    }

    private static void says(ClientGameTestContext context, PodScreen screen, Component line) {
        String said = context.computeOnClient(client -> line.getString().toUpperCase(Locale.ROOT));
        ClientWait.until(
                context,
                "the screen to say '" + said + "'",
                client -> PodScreenLayoutClientTest.said(screen).contains(said),
                client -> PodScreenLayoutClientTest.said(screen));
    }

    private static void saysNot(ClientGameTestContext context, PodScreen screen, Component line) {
        // tick-wait: time for a line the server might send to arrive
        context.waitTicks(10);
        String said = context.computeOnClient(client -> line.getString().toUpperCase(Locale.ROOT));
        String all = context.computeOnClient(client -> PodScreenLayoutClientTest.said(screen));
        require(!all.contains(said), "the screen should not say '" + said + "', it says " + all);
    }

    private static void clearPack(TestSingleplayerContext singleplayer) {
        singleplayer
                .getServer()
                .runOnServer(server -> player(server).getInventory().clearContent());
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static PodMenu menu(ServerPlayer player) {
        if (player.containerMenu instanceof PodMenu menu) {
            return menu;
        }
        throw new AssertionError("the server has no pod menu open: " + player.containerMenu);
    }

    /** Waits for {@code state} on the server: the client's slots are only predicted. */
    private static void onServer(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            String what,
            Predicate<ServerPlayer> state) {
        ClientWait.until(
                context,
                what + " on the server",
                () -> singleplayer.getServer().computeOnServer(server -> state.test(player(server))),
                () -> "no such state");
    }

    /** How many of {@code item} the pack slots of the client's menu hold. */
    private static int held(PodScreen screen, Item item) {
        return screen.getMenu().slots.stream()
                .filter(slot -> slot.container
                                == ClientSession.player(Minecraft.getInstance()).getInventory()
                        && slot.getItem().is(item))
                .mapToInt(slot -> slot.getItem().getCount())
                .sum();
    }

    /** Clicks the page button {@code arrow} and waits for {@code page} on both sides. */
    private static void turnPage(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            PodScreen screen,
            String arrow,
            int page) {
        context.clickScreenButton(arrow);
        onServer(
                context,
                singleplayer,
                "page index " + page,
                player -> menu(player).page() == page);
        ClientWait.until(
                context,
                "page index " + page + " on the client",
                client -> screen.getMenu().page() == page);
    }

    /** Shift-clicks the one pack stack of {@code item} and waits until it has left the pack on both sides. */
    private static void shiftFromPack(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PodScreen screen, Item item) {
        ClientWait.until(context, item + " in the pack", client -> held(screen, item) > 0);
        SlotClicks.shiftClick(context, screen, SlotClicks.inventorySlot(context, screen, item));
        onServer(
                context,
                singleplayer,
                item + " out of the pack",
                player -> player.getInventory().countItem(item) == 0);
        ClientWait.until(context, item + " out of the client's pack", client -> held(screen, item) == 0);
    }

    /** Resizes the window under the open screen and waits for the layout that goes with it. */
    private static void resize(ClientGameTestContext context, PodScreen screen, boolean narrow) {
        int[] window = narrow ? NARROW_WINDOW : WIDE_WINDOW;
        context.getInput().resizeWindow(window[0], window[1]);
        ClientWait.until(
                context,
                "the " + (narrow ? "narrow" : "wide") + " layout",
                client -> client.gui.screen() == screen && PodScreenLayoutClientTest.narrow(screen) == narrow);
    }
}
