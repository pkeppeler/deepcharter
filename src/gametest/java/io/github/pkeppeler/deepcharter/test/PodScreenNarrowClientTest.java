package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.FittedPods;
import io.github.pkeppeler.deepcharter.test.support.SlotClicks;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartUnits;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Client GameTest for #2365, on a real window resized under the open pod screen: the same clicks with the real cursor
 * leave the server's pod the same in the wide layout and in the narrow one (shift-clicks into the hold, the hopper and
 * back, and a stack put on the hold's second page), and a resize either way moves no item, the one on the cursor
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
            player.getInventory().add(new ItemStack(Items.TORCH, TORCHES));
        });
        PodScreen screen = FittedPods.openScreen(context, singleplayer, id);
        ClientWait.until(context, "the pack on the client", client -> held(screen, Items.TORCH) == TORCHES);
        resize(context, screen, narrow);

        // From the parts' view: the ore goes to the hold and the stone to the hopper, both out of sight when narrow.
        shiftFromPack(context, singleplayer, screen, GOLDIUM);
        shiftFromPack(context, singleplayer, screen, Items.STONE);
        if (narrow) {
            context.clickScreenButton("CARGO");
            require(
                    context.computeOnClient(client -> screen.view() == PodScreen.View.CARGO),
                    "the tab should turn to the cargo view");
        }
        context.clickScreenButton(">");
        onServer(
                context, singleplayer, "the second page", player -> menu(player).page() == 1);
        ClientWait.until(
                context,
                "the second page on the client",
                client -> screen.getMenu().page() == 1);
        SlotClicks.click(context, screen, SlotClicks.inventorySlot(context, screen, Items.TORCH));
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
                    context.computeOnClient(client -> screen.view() == PodScreen.View.CARGO),
                    "a resize should keep the view");
        }
        SlotClicks.click(
                context,
                screen,
                context.computeOnClient(client -> screen.getMenu().holdSlot(2)));
        onServer(
                context,
                singleplayer,
                "the torches in the hold",
                player ->
                        pod(player, id).cargo().stackAt(PodMenu.HOLD_WINDOW + 2).is(Items.TORCH));
        context.clickScreenButton("<");
        onServer(context, singleplayer, "the first page", player -> menu(player).page() == 0);
        ClientWait.until(
                context,
                "the first page on the client",
                client -> screen.getMenu().page() == 0);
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
        close(context);
        return singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = player(server);
            PodEntity pod = pod(player, id);
            String found =
                    "hold " + pod.cargo().occupied() + ", first " + pod.cargo().stackAt(0) + ", slot 38 "
                            + pod.cargo().stackAt(PodMenu.HOLD_WINDOW + 2) + ", spoil "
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
            PodMenu.open(player, pod(player, id)).ifPresent(refusal -> {
                throw new AssertionError("the pod screen should open: " + refusal.getString());
            });
        });
        ClientWait.screen(context, PodScreen.class);
        PodScreen screen = context.computeOnClient(client -> ClientSession.screen(client, PodScreen.class));
        ClientWait.until(context, "the pack on the client", client -> held(screen, Items.COAL) == COAL);
        resize(context, screen, true);

        // In view: a unit fitted from the parts' view is not said, here or after a turn.
        shiftFromPack(context, singleplayer, screen, PartUnits.unit(ComponentTrack.HULL));
        context.clickScreenButton("CARGO");
        saysNot(context, screen, Component.translatable("item.deepcharter.part_hull"));

        shiftFromPack(context, singleplayer, screen, PartUnits.unit(ComponentTrack.DRILL));
        says(
                context,
                screen,
                Component.translatable(
                        "message.deepcharter.upgrade.fitting.fitted",
                        Component.translatable("item.deepcharter.part_drill"),
                        1));
        shiftFromPack(context, singleplayer, screen, Items.COAL);
        says(context, screen, Component.translatable("screen.deepcharter.pod.to_fuel_slot"));
        context.clickScreenButton("PARTS");
        context.clickScreenButton("CARGO");
        saysNot(context, screen, Component.translatable("screen.deepcharter.pod.to_fuel_slot"));
        shiftFromPack(context, singleplayer, screen, SlagBrick.item());
        says(context, screen, Component.translatable("screen.deepcharter.pod.to_rack"));

        // Refused: a second drill unit stays in the pack, and the line says why, not that it fitted.
        singleplayer
                .getServer()
                .runOnServer(server ->
                        player(server).getInventory().add(new ItemStack(PartUnits.unit(ComponentTrack.DRILL))));
        ClientWait.until(
                context, "a second drill unit", client -> held(screen, PartUnits.unit(ComponentTrack.DRILL)) == 1);
        SlotClicks.shiftClick(
                context, screen, SlotClicks.inventorySlot(context, screen, PartUnits.unit(ComponentTrack.DRILL)));
        ClientWait.until(
                context, "the refusal", client -> screen.getMenu().refusal().isPresent());
        saysNot(
                context,
                screen,
                Component.translatable(
                        "message.deepcharter.upgrade.fitting.fitted",
                        Component.translatable("item.deepcharter.part_drill"),
                        1));

        resize(context, screen, false);
        close(context);
        singleplayer.getServer().runOnServer(server -> pod(player(server), id).discard());
    }

    private static String drawn(PodScreen screen) {
        return DrawnText.of(screen).stream()
                .map(DrawnText.Drawn::text)
                .collect(Collectors.joining(" "))
                .toUpperCase(Locale.ROOT);
    }

    private static void says(ClientGameTestContext context, PodScreen screen, Component line) {
        String said = context.computeOnClient(client -> line.getString().toUpperCase(Locale.ROOT));
        ClientWait.until(
                context,
                "the screen to say '" + said + "'",
                client -> drawn(screen).contains(said),
                client -> drawn(screen));
    }

    private static void saysNot(ClientGameTestContext context, PodScreen screen, Component line) {
        // tick-wait: time for a line the server might send to arrive
        context.waitTicks(10);
        String said = context.computeOnClient(client -> line.getString().toUpperCase(Locale.ROOT));
        String all = context.computeOnClient(client -> drawn(screen));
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

    private static PodEntity pod(ServerPlayer player, int id) {
        if (player.level().getEntity(id) instanceof PodEntity pod) {
            return pod;
        }
        throw new AssertionError("no pod " + id + " on the server");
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

    private static void close(ClientGameTestContext context) {
        context.runOnClient(client -> ClientSession.player(client).closeContainer());
        ClientWait.until(context, "the pod screen closed", client -> client.gui.screen() == null);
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
                client -> client.gui.screen() == screen && screen.narrow() == narrow);
    }
}
